package com.senabar.pos.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.senabar.pos.SenaBarPosApp
import com.senabar.pos.data.local.SenaBarDatabase
import com.senabar.pos.data.local.entity.SyncEntityType
import com.senabar.pos.data.local.entity.SyncQueueEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

data class SyncOutcome(
  val success: Boolean,
  val pushedCount: Int,
  val pulledProductsCount: Int,
  val message: String,
  val deduplicatedCount: Int = 0
)

/**
 * Offline-first, strictly idempotent sync orchestrator between Room SQLite and the venue owner's
 * Google Sheet under `SENA-BAR POS Backups/<Branch>`. Zero Firebase dependencies.
 *
 * Anti-duplicate guarantees:
 * 1. Process-wide [syncMutex] serializes periodic WorkManager, immediate WorkManager, and manual
 *    Sync Now runs so two runners can NEVER upload the same pending rows concurrently.
 * 2. Local `sync_queue` entries for the same `(entityType, entityId)` are coalesced into one write.
 * 3. Remote Column A is fetched strictly (`readColumnAIdsStrict` throws on non-2xx HTTP errors —
 *    NEVER falls back to blind append on 429/5xx).
 * 4. Append-only tabs (`SaleItems`, `StockMovements`, `PriceHistory`, `AuditLogs`, `TabPayments`)
 *    skip any ID already present in Column A and batch-append only genuinely missing rows.
 * 5. Mutable-header tabs (`Sales`, `Products`, `Users`, `BranchSummary`, `Expenses`, `Rooms`,
 *    `RoomBookings`) ALWAYS upsert by Column A ID (never blind-appending `Sales`), ensuring
 *    HELD -> add items -> UNPAID -> COMPLETED and ROOM_OPEN -> COMPLETED transitions update the
 *    exact same remote row without ever duplicating sales.
 */
class SyncEngine(
  private val db: SenaBarDatabase,
  private val client: SheetsTransport = GoogleDriveSheetsClient()
) {

  companion object {
    /** Process-wide mutual exclusion lock shared across all SyncEngine instances & workers. */
    val syncMutex = Mutex()
    private const val MAX_DRAIN_PASSES = 5

    private val ENTITY_SYNC_ORDER = listOf(
      SyncEntityType.BRANCH_SUMMARY,
      SyncEntityType.USER,
      SyncEntityType.PRODUCT,
      SyncEntityType.ROOM,
      SyncEntityType.ROOM_BOOKING,
      SyncEntityType.SALE,
      SyncEntityType.SALE_ITEM,
      SyncEntityType.STOCK_MOVEMENT,
      SyncEntityType.PRICE_HISTORY,
      SyncEntityType.TAB_PAYMENT,
      SyncEntityType.EXPENSE,
      SyncEntityType.AUDIT_LOG
    )
  }

  private data class PendingSyncEntry(
    val canonicalItem: SyncQueueEntity,
    val entityId: String,
    val row: List<String>
  )

  suspend fun syncPending(accessToken: String): SyncOutcome = syncMutex.withLock {
    syncPendingLocked(accessToken)
  }

  private suspend fun syncPendingLocked(accessToken: String): SyncOutcome {
    val branch = db.branchConfigDao().getBranch()
      ?: return SyncOutcome(false, 0, 0, "Branch not set up yet.")

    if (branch.googleSpreadsheetId.isBlank()) {
      return SyncOutcome(false, 0, 0, "No Google Sheet linked. Create or link a branch sheet first.")
    }

    val sheetId = branch.googleSpreadsheetId
    val syncQueueDao = db.syncQueueDao()
    var totalPushed = 0
    var totalDeduplicated = 0
    var tabsEnsured = false

    for (pass in 1..MAX_DRAIN_PASSES) {
      val pending = syncQueueDao.getPendingItems()
      if (pending.isEmpty()) break

      if (!tabsEnsured) {
        try {
          client.ensureTabsExist(accessToken, sheetId, SheetsRowMapper.ALL_TABS)
          tabsEnsured = true
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          val err = e.localizedMessage ?: "Failed to verify Google Sheet tabs"
          db.branchConfigDao().updateSyncStatus(null, "Sync paused: $err")
          return SyncOutcome(false, totalPushed, 0, "Sync paused after $totalPushed records: $err", totalDeduplicated)
        }
      }

      val groupedByType = pending.groupBy { it.entityType }
      val orderedTypes = buildList {
        ENTITY_SYNC_ORDER.forEach { if (it in groupedByType) add(it) }
        groupedByType.keys.forEach { if (it !in this) add(it) }
      }

      for (entityType in orderedTypes) {
        val typeItems = groupedByType[entityType].orEmpty()
        if (typeItems.isEmpty()) continue

        // Coalesce duplicate pending queue entries for the same (entityType, entityId)
        val groupedByEntityId = LinkedHashMap<String, MutableList<SyncQueueEntity>>()
        for (q in typeItems) {
          groupedByEntityId.getOrPut(q.entityId) { mutableListOf() }.add(q)
        }

        val resolvedEntries = mutableListOf<PendingSyncEntry>()
        val nowMillis = System.currentTimeMillis()
        for ((entityId, duplicates) in groupedByEntityId) {
          val canonical = duplicates.last()
          if (duplicates.size > 1) {
            val redundantIds = duplicates.dropLast(1).map { it.queueId }
            syncQueueDao.markCoalesced(redundantIds, nowMillis)
            totalDeduplicated += redundantIds.size
          }

          val row = resolveRowForSync(entityType, entityId)
          if (row == null) {
            syncQueueDao.markSynced(canonical.queueId, syncedAt = nowMillis)
          } else {
            resolvedEntries += PendingSyncEntry(canonical, entityId, row)
          }
        }

        if (resolvedEntries.isEmpty()) continue

        val tabName = SheetsRowMapper.tabNameForEntityType(entityType)
        val isAppendOnly = SheetsRowMapper.isAppendOnlyEntityType(entityType)
        val syncedQueueIds = mutableSetOf<Long>()

        try {
          // Strict Column-A lookup ONCE per dirty tab (throws on HTTP 429/5xx — never falls through!)
          val existingRemoteIds = client.readColumnAIdsStrict(accessToken, sheetId, tabName)

          if (isAppendOnly) {
            val alreadyPresent = mutableListOf<PendingSyncEntry>()
            val toAppend = mutableListOf<PendingSyncEntry>()
            for (entry in resolvedEntries) {
              if (entry.entityId in existingRemoteIds) {
                alreadyPresent += entry
              } else {
                toAppend += entry
              }
            }

            if (alreadyPresent.isNotEmpty()) {
              val ts = System.currentTimeMillis()
              alreadyPresent.forEach {
                syncQueueDao.markSynced(it.canonicalItem.queueId, syncedAt = ts)
                syncedQueueIds += it.canonicalItem.queueId
              }
              totalDeduplicated += alreadyPresent.size
            }

            if (toAppend.isNotEmpty()) {
              client.appendRowsBatch(accessToken, sheetId, tabName, toAppend.map { it.row })
              val ts = System.currentTimeMillis()
              toAppend.forEach {
                syncQueueDao.markSynced(it.canonicalItem.queueId, syncedAt = ts)
                syncedQueueIds += it.canonicalItem.queueId
              }
              totalPushed += toAppend.size
            }
          } else {
            // Mutable-header tabs (including Sales, Products, Rooms, RoomBookings): ALWAYS upsert by ID
            val toUpdate = mutableListOf<Pair<PendingSyncEntry, Int>>()
            val toAppend = mutableListOf<PendingSyncEntry>()
            for (entry in resolvedEntries) {
              val existingRowNum = existingRemoteIds[entry.entityId]
              if (existingRowNum != null && existingRowNum >= 2) {
                toUpdate += entry to existingRowNum
              } else {
                toAppend += entry
              }
            }

            if (toUpdate.isNotEmpty()) {
              client.batchUpdateRows(
                accessToken,
                sheetId,
                tabName,
                toUpdate.map { (entry, rowNum) -> rowNum to entry.row }
              )
              val ts = System.currentTimeMillis()
              toUpdate.forEach { (entry, _) ->
                syncQueueDao.markSynced(entry.canonicalItem.queueId, syncedAt = ts)
                syncedQueueIds += entry.canonicalItem.queueId
              }
              totalPushed += toUpdate.size
            }

            if (toAppend.isNotEmpty()) {
              client.appendRowsBatch(accessToken, sheetId, tabName, toAppend.map { it.row })
              val ts = System.currentTimeMillis()
              toAppend.forEach {
                syncQueueDao.markSynced(it.canonicalItem.queueId, syncedAt = ts)
                syncedQueueIds += it.canonicalItem.queueId
              }
              totalPushed += toAppend.size
            }
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          val err = e.localizedMessage ?: "Sync error"
          resolvedEntries
            .filter { it.canonicalItem.queueId !in syncedQueueIds }
            .forEach { entry ->
              syncQueueDao.markFailed(entry.canonicalItem.queueId, err)
            }
          db.branchConfigDao().updateSyncStatus(null, "Sync paused: $err")
          return SyncOutcome(
            success = false,
            pushedCount = totalPushed,
            pulledProductsCount = 0,
            message = "Sync paused after $totalPushed records: $err",
            deduplicatedCount = totalDeduplicated
          )
        }
      }
    }

    // Pull newer menu / stock / 86-availability updates if multiple POS tablets share this Branch Sheet
    var pulledProducts = 0
    runCatching {
      val pendingProductIds = syncQueueDao.getPendingItems()
        .asSequence()
        .filter { it.entityType == SyncEntityType.PRODUCT }
        .map { it.entityId }
        .toSet()

      val remoteProductRows = client.readTabRows(accessToken, sheetId, SyncEntityType.PRODUCT)
      for (row in remoteProductRows) {
        val remote = SheetsRowMapper.productFromRow(row) ?: continue
        if (remote.id in pendingProductIds) continue // Never overwrite locally dirty stock
        val local = db.productDao().getById(remote.id)
        if (local == null || remote.updatedAt > local.updatedAt) {
          db.productDao().upsert(remote)
          pulledProducts++
        }
      }
    }

    val now = System.currentTimeMillis()
    val extraNotes = buildList {
      if (pulledProducts > 0) add("pulled $pulledProducts menu items")
      if (totalDeduplicated > 0) add("skipped $totalDeduplicated duplicates")
      add("up to date")
    }.joinToString(", ")
    val msg = "Synced $totalPushed records ($extraNotes)"
    db.branchConfigDao().updateSyncStatus(now, msg)
    return SyncOutcome(true, totalPushed, pulledProducts, msg, totalDeduplicated)
  }

  private suspend fun resolveRowForSync(entityType: String, entityId: String): List<String>? {
    return when (entityType) {
      SyncEntityType.BRANCH_SUMMARY -> db.branchConfigDao().getBranch()?.let { SheetsRowMapper.toRow(it) }
      SyncEntityType.USER -> db.userDao().getById(entityId)?.let { SheetsRowMapper.toRow(it) }
      SyncEntityType.PRODUCT -> db.productDao().getById(entityId)?.let { SheetsRowMapper.toRow(it) }
      SyncEntityType.SALE -> db.saleDao().getSaleById(entityId)?.let { SheetsRowMapper.toRow(it) }
      SyncEntityType.SALE_ITEM -> db.saleDao().getSaleItemById(entityId)?.let { SheetsRowMapper.toRow(it) }
      SyncEntityType.STOCK_MOVEMENT -> db.stockMovementDao().getById(entityId)?.let { SheetsRowMapper.toRow(it) }
      SyncEntityType.PRICE_HISTORY -> db.priceHistoryDao().getById(entityId)?.let { SheetsRowMapper.toRow(it) }
      SyncEntityType.EXPENSE -> db.expenseDao().getById(entityId)?.let { SheetsRowMapper.toRow(it) }
      SyncEntityType.AUDIT_LOG -> db.auditTrailDao().getById(entityId)?.let { SheetsRowMapper.toRow(it) }
      SyncEntityType.ROOM, SheetsRowMapper.ROOMS_TAB_NAME ->
        db.roomDao().getById(entityId)?.let { SheetsRowMapper.toRow(it) }
      SyncEntityType.ROOM_BOOKING, SheetsRowMapper.ROOM_BOOKINGS_TAB_NAME ->
        db.roomBookingDao().getById(entityId)?.let { SheetsRowMapper.toRow(it) }
      SyncEntityType.TAB_PAYMENT, SheetsRowMapper.TAB_PAYMENTS_TAB_NAME ->
        db.creditPaymentDao().getById(entityId)?.let { SheetsRowMapper.toRow(it) }
      else -> null
    }
  }
}

class SyncWorker(
  appContext: Context,
  workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

  override suspend fun doWork(): Result {
    val app = applicationContext as? SenaBarPosApp
    val db = app?.database ?: SenaBarDatabase.getInstance(applicationContext)
    val branch = db.branchConfigDao().getBranch() ?: return Result.success()
    if (branch.googleSpreadsheetId.isBlank()) return Result.success()

    val authManager = app?.googleAuthManager ?: GoogleAuthManager(applicationContext)
    val engine = app?.syncEngine ?: SyncEngine(db)
    return when (val auth = authManager.requestAuthorization()) {
      is GoogleAuthResult.Authorized -> {
        val outcome = engine.syncPending(auth.accessToken)
        if (outcome.success) Result.success() else Result.retry()
      }
      is GoogleAuthResult.NeedsConsent -> Result.success() // Wait for Manager to tap Sync Now
      is GoogleAuthResult.Error -> Result.retry()
    }
  }

  companion object {
    private const val PERIODIC_WORK_NAME = "sena_bar_periodic_sheets_sync"
    private const val IMMEDIATE_WORK_NAME = "sena_bar_immediate_sheets_sync"

    fun schedulePeriodic(context: Context) {
      runCatching {
        val constraints = Constraints.Builder()
          .setRequiredNetworkType(NetworkType.CONNECTED)
          .build()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
          .setConstraints(constraints)
          .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
          PERIODIC_WORK_NAME,
          ExistingPeriodicWorkPolicy.KEEP,
          request
        )
      }
    }

    /**
     * Uses [ExistingWorkPolicy.KEEP] so an in-flight sync HTTP request is NEVER cancelled
     * mid-commit when another sale completes. Any records queued while a sync pass is running
     * are drained automatically inside [SyncEngine.syncMutex].
     */
    fun triggerImmediate(context: Context) {
      runCatching {
        val constraints = Constraints.Builder()
          .setRequiredNetworkType(NetworkType.CONNECTED)
          .build()
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
          .setConstraints(constraints)
          .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
          IMMEDIATE_WORK_NAME,
          ExistingWorkPolicy.KEEP,
          request
        )
      }
    }
  }
}

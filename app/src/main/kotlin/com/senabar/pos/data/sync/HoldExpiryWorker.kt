package com.senabar.pos.data.sync

import android.content.Context
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.senabar.pos.SenaBarPosApp
import com.senabar.pos.data.local.SenaBarDatabase
import com.senabar.pos.domain.repository.HoldBillRepository
import java.util.concurrent.TimeUnit

/**
 * Periodic background worker that enforces the 3-hour HOLD bill expiration window.
 * Transitions any overdue HELD bills to UNPAID and triggers cloud sync when state changes.
 */
class HoldExpiryWorker(
  appContext: Context,
  workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

  override suspend fun doWork(): Result {
    return try {
      val db = (applicationContext as? SenaBarPosApp)?.database
        ?: SenaBarDatabase.getInstance(applicationContext)
      val deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "POS" }
      val holdRepo = HoldBillRepository(db = db, deviceId = deviceLabel)

      val expiredCount = holdRepo.expireOverdueHeldBills()
      if (expiredCount > 0) {
        SyncWorker.triggerImmediate(applicationContext)
      }
      Result.success()
    } catch (_: Exception) {
      Result.retry()
    }
  }

  companion object {
    private const val PERIODIC_WORK_NAME = "sena_bar_hold_bill_expiry_periodic"
    private const val IMMEDIATE_WORK_NAME = "sena_bar_hold_bill_expiry_now"

    fun schedulePeriodic(context: Context) {
      runCatching {
        val request = PeriodicWorkRequestBuilder<HoldExpiryWorker>(15, TimeUnit.MINUTES)
          .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
          PERIODIC_WORK_NAME,
          ExistingPeriodicWorkPolicy.KEEP,
          request
        )
      }
    }

    fun triggerImmediate(context: Context) {
      runCatching {
        val request = OneTimeWorkRequestBuilder<HoldExpiryWorker>()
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

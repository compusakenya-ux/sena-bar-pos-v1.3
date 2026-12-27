package com.senabar.pos.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class CreatedBranchSheet(
  val folderId: String,
  val spreadsheetId: String,
  val spreadsheetTitle: String,
  val folderPath: String = ""
)

/**
 * Abstraction seam for Google Sheets REST operations used by [SyncEngine], enabling
 * deterministic unit tests for concurrent sync races, mid-sync crashes, 429 failures,
 * and remote Column-A deduplication.
 */
interface SheetsTransport {
  suspend fun ensureTabsExist(
    accessToken: String,
    spreadsheetId: String,
    tabs: List<SheetsRowMapper.TabSchema>
  )

  /**
   * Strictly fetches Column A of [tabName] and returns `primaryId -> 1-based sheet row number`
   * (excluding header row 1). MUST throw [IOException] on any non-2xx HTTP/network error so
   * callers NEVER mistake a transient error for an empty sheet and blindly append duplicates.
   */
  suspend fun readColumnAIdsStrict(
    accessToken: String,
    spreadsheetId: String,
    tabName: String
  ): Map<String, Int>

  suspend fun appendRowsBatch(
    accessToken: String,
    spreadsheetId: String,
    tabName: String,
    rows: List<List<String>>
  )

  suspend fun batchUpdateRows(
    accessToken: String,
    spreadsheetId: String,
    tabName: String,
    rowUpdates: List<Pair<Int, List<String>>>
  )

  suspend fun readTabRows(
    accessToken: String,
    spreadsheetId: String,
    tabName: String
  ): List<List<String>>
}

/**
 * Lightweight, zero-bloat Google Drive v3 + Google Sheets v4 REST API client using OkHttp.
 * Organizes branch workbooks under Drive folder: `SENA-BAR POS Backups/<Branch>`.
 * Strictly ZERO Firebase dependencies.
 *
 * All HTTP calls are cooperatively cancellable via [suspendCancellableCoroutine] so cancelled
 * coroutines immediately abort underlying OkHttp [Call]s.
 */
class GoogleDriveSheetsClient(
  private val httpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .build()
) : SheetsTransport {
  companion object {
    const val ROOT_BACKUP_FOLDER = "SENA-BAR POS Backups"
  }

  private data class HttpResult(
    val code: Int,
    val isSuccessful: Boolean,
    val body: String
  )

  private val json = Json { ignoreUnknownKeys = true }
  private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
  private val verifiedSpreadsheets: MutableSet<String> =
    Collections.synchronizedSet(mutableSetOf())

  private suspend fun executeCancellable(request: Request): HttpResult =
    suspendCancellableCoroutine { cont ->
      val call = httpClient.newCall(request)
      cont.invokeOnCancellation {
        call.cancel()
      }
      call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
          if (cont.isActive) {
            cont.resumeWithException(e)
          }
        }

        override fun onResponse(call: Call, response: Response) {
          try {
            val result = response.use { resp ->
              HttpResult(
                code = resp.code,
                isSuccessful = resp.isSuccessful,
                body = resp.body?.string().orEmpty()
              )
            }
            if (cont.isActive) {
              cont.resume(result)
            }
          } catch (e: Exception) {
            if (cont.isActive) {
              cont.resumeWithException(e)
            }
          }
        }
      })
    }

  suspend fun fetchUserEmail(accessToken: String): String = withContext(Dispatchers.IO) {
    val req = Request.Builder()
      .url("https://www.googleapis.com/oauth2/v2/userinfo")
      .header("Authorization", "Bearer $accessToken")
      .get()
      .build()
    val resp = executeCancellable(req)
    if (!resp.isSuccessful) return@withContext "Connected Google Account"
    runCatching {
      json.parseToJsonElement(resp.body).jsonObject["email"]?.jsonPrimitive?.content
    }.getOrNull() ?: "Connected Google Account"
  }

  suspend fun createBranchDatabaseSheet(
    accessToken: String,
    businessName: String,
    branchName: String
  ): CreatedBranchSheet = withContext(Dispatchers.IO) {
    val cleanBranch = branchName.trim().ifBlank { "Main Branch" }
    val rootFolderId = findOrCreateDriveFolder(accessToken, ROOT_BACKUP_FOLDER, parentId = null)
    val branchFolderId = findOrCreateDriveFolder(
      accessToken = accessToken,
      folderName = cleanBranch,
      parentId = rootFolderId.takeIf { it.isNotBlank() }
    )
    val folderPath = "$ROOT_BACKUP_FOLDER/$cleanBranch"
    val sheetTitle = "${businessName.trim()} - $cleanBranch (SENA-BAR v2.0)"

    val createPayload = buildJsonObject {
      put("properties", buildJsonObject {
        put("title", sheetTitle)
        put("locale", "en_GB")
        put("timeZone", "Africa/Nairobi")
      })
      put("sheets", buildJsonArray {
        SheetsRowMapper.ALL_TABS.forEachIndexed { idx, tab ->
          add(buildJsonObject {
            put("properties", buildJsonObject {
              put("sheetId", idx + 1)
              put("title", tab.tabName)
              put("gridProperties", buildJsonObject {
                put("frozenRowCount", 1)
              })
            })
          })
        }
      })
    }.toString()

    val createReq = Request.Builder()
      .url("https://sheets.googleapis.com/v4/spreadsheets")
      .header("Authorization", "Bearer $accessToken")
      .post(createPayload.toRequestBody(jsonMediaType))
      .build()

    val createResp = executeCancellable(createReq)
    if (!createResp.isSuccessful) {
      throw IOException("Failed to create Google Sheet (${createResp.code}): ${createResp.body}")
    }
    val spreadsheetId = json.parseToJsonElement(createResp.body)
      .jsonObject["spreadsheetId"]?.jsonPrimitive?.content
      ?: throw IOException("Google Sheets did not return a spreadsheetId.")

    // Move spreadsheet into SENA-BAR POS Backups/<Branch>
    val targetFolderId = branchFolderId.ifBlank { rootFolderId }
    if (targetFolderId.isNotBlank()) {
      runCatching {
        val moveReq = Request.Builder()
          .url("https://www.googleapis.com/drive/v3/files/$spreadsheetId?addParents=$targetFolderId&fields=id,parents")
          .header("Authorization", "Bearer $accessToken")
          .patch("{}".toRequestBody(jsonMediaType))
          .build()
        executeCancellable(moveReq)
      }
    }

    // Populate headers across all tabs in a single batchUpdate
    writeTabHeaders(accessToken, spreadsheetId, SheetsRowMapper.ALL_TABS)
    verifiedSpreadsheets.add(spreadsheetId)

    CreatedBranchSheet(
      folderId = targetFolderId,
      spreadsheetId = spreadsheetId,
      spreadsheetTitle = sheetTitle,
      folderPath = folderPath
    )
  }

  /**
   * Ensures any v2.0 tabs (e.g., Rooms, RoomBookings, TabPayments) exist on an already-linked
   * v1.2 spreadsheet and keeps the Sales header row aligned with v2.0 columns without altering data.
   */
  override suspend fun ensureTabsExist(
    accessToken: String,
    spreadsheetId: String,
    tabs: List<SheetsRowMapper.TabSchema>
  ) = withContext(Dispatchers.IO) {
    if (verifiedSpreadsheets.contains(spreadsheetId)) return@withContext

    val metaReq = Request.Builder()
      .url("https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId?fields=sheets.properties.title")
      .header("Authorization", "Bearer $accessToken")
      .get()
      .build()

    val metaResp = executeCancellable(metaReq)
    if (!metaResp.isSuccessful) {
      throw IOException("Failed to inspect Google Sheet tabs (${metaResp.code}): ${metaResp.body}")
    }

    val existingTitles = runCatching {
      val root = json.parseToJsonElement(metaResp.body).jsonObject
      root["sheets"]?.jsonArray?.mapNotNull { elem ->
        elem.jsonObject["properties"]?.jsonObject?.get("title")?.jsonPrimitive?.content
      }?.toSet().orEmpty()
    }.getOrDefault(emptySet())

    val missingTabs = tabs.filter { it.tabName !in existingTitles }
    if (missingTabs.isNotEmpty()) {
      val addPayload = buildJsonObject {
        put("requests", buildJsonArray {
          missingTabs.forEach { tab ->
            add(buildJsonObject {
              put("addSheet", buildJsonObject {
                put("properties", buildJsonObject {
                  put("title", tab.tabName)
                  put("gridProperties", buildJsonObject {
                    put("frozenRowCount", 1)
                  })
                })
              })
            })
          }
        })
      }.toString()

      val addReq = Request.Builder()
        .url("https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId:batchUpdate")
        .header("Authorization", "Bearer $accessToken")
        .post(addPayload.toRequestBody(jsonMediaType))
        .build()

      val addResp = executeCancellable(addReq)
      if (!addResp.isSuccessful) {
        throw IOException("Failed to add v2.0 tabs (${addResp.code}): ${addResp.body}")
      }
    }

    val headerTabsToRefresh = buildList {
      addAll(missingTabs)
      if (SheetsRowMapper.SALES_TAB.tabName in existingTitles &&
        missingTabs.none { it.tabName == SheetsRowMapper.SALES_TAB.tabName }
      ) {
        add(SheetsRowMapper.SALES_TAB)
      }
    }
    if (headerTabsToRefresh.isNotEmpty()) {
      writeTabHeaders(accessToken, spreadsheetId, headerTabsToRefresh)
    }

    verifiedSpreadsheets.add(spreadsheetId)
  }

  private suspend fun writeTabHeaders(
    accessToken: String,
    spreadsheetId: String,
    tabs: List<SheetsRowMapper.TabSchema>
  ) {
    if (tabs.isEmpty()) return
    val headerData = buildJsonObject {
      put("valueInputOption", "RAW")
      put("data", buildJsonArray {
        tabs.forEach { tab ->
          add(buildJsonObject {
            put("range", "'${tab.tabName}'!A1")
            put("values", buildJsonArray {
              add(buildJsonArray { tab.headers.forEach { add(JsonPrimitive(it)) } })
            })
          })
        }
      })
    }.toString()

    val headerReq = Request.Builder()
      .url("https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values:batchUpdate")
      .header("Authorization", "Bearer $accessToken")
      .post(headerData.toRequestBody(jsonMediaType))
      .build()

    val resp = executeCancellable(headerReq)
    if (!resp.isSuccessful) {
      throw IOException("Failed to initialize sheet headers (${resp.code}): ${resp.body}")
    }
  }

  private suspend fun findOrCreateDriveFolder(
    accessToken: String,
    folderName: String,
    parentId: String?
  ): String {
    val escapedName = folderName.replace("'", "\\'")
    val query = buildString {
      append("mimeType='application/vnd.google-apps.folder' and trashed=false and name='$escapedName'")
      if (!parentId.isNullOrBlank()) {
        append(" and '$parentId' in parents")
      }
    }
    val encodedQuery = URLEncoder.encode(query, "UTF-8")
    val searchReq = Request.Builder()
      .url("https://www.googleapis.com/drive/v3/files?q=$encodedQuery&fields=files(id,name)&pageSize=1")
      .header("Authorization", "Bearer $accessToken")
      .get()
      .build()

    val existingId = runCatching {
      val resp = executeCancellable(searchReq)
      if (!resp.isSuccessful) return@runCatching ""
      val files = json.parseToJsonElement(resp.body).jsonObject["files"]?.jsonArray ?: return@runCatching ""
      files.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.content.orEmpty()
    }.getOrDefault("")

    if (existingId.isNotBlank()) return existingId

    val payload = buildJsonObject {
      put("name", folderName)
      put("mimeType", "application/vnd.google-apps.folder")
      if (!parentId.isNullOrBlank()) {
        put("parents", buildJsonArray { add(JsonPrimitive(parentId)) })
      }
    }.toString()

    val createReq = Request.Builder()
      .url("https://www.googleapis.com/drive/v3/files?fields=id")
      .header("Authorization", "Bearer $accessToken")
      .post(payload.toRequestBody(jsonMediaType))
      .build()

    val resp = executeCancellable(createReq)
    if (!resp.isSuccessful) return ""
    return runCatching {
      json.parseToJsonElement(resp.body).jsonObject["id"]?.jsonPrimitive?.content
    }.getOrNull().orEmpty()
  }

  override suspend fun readColumnAIdsStrict(
    accessToken: String,
    spreadsheetId: String,
    tabName: String
  ): Map<String, Int> = withContext(Dispatchers.IO) {
    val encodedRange = URLEncoder.encode("'$tabName'!A:A", "UTF-8")
    val req = Request.Builder()
      .url("https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/$encodedRange")
      .header("Authorization", "Bearer $accessToken")
      .get()
      .build()

    val resp = executeCancellable(req)
    if (!resp.isSuccessful) {
      throw IOException("Sheets readColumnA failed on $tabName (${resp.code}): ${resp.body}")
    }

    val root = json.parseToJsonElement(resp.body).jsonObject
    val values = root["values"]?.jsonArray ?: return@withContext emptyMap()
    val idToRow = LinkedHashMap<String, Int>(values.size)
    values.forEachIndexed { idx, rowElem ->
      if (idx == 0) return@forEachIndexed // Row 1 is the header row
      val arr = rowElem.jsonArray
      val id = if (arr.isNotEmpty()) arr[0].jsonPrimitive.content.trim() else ""
      if (id.isNotBlank()) {
        idToRow.putIfAbsent(id, idx + 1) // 1-based Sheets row index
      }
    }
    idToRow
  }

  override suspend fun appendRowsBatch(
    accessToken: String,
    spreadsheetId: String,
    tabName: String,
    rows: List<List<String>>
  ) = withContext(Dispatchers.IO) {
    if (rows.isEmpty()) return@withContext
    val encodedRange = URLEncoder.encode("'$tabName'!A:A", "UTF-8")
    val payload = buildJsonObject {
      put("values", buildJsonArray {
        rows.forEach { row ->
          add(buildJsonArray { row.forEach { add(JsonPrimitive(it)) } })
        }
      })
    }.toString()

    val req = Request.Builder()
      .url("https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/$encodedRange:append?valueInputOption=USER_ENTERED&insertDataOption=INSERT_ROWS")
      .header("Authorization", "Bearer $accessToken")
      .post(payload.toRequestBody(jsonMediaType))
      .build()

    val resp = executeCancellable(req)
    if (!resp.isSuccessful) {
      throw IOException("Sheets batch append failed on $tabName (${resp.code}): ${resp.body}")
    }
  }

  override suspend fun batchUpdateRows(
    accessToken: String,
    spreadsheetId: String,
    tabName: String,
    rowUpdates: List<Pair<Int, List<String>>>
  ) = withContext(Dispatchers.IO) {
    if (rowUpdates.isEmpty()) return@withContext
    val payload = buildJsonObject {
      put("valueInputOption", "USER_ENTERED")
      put("data", buildJsonArray {
        rowUpdates.forEach { (sheetRowNumber, row) ->
          add(buildJsonObject {
            put("range", "'$tabName'!A$sheetRowNumber")
            put("values", buildJsonArray {
              add(buildJsonArray { row.forEach { add(JsonPrimitive(it)) } })
            })
          })
        }
      })
    }.toString()

    val req = Request.Builder()
      .url("https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values:batchUpdate")
      .header("Authorization", "Bearer $accessToken")
      .post(payload.toRequestBody(jsonMediaType))
      .build()

    val resp = executeCancellable(req)
    if (!resp.isSuccessful) {
      throw IOException("Sheets batch update failed on $tabName (${resp.code}): ${resp.body}")
    }
  }

  suspend fun appendRow(
    accessToken: String,
    spreadsheetId: String,
    tabName: String,
    row: List<String>
  ) = appendRowsBatch(accessToken, spreadsheetId, tabName, listOf(row))

  /**
   * Strictly upserts a single row by matching primary ID in Column A, or appends if not yet present.
   * Throws [IOException] if Column A cannot be read (never silently appends duplicates).
   */
  suspend fun upsertRowById(
    accessToken: String,
    spreadsheetId: String,
    tabName: String,
    primaryId: String,
    row: List<String>
  ) {
    val existingIds = readColumnAIdsStrict(accessToken, spreadsheetId, tabName)
    val matchRowNumber = existingIds[primaryId]
    if (matchRowNumber == null) {
      appendRowsBatch(accessToken, spreadsheetId, tabName, listOf(row))
    } else {
      batchUpdateRows(accessToken, spreadsheetId, tabName, listOf(matchRowNumber to row))
    }
  }

  override suspend fun readTabRows(
    accessToken: String,
    spreadsheetId: String,
    tabName: String
  ): List<List<String>> = withContext(Dispatchers.IO) {
    val encodedRange = URLEncoder.encode("'$tabName'!A2:AZ", "UTF-8")
    val req = Request.Builder()
      .url("https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/$encodedRange")
      .header("Authorization", "Bearer $accessToken")
      .get()
      .build()

    val resp = executeCancellable(req)
    if (!resp.isSuccessful) {
      throw IOException("Sheets read failed on $tabName (${resp.code}): ${resp.body}")
    }
    val root: JsonObject = json.parseToJsonElement(resp.body).jsonObject
    val values: JsonArray = root["values"]?.jsonArray ?: return@withContext emptyList()
    values.map { rowElem ->
      rowElem.jsonArray.map { cell -> cell.jsonPrimitive.content }
    }
  }
}

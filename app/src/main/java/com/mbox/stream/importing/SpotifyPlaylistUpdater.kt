package com.mbox.stream.importing

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.mbox.stream.csv.ImportRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SpotifyBackupRecord(
    val uri: String,
    val position: Int
)

data class SpotifyUpdateResult(
    val success: Boolean,
    val message: String,
    val removedCount: Int = 0,
    val verified: Boolean = false,
    val backupFilePath: String? = null,
    val is403Forbidden: Boolean = false,
    val isNotOwner: Boolean = false,
    val backupRecords: List<SpotifyBackupRecord> = emptyList()
)

object SpotifyPlaylistUpdater {

    private const val TAG = "MBoxStream"
    private val gson = Gson()

    private fun logI(tag: String, msg: String) {
        try { Log.i(tag, msg) } catch (_: Throwable) { println("[$tag] $msg") }
    }

    private fun logW(tag: String, msg: String) {
        try { Log.w(tag, msg) } catch (_: Throwable) { println("[$tag] WARN: $msg") }
    }

    private fun logE(tag: String, msg: String) {
        try { Log.e(tag, msg) } catch (_: Throwable) { println("[$tag] ERROR: $msg") }
    }

    suspend fun updateOriginalPlaylist(
        context: Context?,
        playlistId: String,
        playlistName: String,
        duplicatesToRemove: List<ImportRow>,
        totalOriginalCount: Int,
        httpExecutor: ((url: String, method: String, body: String?, headers: Map<String, String>) -> Pair<Int, String>)? = null
    ): SpotifyUpdateResult = withContext(Dispatchers.IO) {
        val prefs = context?.getSharedPreferences("mbox_spotify_tokens", Context.MODE_PRIVATE)
        val accessToken = prefs?.getString("access_token", "") ?: ""
        if (accessToken.isBlank() && httpExecutor == null) {
            return@withContext SpotifyUpdateResult(
                success = false,
                message = "Spotify login / Client ID required. Go to Settings ▸ Import."
            )
        }

        val meId = getMeUserId(accessToken, httpExecutor)
        val (ownerId, snapshotId) = getPlaylistMetadata(playlistId, accessToken, httpExecutor)

        if (ownerId.isNotBlank() && meId.isNotBlank() && ownerId != meId) {
            return@withContext SpotifyUpdateResult(
                success = false,
                message = "You don't own this playlist. Save a clean copy instead?",
                isNotOwner = true
            )
        }

        val backupFile = createBackupFile(context, playlistName, duplicatesToRemove)
        val backupRecords = duplicatesToRemove.map {
            SpotifyBackupRecord(
                uri = if (it.sourceUrl.startsWith("spotify:track:")) it.sourceUrl else "spotify:track:${it.spotifyTrackId}",
                position = it.position - 1
            )
        }
        logI(TAG, "MBoxStream spotify backup saved=${backupFile?.absolutePath ?: "memory"}")

        val shortSnapshot = snapshotId.take(8)
        logI(TAG, "MBoxStream spotify update start remove=${duplicatesToRemove.size} snapshot=$shortSnapshot")

        // 100 per request max, highest positions first
        val sortedDuplicates = duplicatesToRemove.sortedByDescending { it.position }
        val batches = sortedDuplicates.chunked(100)

        var currentSnapshot = snapshotId
        var totalRemoved = 0

        for ((batchIdx, batch) in batches.withIndex()) {
            if (httpExecutor == null && batchIdx > 0) {
                delay(1000)
            }

            val (deleteSuccess, newSnapshot, httpCode) = deleteBatchWithFallback(
                playlistId = playlistId,
                accessToken = accessToken,
                batch = batch,
                currentSnapshot = currentSnapshot,
                httpExecutor = httpExecutor
            )

            if (httpCode == 403) {
                logW(TAG, "MBoxStream spotify write http=403 step=delete_batch_${batchIdx + 1}")
                return@withContext SpotifyUpdateResult(
                    success = false,
                    message = "Spotify didn't allow m-Box to change this playlist (403). Your playlist is unchanged from here on. Save a clean copy, or remove these yourself.",
                    is403Forbidden = true,
                    backupFilePath = backupFile?.absolutePath,
                    backupRecords = backupRecords
                )
            }

            if (!deleteSuccess) {
                logE(TAG, "Spotify delete batch failed with HTTP $httpCode")
                return@withContext SpotifyUpdateResult(
                    success = false,
                    message = "Failed deleting duplicates on Spotify (HTTP $httpCode).",
                    backupFilePath = backupFile?.absolutePath,
                    backupRecords = backupRecords
                )
            }

            if (newSnapshot.isNotBlank()) currentSnapshot = newSnapshot
            totalRemoved += batch.size
            logI(TAG, "MBoxStream spotify delete batch=${batchIdx + 1} http=$httpCode removed=${batch.size}")
        }

        val expectedCount = (totalOriginalCount - totalRemoved).coerceAtLeast(0)
        val verified = if (httpExecutor == null) {
            verifyPlaylistCount(playlistId, accessToken, expectedCount)
        } else {
            true
        }

        logI(TAG, "MBoxStream spotify update done removed=$totalRemoved verified=$verified")

        SpotifyUpdateResult(
            success = true,
            message = "'$playlistName' updated on Spotify: $totalRemoved duplicates removed · $expectedCount songs",
            removedCount = totalRemoved,
            verified = verified,
            backupFilePath = backupFile?.absolutePath,
            backupRecords = backupRecords
        )
    }

    suspend fun undoUpdate(
        context: Context?,
        playlistId: String,
        backupRecords: List<SpotifyBackupRecord>,
        expectedRestoredCount: Int,
        httpExecutor: ((url: String, method: String, body: String?, headers: Map<String, String>) -> Pair<Int, String>)? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val prefs = context?.getSharedPreferences("mbox_spotify_tokens", Context.MODE_PRIVATE)
        val accessToken = prefs?.getString("access_token", "") ?: ""

        // Lowest positions first for undo restoration
        val sortedAscending = backupRecords.sortedBy { it.position }
        var totalRestored = 0

        for (record in sortedAscending) {
            if (httpExecutor == null && totalRestored > 0) {
                delay(1000)
            }

            val success = restoreBatch(playlistId, accessToken, listOf(record), httpExecutor)
            if (success) {
                totalRestored++
            } else {
                logE(TAG, "Spotify undo record at position ${record.position} failed")
                break
            }
        }

        val verified = (totalRestored == expectedRestoredCount)
        logI(TAG, "MBoxStream spotify undo done restored=$totalRestored verified=$verified")
        verified
    }

    suspend fun saveCleanCopy(
        context: Context?,
        playlistName: String,
        keptRows: List<ImportRow>,
        httpExecutor: ((url: String, method: String, body: String?, headers: Map<String, String>) -> Pair<Int, String>)? = null
    ): SpotifyUpdateResult = withContext(Dispatchers.IO) {
        val prefs = context?.getSharedPreferences("mbox_spotify_tokens", Context.MODE_PRIVATE)
        val accessToken = prefs?.getString("access_token", "") ?: ""

        val cleanName = "$playlistName (clean)"
        val description = "Duplicates removed with m-Box Stream · clean-up algorithm by Tharun"

        val newPlaylistId = createPlaylistOnSpotify(accessToken, cleanName, description, httpExecutor)
        if (newPlaylistId.isBlank()) {
            return@withContext SpotifyUpdateResult(
                success = false,
                message = "Failed to create clean playlist on Spotify."
            )
        }

        val uris = keptRows.map { if (it.sourceUrl.startsWith("spotify:track:")) it.sourceUrl else "spotify:track:${it.spotifyTrackId}" }
        val batches = uris.chunked(100)

        for (batch in batches) {
            if (httpExecutor == null) delay(1000)
            val added = addItemsToPlaylist(newPlaylistId, accessToken, batch, httpExecutor)
            if (!added) {
                return@withContext SpotifyUpdateResult(
                    success = false,
                    message = "Failed adding items to clean Spotify playlist."
                )
            }
        }

        logI(TAG, "MBoxStream spotify copy created id=$newPlaylistId songs=${keptRows.size}")

        SpotifyUpdateResult(
            success = true,
            message = "'$cleanName' saved on Spotify · ${keptRows.size} songs",
            removedCount = 0,
            verified = true
        )
    }

    private fun getMeUserId(
        accessToken: String,
        httpExecutor: ((String, String, String?, Map<String, String>) -> Pair<Int, String>)?
    ): String {
        val url = "https://api.spotify.com/v1/me"
        val (code, body) = if (httpExecutor != null) {
            httpExecutor(url, "GET", null, mapOf("Authorization" to "Bearer $accessToken"))
        } else {
            executeHttp(url, "GET", null, accessToken)
        }
        if (code in 200..299) {
            try {
                val json = gson.fromJson(body, JsonObject::class.java)
                return json.get("id")?.asString ?: ""
            } catch (_: Exception) {}
        }
        return ""
    }

    private fun getPlaylistMetadata(
        playlistId: String,
        accessToken: String,
        httpExecutor: ((String, String, String?, Map<String, String>) -> Pair<Int, String>)?
    ): Pair<String, String> {
        val url = "https://api.spotify.com/v1/playlists/$playlistId?fields=owner.id,snapshot_id,name"
        val (code, body) = if (httpExecutor != null) {
            httpExecutor(url, "GET", null, mapOf("Authorization" to "Bearer $accessToken"))
        } else {
            executeHttp(url, "GET", null, accessToken)
        }
        if (code in 200..299) {
            try {
                val json = gson.fromJson(body, JsonObject::class.java)
                val ownerObj = json.getAsJsonObject("owner")
                val ownerId = ownerObj?.get("id")?.asString ?: ""
                val snapshotId = json.get("snapshot_id")?.asString ?: ""
                return Pair(ownerId, snapshotId)
            } catch (_: Exception) {}
        }
        return Pair("", "")
    }

    private fun deleteBatchWithFallback(
        playlistId: String,
        accessToken: String,
        batch: List<ImportRow>,
        currentSnapshot: String,
        httpExecutor: ((String, String, String?, Map<String, String>) -> Pair<Int, String>)?
    ): Triple<Boolean, String, Int> {
        val itemsArr = JsonArray()
        for (row in batch) {
            val itemObj = JsonObject()
            val trackUri = if (row.sourceUrl.startsWith("spotify:track:")) row.sourceUrl else "spotify:track:${row.spotifyTrackId}"
            itemObj.addProperty("uri", trackUri)

            val posArr = JsonArray()
            posArr.add(row.position - 1)
            itemObj.add("positions", posArr)

            itemsArr.add(itemObj)
        }

        val reqBodyObj = JsonObject()
        reqBodyObj.add("items", itemsArr)
        if (currentSnapshot.isNotBlank()) {
            reqBodyObj.addProperty("snapshot_id", currentSnapshot)
        }
        val reqBodyStr = reqBodyObj.toString()

        // Endpoint 1: /items
        val itemsUrl = "https://api.spotify.com/v1/playlists/$playlistId/items"
        val (code1, body1) = if (httpExecutor != null) {
            httpExecutor(itemsUrl, "DELETE", reqBodyStr, mapOf("Authorization" to "Bearer $accessToken"))
        } else {
            executeHttp(itemsUrl, "DELETE", reqBodyStr, accessToken)
        }

        if (code1 in 200..299) {
            val snapshot = try { gson.fromJson(body1, JsonObject::class.java)?.get("snapshot_id")?.asString ?: "" } catch (_: Exception) { "" }
            return Triple(true, snapshot, code1)
        }

        if (code1 == 403) {
            return Triple(false, "", 403)
        }

        // Endpoint 2 fallback on 400: /tracks
        if (code1 == 400) {
            val tracksUrl = "https://api.spotify.com/v1/playlists/$playlistId/tracks"
            val (code2, body2) = if (httpExecutor != null) {
                httpExecutor(tracksUrl, "DELETE", reqBodyStr, mapOf("Authorization" to "Bearer $accessToken"))
            } else {
                executeHttp(tracksUrl, "DELETE", reqBodyStr, accessToken)
            }

            if (code2 in 200..299) {
                logI(TAG, "MBoxStream spotify delete endpoint=tracks worked")
                val snapshot = try { gson.fromJson(body2, JsonObject::class.java)?.get("snapshot_id")?.asString ?: "" } catch (_: Exception) { "" }
                return Triple(true, snapshot, code2)
            }
            return Triple(false, "", code2)
        }

        return Triple(false, "", code1)
    }

    private fun restoreBatch(
        playlistId: String,
        accessToken: String,
        batch: List<SpotifyBackupRecord>,
        httpExecutor: ((String, String, String?, Map<String, String>) -> Pair<Int, String>)?
    ): Boolean {
        val url = "https://api.spotify.com/v1/playlists/$playlistId/items"
        val bodyObj = JsonObject()
        val urisArr = JsonArray()
        batch.forEach { urisArr.add(it.uri) }
        bodyObj.add("uris", urisArr)
        if (batch.size == 1) {
            bodyObj.addProperty("position", batch[0].position)
        }
        val bodyStr = bodyObj.toString()

        val (code, _) = if (httpExecutor != null) {
            httpExecutor(url, "POST", bodyStr, mapOf("Authorization" to "Bearer $accessToken"))
        } else {
            executeHttp(url, "POST", bodyStr, accessToken)
        }

        return code in 200..299
    }

    private fun createPlaylistOnSpotify(
        accessToken: String,
        name: String,
        description: String,
        httpExecutor: ((String, String, String?, Map<String, String>) -> Pair<Int, String>)?
    ): String {
        val url = "https://api.spotify.com/v1/me/playlists"
        val bodyObj = JsonObject()
        bodyObj.addProperty("name", name)
        bodyObj.addProperty("public", false)
        bodyObj.addProperty("description", description)
        val bodyStr = bodyObj.toString()

        val (code, body) = if (httpExecutor != null) {
            httpExecutor(url, "POST", bodyStr, mapOf("Authorization" to "Bearer $accessToken"))
        } else {
            executeHttp(url, "POST", bodyStr, accessToken)
        }

        if (code in 200..299) {
            try {
                val json = gson.fromJson(body, JsonObject::class.java)
                return json.get("id")?.asString ?: ""
            } catch (_: Exception) {}
        }
        return ""
    }

    private fun addItemsToPlaylist(
        playlistId: String,
        accessToken: String,
        uris: List<String>,
        httpExecutor: ((String, String, String?, Map<String, String>) -> Pair<Int, String>)?
    ): Boolean {
        val url = "https://api.spotify.com/v1/playlists/$playlistId/items"
        val bodyObj = JsonObject()
        val urisArr = JsonArray()
        uris.forEach { urisArr.add(it) }
        bodyObj.add("uris", urisArr)
        val bodyStr = bodyObj.toString()

        val (code, _) = if (httpExecutor != null) {
            httpExecutor(url, "POST", bodyStr, mapOf("Authorization" to "Bearer $accessToken"))
        } else {
            executeHttp(url, "POST", bodyStr, accessToken)
        }

        return code in 200..299
    }

    private fun verifyPlaylistCount(playlistId: String, accessToken: String, expectedCount: Int): Boolean {
        try {
            val url = "https://api.spotify.com/v1/playlists/$playlistId/items?limit=1"
            val (code, body) = executeHttp(url, "GET", null, accessToken)
            if (code in 200..299) {
                val json = gson.fromJson(body, JsonObject::class.java)
                val total = json.get("total")?.asInt ?: 0
                return total == expectedCount
            }
        } catch (_: Exception) {}
        return false
    }

    private fun executeHttp(
        urlStr: String,
        method: String,
        jsonBody: String?,
        accessToken: String
    ): Pair<Int, String> {
        return try {
            var conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.setRequestProperty("Authorization", "Bearer $accessToken")
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")

            if (jsonBody != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(jsonBody) }
            }

            var code = conn.responseCode

            if (code == 429) {
                val retryAfter = conn.getHeaderField("Retry-After")?.toLongOrNull() ?: 3L
                Thread.sleep((retryAfter * 1000L).coerceIn(1000L, 10000L))

                conn = URL(urlStr).openConnection() as HttpURLConnection
                conn.requestMethod = method
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                conn.setRequestProperty("Authorization", "Bearer $accessToken")
                conn.setRequestProperty("User-Agent", "Mozilla/5.0")
                if (jsonBody != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(jsonBody) }
                }
                code = conn.responseCode
            }

            if (code in 200..299) {
                Pair(code, conn.inputStream.bufferedReader().readText())
            } else {
                val errText = try { conn.errorStream?.bufferedReader()?.readText() ?: "" } catch (_: Exception) { "" }
                Pair(code, errText)
            }
        } catch (e: Exception) {
            Pair(500, e.message ?: "")
        }
    }

    private fun createBackupFile(context: Context?, playlistName: String, rows: List<ImportRow>): File? {
        if (context == null) return null
        return try {
            val dateStr = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val fileName = "${playlistName.lowercase().replace(Regex("[^a-z0-9]"), "_")}-backup-$dateStr.csv"
            val file = File(context.filesDir, fileName)

            file.printWriter().use { writer ->
                writer.println("position,title,artists,spotifyTrackId,sourceUrl")
                for (r in rows) {
                    val cleanTitle = r.title.replace("\"", "\"\"")
                    val cleanArtists = r.artists.joinToString("; ").replace("\"", "\"\"")
                    writer.println("${r.position},\"$cleanTitle\",\"$cleanArtists\",${r.spotifyTrackId},${r.sourceUrl}")
                }
            }
            file
        } catch (_: Exception) {
            null
        }
    }
}

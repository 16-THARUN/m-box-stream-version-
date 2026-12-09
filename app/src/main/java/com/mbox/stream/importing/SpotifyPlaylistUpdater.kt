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
    val isNotOwner: Boolean = false
)

object SpotifyPlaylistUpdater {

    private const val TAG = "MBoxStream"
    private val gson = Gson()

    suspend fun updateOriginalPlaylist(
        context: Context,
        playlistId: String,
        playlistName: String,
        duplicatesToRemove: List<ImportRow>
    ): SpotifyUpdateResult = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("mbox_spotify_tokens", Context.MODE_PRIVATE)
        val accessToken = prefs.getString("access_token", "") ?: ""
        if (accessToken.isBlank()) {
            return@withContext SpotifyUpdateResult(
                success = false,
                message = "Spotify login / Client ID required. Go to Settings ▸ Import."
            )
        }

        val meId = getMeUserId(accessToken)
        val (ownerId, snapshotId) = getPlaylistMetadata(playlistId, accessToken)

        if (meId.isBlank() || ownerId.isBlank()) {
            return@withContext SpotifyUpdateResult(
                success = false,
                message = "Failed to verify Spotify playlist ownership."
            )
        }

        if (ownerId != meId) {
            return@withContext SpotifyUpdateResult(
                success = false,
                message = "You don't own this playlist. Save a clean copy instead?",
                isNotOwner = true
            )
        }

        val backupFile = createBackup(context, playlistName, duplicatesToRemove)
        Log.i(TAG, "MBoxStream spotify backup saved=${backupFile.absolutePath}")

        val shortSnapshot = snapshotId.take(8)
        Log.i(TAG, "MBoxStream spotify update start remove=${duplicatesToRemove.size} snapshot=$shortSnapshot")

        val sortedDuplicates = duplicatesToRemove.sortedByDescending { it.position }
        val batches = sortedDuplicates.chunked(100)

        var currentSnapshot = snapshotId
        var totalRemoved = 0

        for ((batchIdx, batch) in batches.withIndex()) {
            delay(1000)

            val (deleteSuccess, newSnapshot, httpCode) = deleteBatch(
                playlistId = playlistId,
                accessToken = accessToken,
                batch = batch,
                currentSnapshot = currentSnapshot
            )

            if (httpCode == 403) {
                Log.w(TAG, "MBoxStream spotify write http=403 step=delete")
                return@withContext SpotifyUpdateResult(
                    success = false,
                    message = "Spotify didn't allow m-Box to change this playlist (403). Your playlist is unchanged. You can save a clean copy or remove the songs manually.",
                    is403Forbidden = true,
                    backupFilePath = backupFile.absolutePath
                )
            }

            if (!deleteSuccess) {
                Log.e(TAG, "Spotify delete batch failed with HTTP $httpCode")
                return@withContext SpotifyUpdateResult(
                    success = false,
                    message = "Failed deleting duplicates on Spotify (HTTP $httpCode).",
                    backupFilePath = backupFile.absolutePath
                )
            }

            if (newSnapshot.isNotBlank()) currentSnapshot = newSnapshot
            totalRemoved += batch.size
            Log.i(TAG, "MBoxStream spotify delete batch=${batchIdx + 1} http=$httpCode removed=${batch.size}")
        }

        val isVerified = totalRemoved == duplicatesToRemove.size
        Log.i(TAG, "MBoxStream spotify update done removed=$totalRemoved verified=$isVerified")

        SpotifyUpdateResult(
            success = true,
            message = "'$playlistName' updated on Spotify: $totalRemoved duplicates removed.",
            removedCount = totalRemoved,
            verified = isVerified,
            backupFilePath = backupFile.absolutePath
        )
    }

    suspend fun saveCleanCopy(
        context: Context,
        playlistName: String,
        keptRows: List<ImportRow>
    ): SpotifyUpdateResult = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("mbox_spotify_tokens", Context.MODE_PRIVATE)
        val accessToken = prefs.getString("access_token", "") ?: ""
        if (accessToken.isBlank()) {
            return@withContext SpotifyUpdateResult(
                success = false,
                message = "Spotify login / Client ID required. Go to Settings ▸ Import."
            )
        }

        val cleanName = "$playlistName (clean)"
        val newPlaylistId = createNewPlaylist(accessToken, cleanName)

        if (newPlaylistId.isBlank()) {
            return@withContext SpotifyUpdateResult(
                success = false,
                message = "Failed to create clean playlist on Spotify."
            )
        }

        val uris = keptRows.map { it.sourceUrl.ifBlank { "spotify:track:${it.spotifyTrackId}" } }
        val batches = uris.chunked(100)

        for (batch in batches) {
            delay(1000)
            val added = addItemsToPlaylist(newPlaylistId, accessToken, batch)
            if (!added) {
                return@withContext SpotifyUpdateResult(
                    success = false,
                    message = "Failed adding items to clean Spotify playlist."
                )
            }
        }

        Log.i(TAG, "MBoxStream spotify copy created id=$newPlaylistId songs=${keptRows.size}")

        SpotifyUpdateResult(
            success = true,
            message = "Clean playlist '$cleanName' created on Spotify with ${keptRows.size} songs.",
            removedCount = 0,
            verified = true
        )
    }

    private fun getMeUserId(accessToken: String): String {
        try {
            val conn = URL("https://api.spotify.com/v1/me").openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("Authorization", "Bearer $accessToken")
            if (conn.responseCode in 200..299) {
                val json = gson.fromJson(conn.inputStream.bufferedReader().readText(), JsonObject::class.java)
                return json.get("id")?.asString ?: ""
            }
        } catch (_: Exception) {}
        return ""
    }

    private fun getPlaylistMetadata(playlistId: String, accessToken: String): Pair<String, String> {
        try {
            val conn = URL("https://api.spotify.com/v1/playlists/$playlistId").openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("Authorization", "Bearer $accessToken")
            if (conn.responseCode in 200..299) {
                val json = gson.fromJson(conn.inputStream.bufferedReader().readText(), JsonObject::class.java)
                val ownerObj = json.getAsJsonObject("owner")
                val ownerId = ownerObj?.get("id")?.asString ?: ""
                val snapshotId = json.get("snapshot_id")?.asString ?: ""
                return Pair(ownerId, snapshotId)
            }
        } catch (_: Exception) {}
        return Pair("", "")
    }

    private fun deleteBatch(
        playlistId: String,
        accessToken: String,
        batch: List<ImportRow>,
        currentSnapshot: String
    ): Triple<Boolean, String, Int> {
        return try {
            val url = URL("https://api.spotify.com/v1/playlists/$playlistId/items")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "DELETE"
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $accessToken")
            conn.setRequestProperty("Content-Type", "application/json")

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

            val body = JsonObject()
            body.add("items", itemsArr)
            if (currentSnapshot.isNotBlank()) {
                body.addProperty("snapshot_id", currentSnapshot)
            }

            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(body.toString()) }

            val code = conn.responseCode
            if (code in 200..299) {
                val respJson = gson.fromJson(conn.inputStream.bufferedReader().readText(), JsonObject::class.java)
                val newSnapshot = respJson?.get("snapshot_id")?.asString ?: ""
                Triple(true, newSnapshot, code)
            } else {
                Triple(false, "", code)
            }
        } catch (e: Exception) {
            Triple(false, "", 500)
        }
    }

    private fun createNewPlaylist(accessToken: String, name: String): String {
        try {
            val conn = URL("https://api.spotify.com/v1/me/playlists").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $accessToken")
            conn.setRequestProperty("Content-Type", "application/json")

            val body = JsonObject()
            body.addProperty("name", name)
            body.addProperty("public", false)
            body.addProperty("description", "Duplicates removed with m-Box Stream")

            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(body.toString()) }

            if (conn.responseCode in 200..299) {
                val json = gson.fromJson(conn.inputStream.bufferedReader().readText(), JsonObject::class.java)
                return json.get("id")?.asString ?: ""
            }
        } catch (_: Exception) {}
        return ""
    }

    private fun addItemsToPlaylist(playlistId: String, accessToken: String, uris: List<String>): Boolean {
        try {
            val conn = URL("https://api.spotify.com/v1/playlists/$playlistId/items").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $accessToken")
            conn.setRequestProperty("Content-Type", "application/json")

            val body = JsonObject()
            val urisArr = JsonArray()
            uris.forEach { urisArr.add(it) }
            body.add("uris", urisArr)

            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(body.toString()) }

            return conn.responseCode in 200..299
        } catch (_: Exception) {}
        return false
    }

    private fun createBackup(context: Context, playlistName: String, rows: List<ImportRow>): File {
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
        return file
    }
}

package com.mbox.stream.lyrics

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class LyricsResult(
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
    val sourceName: String = "LRCLIB",
    val isSynced: Boolean = false
)

object LrclibFetcher {

    private const val TAG = "MBoxStream"
    private val gson = Gson()
    private val memoryCache = mutableMapOf<String, LyricsResult>()

    suspend fun fetchLyrics(
        context: Context?,
        videoId: String,
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L
    ): LyricsResult = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext LyricsResult()

        val cached = memoryCache[videoId]
        if (cached != null) return@withContext cached

        if (context != null) {
            val diskFile = File(context.cacheDir, "lyrics_$videoId.json")
            if (diskFile.exists()) {
                try {
                    val json = gson.fromJson(diskFile.readText(), JsonObject::class.java)
                    val synced = json.get("syncedLyrics")?.asString
                    val plain = json.get("plainLyrics")?.asString
                    val result = LyricsResult(
                        syncedLyrics = synced,
                        plainLyrics = plain,
                        sourceName = "LRCLIB",
                        isSynced = !synced.isNullOrBlank()
                    )
                    memoryCache[videoId] = result
                    return@withContext result
                } catch (_: Exception) {}
            }
        }

        try {
            val encTitle = URLEncoder.encode(title, "UTF-8")
            val encArtist = URLEncoder.encode(artist, "UTF-8")
            val durSec = if (durationMs > 0) durationMs / 1000L else 0L

            var urlStr = "https://lrclib.net/api/get?track_name=$encTitle&artist_name=$encArtist"
            if (durSec > 0) urlStr += "&duration=$durSec"

            val conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("User-Agent", "MBoxStream/1.0")

            if (conn.responseCode in 200..299) {
                val jsonStr = conn.inputStream.bufferedReader().readText()
                val json = gson.fromJson(jsonStr, JsonObject::class.java)
                val synced = json.get("syncedLyrics")?.asString
                val plain = json.get("plainLyrics")?.asString

                val result = LyricsResult(
                    syncedLyrics = synced,
                    plainLyrics = plain,
                    sourceName = "LRCLIB",
                    isSynced = !synced.isNullOrBlank()
                )

                memoryCache[videoId] = result

                if (context != null) {
                    try {
                        File(context.cacheDir, "lyrics_$videoId.json").writeText(jsonStr)
                    } catch (_: Exception) {}
                }

                Log.i(TAG, "MBoxStream lyrics shown item=$videoId source=LRCLIB synced=${!synced.isNullOrBlank()}")
                return@withContext result
            }
        } catch (e: Exception) {
            try { Log.i(TAG, "MBoxStream lyrics none item=$videoId") } catch (_: Throwable) {}
        }

        val emptyResult = LyricsResult()
        memoryCache[videoId] = emptyResult
        Log.i(TAG, "MBoxStream lyrics none item=$videoId")
        return@withContext emptyResult
    }
}

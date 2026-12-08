package com.mbox.stream.importing

import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.mbox.source.youtube.videoIdFromUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object SongLinkFetcher {

    private const val TAG = "MBoxStream"
    private val gson = Gson()

    suspend fun resolveVideoId(spotifyUrl: String): String? = withContext(Dispatchers.IO) {
        if (spotifyUrl.isBlank()) return@withContext null

        try {
            val encodedUrl = URLEncoder.encode(spotifyUrl, "UTF-8")
            val apiUrl = "https://api.song.link/v1-1/links?url=$encodedUrl"

            val conn = URL(apiUrl).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 10000
            conn.readTimeout = 10000

            if (conn.responseCode in 200..299) {
                val jsonStr = conn.inputStream.bufferedReader().readText()
                val root = gson.fromJson(jsonStr, JsonObject::class.java)

                val linksByPlatform = root.getAsJsonObject("linksByPlatform")
                val ytMusicObj = linksByPlatform?.getAsJsonObject("youtubeMusic")
                val ytObj = linksByPlatform?.getAsJsonObject("youtube")

                val targetUrl = ytMusicObj?.get("url")?.asString ?: ytObj?.get("url")?.asString ?: ""
                if (targetUrl.isNotBlank()) {
                    val vid = videoIdFromUrl(targetUrl)
                    if (vid != null && vid.isNotBlank()) {
                        return@withContext vid
                    }
                }
            } else {
                Log.w(TAG, "song.link HTTP ${conn.responseCode} for $spotifyUrl")
            }
        } catch (e: Exception) {
            Log.w(TAG, "song.link error for $spotifyUrl: ${e.message}")
        }

        return@withContext null
    }
}

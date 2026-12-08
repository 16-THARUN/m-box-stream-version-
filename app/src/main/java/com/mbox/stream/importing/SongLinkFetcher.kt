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

    suspend fun resolveVideoId(
        spotifyTrackId: String,
        logFirst5: Boolean = false
    ): Pair<String?, String> = withContext(Dispatchers.IO) {
        val rawInput = spotifyTrackId.trim()
        if (rawInput.isBlank() || rawInput.contains("scdn.co") || rawInput.contains("ytimg")) {
            try { Log.w(TAG, "MBoxStream songlink bad input: $spotifyTrackId") } catch (_: Throwable) {}
            return@withContext Pair(null, "bad_input")
        }

        val cleanId = rawInput.removePrefix("spotify:track:")
            .removePrefix("https://open.spotify.com/track/")
            .substringBefore("?")
            .substringBefore("/")
            .trim()

        if (cleanId.isBlank() || cleanId.length != 22) {
            try { Log.w(TAG, "MBoxStream songlink bad input: $spotifyTrackId") } catch (_: Throwable) {}
            return@withContext Pair(null, "bad_input")
        }

        val startMs = System.currentTimeMillis()
        var formUsed = "s"
        var apiUrl = "https://song.link/s/$cleanId"
        var vid: String? = null
        var responseCode = 0

        try {
            var conn = URL(apiUrl).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            responseCode = conn.responseCode

            if (responseCode in 200..299) {
                val jsonStr = conn.inputStream.bufferedReader().readText()
                vid = extractVideoIdFromJson(jsonStr)
            } else if (responseCode == 404) {
                formUsed = "full"
                val encodedFullUrl = URLEncoder.encode("https://open.spotify.com/track/$cleanId", "UTF-8")
                apiUrl = "https://song.link/v1-1/links?url=$encodedFullUrl"

                val conn2 = URL(apiUrl).openConnection() as HttpURLConnection
                conn2.requestMethod = "GET"
                conn2.connectTimeout = 8000
                conn2.readTimeout = 8000
                responseCode = conn2.responseCode

                if (responseCode in 200..299) {
                    val jsonStr2 = conn2.inputStream.bufferedReader().readText()
                    vid = extractVideoIdFromJson(jsonStr2)
                }
            }
        } catch (e: Exception) {
            try { Log.w(TAG, "song.link error for $cleanId: ${e.message}") } catch (_: Throwable) {}
        }

        val elapsedMs = System.currentTimeMillis() - startMs

        if (logFirst5) {
            try {
                Log.i(TAG, "MBoxStream songlink id=$cleanId form=$formUsed http=$responseCode yt=${vid ?: "none"} ms=$elapsedMs")
            } catch (_: Throwable) {}
        }

        Pair(vid, formUsed)
    }

    private fun extractVideoIdFromJson(jsonStr: String): String? {
        try {
            val root = gson.fromJson(jsonStr, JsonObject::class.java)
            val linksByPlatform = root.getAsJsonObject("linksByPlatform")
            val ytMusicObj = linksByPlatform?.getAsJsonObject("youtubeMusic")
            val ytObj = linksByPlatform?.getAsJsonObject("youtube")

            val targetUrl = ytMusicObj?.get("url")?.asString ?: ytObj?.get("url")?.asString ?: ""
            if (targetUrl.isNotBlank()) {
                val vid = videoIdFromUrl(targetUrl)
                if (vid != null && vid.isNotBlank()) {
                    return vid
                }
            }
        } catch (_: Exception) {}
        return null
    }
}

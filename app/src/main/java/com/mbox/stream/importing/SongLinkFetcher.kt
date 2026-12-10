package com.mbox.stream.importing

import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.mbox.source.youtube.videoIdFromUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            responseCode = conn.responseCode

            if (responseCode == 429) {
                val retryAfter = conn.getHeaderField("Retry-After")?.toLongOrNull() ?: 3L
                delay((retryAfter * 1000L).coerceIn(1000L, 10000L))

                conn = URL(apiUrl).openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                responseCode = conn.responseCode
            }

            if (responseCode in 200..299) {
                val pageText = conn.inputStream.bufferedReader().readText()
                vid = extractVideoId(pageText)
            } else if (responseCode == 404) {
                formUsed = "full"
                val encodedFullUrl = URLEncoder.encode("https://open.spotify.com/track/$cleanId", "UTF-8")
                apiUrl = "https://song.link/v1-1/links?url=$encodedFullUrl"

                var conn2 = URL(apiUrl).openConnection() as HttpURLConnection
                conn2.requestMethod = "GET"
                conn2.connectTimeout = 8000
                conn2.readTimeout = 8000
                conn2.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                responseCode = conn2.responseCode

                if (responseCode == 429) {
                    val retryAfter = conn2.getHeaderField("Retry-After")?.toLongOrNull() ?: 3L
                    delay((retryAfter * 1000L).coerceIn(1000L, 10000L))

                    conn2 = URL(apiUrl).openConnection() as HttpURLConnection
                    conn2.requestMethod = "GET"
                    conn2.connectTimeout = 8000
                    conn2.readTimeout = 8000
                    conn2.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    responseCode = conn2.responseCode
                }

                if (responseCode in 200..299) {
                    val pageText2 = conn2.inputStream.bufferedReader().readText()
                    vid = extractVideoId(pageText2)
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

    fun extractVideoId(pageText: String): String? {
        if (pageText.isBlank()) return null

        val scriptMatch = Regex("<script\\s+id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).find(pageText)
        val jsonStr = scriptMatch?.groupValues?.get(1) ?: if (pageText.trim().startsWith("{")) pageText else null

        if (jsonStr != null) {
            try {
                val root = gson.fromJson(jsonStr, JsonObject::class.java)
                val vidFromJson = findVideoIdInJsonObject(root)
                if (!vidFromJson.isNullOrBlank()) {
                    return vidFromJson
                }
            } catch (_: Exception) {}
        }

        return extractVideoIdViaRegex(pageText)
    }

    private fun findVideoIdInJsonObject(element: JsonElement): String? {
        if (element.isJsonObject) {
            val obj = element.asJsonObject

            if (obj.has("linksByPlatform") && obj.get("linksByPlatform").isJsonObject) {
                val lbp = obj.getAsJsonObject("linksByPlatform")
                val ytm = lbp.getAsJsonObject("youtubeMusic")
                val yt = lbp.getAsJsonObject("youtube")

                val ytmUrl = ytm?.get("url")?.asString ?: ""
                if (ytmUrl.isNotBlank()) {
                    val vid = videoIdFromUrl(ytmUrl)
                    if (!vid.isNullOrBlank()) return vid
                }

                val ytUrl = yt?.get("url")?.asString ?: ""
                if (ytUrl.isNotBlank()) {
                    val vid = videoIdFromUrl(ytUrl)
                    if (!vid.isNullOrBlank()) return vid
                }
            }

            if (obj.has("entitiesByUniqueId") && obj.get("entitiesByUniqueId").isJsonObject) {
                val ebu = obj.getAsJsonObject("entitiesByUniqueId")
                for ((key, entityElement) in ebu.entrySet()) {
                    if (key.contains("YOUTUBE_VIDEO::")) {
                        val candidateId = key.substringAfter("YOUTUBE_VIDEO::").take(11)
                        if (candidateId.length == 11) return candidateId
                        if (entityElement.isJsonObject) {
                            val id = entityElement.asJsonObject.get("id")?.asString ?: ""
                            if (id.length == 11) return id
                        }
                    }
                }
            }

            for ((_, child) in obj.entrySet()) {
                val res = findVideoIdInJsonObject(child)
                if (res != null) return res
            }
        } else if (element.isJsonArray) {
            val arr = element.asJsonArray
            for (i in 0 until arr.size()) {
                val res = findVideoIdInJsonObject(arr[i])
                if (res != null) return res
            }
        }
        return null
    }

    private fun extractVideoIdViaRegex(text: String): String? {
        val m1 = Regex("YOUTUBE_VIDEO::([A-Za-z0-9_-]{11})").find(text)
        if (m1 != null) return m1.groupValues[1]

        val m2 = Regex("""music(?:\.|\\/|/)youtube(?:\.|\\/|/)com(?:\.|\\/|/)watch(?:\?|\\u003f|\\query).*?v(?:=|\\u003d)([A-Za-z0-9_-]{11})""", RegexOption.IGNORE_CASE).find(text)
        if (m2 != null) return m2.groupValues[1]

        val m3 = Regex("""youtube(?:\.|\\/|/)com(?:\.|\\/|/)watch(?:\?|\\u003f|\\query).*?v(?:=|\\u003d)([A-Za-z0-9_-]{11})""", RegexOption.IGNORE_CASE).find(text)
        if (m3 != null) return m3.groupValues[1]

        val m4 = Regex("""(?:music\.)?youtube\.com/watch\?v=([A-Za-z0-9_-]{11})""", RegexOption.IGNORE_CASE).find(text)
        if (m4 != null) return m4.groupValues[1]

        return null
    }
}

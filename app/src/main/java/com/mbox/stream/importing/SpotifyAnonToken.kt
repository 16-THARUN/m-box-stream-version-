package com.mbox.stream.importing

import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class AnonToken(
    val token: String,
    val expirationTimestampMs: Long
)

object SpotifyAnonToken {

    private const val TAG = "MBoxStream"
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    private val gson = Gson()

    @Volatile
    private var cachedToken: AnonToken? = null

    suspend fun getToken(forceRefresh: Boolean = false): String? = withContext(Dispatchers.IO) {
        val current = cachedToken
        val now = System.currentTimeMillis()

        if (!forceRefresh && current != null && (current.expirationTimestampMs - now) > 60000L) {
            return@withContext current.token
        }

        try {
            val embedUrl = "https://open.spotify.com/embed/playlist/37i9dQZF1DXcBWIGoYBM5M"
            val conn = URL(embedUrl).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")

            if (conn.responseCode in 200..299) {
                val html = conn.inputStream.bufferedReader().readText()
                val scriptMatch = Regex("<script\\s+id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).find(html)
                if (scriptMatch != null) {
                    val root = gson.fromJson(scriptMatch.groupValues[1], JsonObject::class.java)
                    val token = findStringValue(root, "accessToken")
                    val exp = findLongValue(root, "accessTokenExpirationTimestampMs") ?: (now + 3600000L)

                    if (!token.isNullOrBlank()) {
                        val expiresInSec = (exp - now) / 1000L
                        try { Log.i(TAG, "MBoxStream spotify token ok expiresIn=${expiresInSec}s") } catch (_: Throwable) {}
                        cachedToken = AnonToken(token, exp)
                        return@withContext token
                    }
                }
            }
        } catch (e: Exception) {
            try { Log.w(TAG, "Failed to fetch Spotify anon token: ${e.message}") } catch (_: Throwable) {}
        }

        return@withContext cachedToken?.token
    }

    private fun findStringValue(element: JsonElement, keyName: String): String? {
        if (element.isJsonObject) {
            val obj = element.asJsonObject
            if (obj.has(keyName) && !obj.get(keyName).isJsonNull) {
                val v = obj.get(keyName)
                if (v.isJsonPrimitive) return v.asString
            }
            for ((_, child) in obj.entrySet()) {
                val res = findStringValue(child, keyName)
                if (res != null) return res
            }
        } else if (element.isJsonArray) {
            val arr = element.asJsonArray
            for (i in 0 until arr.size()) {
                val res = findStringValue(arr[i], keyName)
                if (res != null) return res
            }
        }
        return null
    }

    private fun findLongValue(element: JsonElement, keyName: String): Long? {
        if (element.isJsonObject) {
            val obj = element.asJsonObject
            if (obj.has(keyName) && !obj.get(keyName).isJsonNull) {
                val v = obj.get(keyName)
                if (v.isJsonPrimitive) return try { v.asLong } catch (_: Exception) { null }
            }
            for ((_, child) in obj.entrySet()) {
                val res = findLongValue(child, keyName)
                if (res != null) return res
            }
        } else if (element.isJsonArray) {
            val arr = element.asJsonArray
            for (i in 0 until arr.size()) {
                val res = findLongValue(arr[i], keyName)
                if (res != null) return res
            }
        }
        return null
    }
}

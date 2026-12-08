package com.mbox.stream.importing

import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.mbox.stream.csv.ImportRow
import com.mbox.stream.csv.TitleNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class SpotifyEmbedResult(
    val playlistName: String,
    val items: List<ImportRow>,
    val totalCount: Int
)

object SpotifyEmbedReader {

    private const val TAG = "MBoxStream"
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    private val gson = Gson()

    private fun logI(tag: String, msg: String) {
        try { Log.i(tag, msg) } catch (_: Throwable) { println("[$tag] $msg") }
    }

    private fun logE(tag: String, msg: String) {
        try { Log.e(tag, msg) } catch (_: Throwable) { println("[$tag] ERROR: $msg") }
    }

    private fun logW(tag: String, msg: String) {
        try { Log.w(tag, msg) } catch (_: Throwable) { println("[$tag] WARN: $msg") }
    }

    suspend fun read(playlistId: String): SpotifyEmbedResult = withContext(Dispatchers.IO) {
        val embedUrl = "https://open.spotify.com/embed/playlist/$playlistId"
        val conn = URL(embedUrl).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")

        val responseCode = conn.responseCode
        if (responseCode == 404) {
            logE(TAG, "MBoxStream spotify embed error=not_found http=404")
            throw IllegalStateException("This Spotify playlist is private or doesn't exist.")
        } else if (responseCode !in 200..299) {
            logE(TAG, "MBoxStream spotify embed error=http_error http=$responseCode")
            throw RuntimeException("HTTP $responseCode from Spotify embed")
        }

        val html = conn.inputStream.bufferedReader().readText()
        val result = parseEmbedHtml(html)
        if (result.items.isEmpty()) {
            logE(TAG, "MBoxStream spotify embed error=no_tracks http=200")
            throw IllegalStateException("No tracks found in public Spotify embed")
        }

        result
    }

    fun parseEmbedHtml(html: String): SpotifyEmbedResult {
        val scriptMatch = Regex("<script\\s+id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).find(html)
        if (scriptMatch == null) {
            logW(TAG, "MBoxStream spotify embed error=no_next_data http=200")
            return SpotifyEmbedResult("Spotify Playlist", emptyList(), 0)
        }

        val jsonStr = scriptMatch.groupValues[1]
        val root = gson.fromJson(jsonStr, JsonObject::class.java)

        return parseEmbedJson(root)
    }

    fun parseEmbedJson(root: JsonObject): SpotifyEmbedResult {
        var entityObj: JsonObject? = null
        var foundPath = "unknown"

        try {
            val props = root.getAsJsonObject("props")
            val pageProps = props?.getAsJsonObject("pageProps")
            val state = pageProps?.getAsJsonObject("state")
            val data = state?.getAsJsonObject("data")
            entityObj = data?.getAsJsonObject("entity")
            if (entityObj != null) {
                foundPath = "props.pageProps.state.data.entity"
            }
        } catch (_: Exception) {}

        if (entityObj == null) {
            val fallback = findEntityWithTrackList(root)
            if (fallback != null) {
                entityObj = fallback.first
                foundPath = fallback.second
            }
        }

        if (entityObj == null) {
            logW(TAG, "MBoxStream spotify embed error=entity_not_found http=200")
            return SpotifyEmbedResult("Spotify Playlist", emptyList(), 0)
        }

        val playlistName = (entityObj.get("title")?.asString ?: entityObj.get("name")?.asString ?: "Spotify Playlist").ifBlank { "Spotify Playlist" }
        val totalCount = entityObj.get("trackCount")?.asInt ?: entityObj.get("total")?.asInt ?: 0

        val trackListArray = entityObj.getAsJsonArray("trackList") ?: JsonArray()
        val tracks = mutableListOf<ImportRow>()

        for (i in 0 until trackListArray.size()) {
            val tObj = trackListArray[i].asJsonObject ?: continue
            val title = tObj.get("title")?.asString ?: "Unknown Title"
            val subtitle = tObj.get("subtitle")?.asString ?: ""
            val durationMs = tObj.get("duration")?.asLong?.let { if (it > 0) it else null }
            val uri = tObj.get("uri")?.asString ?: ""

            val artistsList = if (subtitle.isNotBlank()) {
                subtitle.split(Regex("\\s*(?:,|&)\\s*")).map { it.trim() }.filter { it.isNotBlank() }
            } else emptyList()

            val trackId = uri.removePrefix("spotify:track:")
            val trackUrl = if (trackId.isNotBlank()) "https://open.spotify.com/track/$trackId" else ""

            tracks.add(
                ImportRow(
                    position = tracks.size + 1,
                    title = title,
                    artists = artistsList,
                    album = "",
                    durationMs = durationMs,
                    isrc = "",
                    sourceUrl = trackUrl,
                    videoId = "",
                    matchStatus = "notfound",
                    matchScore = null,
                    keep = true,
                    versionTag = TitleNormalizer.versionTag(title)
                )
            )
        }

        val effectiveTotal = if (totalCount > 0) totalCount else tracks.size
        logI(TAG, "MBoxStream spotify embed path=$foundPath tracks=${tracks.size} total=$effectiveTotal")

        return SpotifyEmbedResult(
            playlistName = playlistName,
            items = tracks,
            totalCount = effectiveTotal
        )
    }

    private fun findEntityWithTrackList(element: JsonElement, currentPath: String = "$"): Pair<JsonObject, String>? {
        if (element.isJsonObject) {
            val obj = element.asJsonObject
            if (obj.has("trackList") && obj.get("trackList").isJsonArray) {
                return Pair(obj, currentPath)
            }
            for ((key, child) in obj.entrySet()) {
                val res = findEntityWithTrackList(child, "$currentPath.$key")
                if (res != null) return res
            }
        } else if (element.isJsonArray) {
            val arr = element.asJsonArray
            for (i in 0 until arr.size()) {
                val res = findEntityWithTrackList(arr[i], "$currentPath[$i]")
                if (res != null) return res
            }
        }
        return null
    }
}

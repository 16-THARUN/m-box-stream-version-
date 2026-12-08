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
        val scriptMatch = Regex("<script\\s+id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).find(html)
        if (scriptMatch == null) {
            logW(TAG, "MBoxStream spotify embed error=no_next_data http=200")
            throw IllegalStateException("No tracks found in public Spotify embed")
        }

        val jsonStr = scriptMatch.groupValues[1]
        val root = gson.fromJson(jsonStr, JsonObject::class.java)

        val initialResult = parseEmbedJson(root)
        val firstPageTracks = initialResult.items

        if (firstPageTracks.isEmpty()) {
            logE(TAG, "MBoxStream spotify embed error=no_tracks http=200")
            throw IllegalStateException("No tracks found in public Spotify embed")
        }

        var totalCount = initialResult.totalCount
        var totalSource = "embed-field"

        if (totalCount <= firstPageTracks.size) {
            val ogTotal = fetchOgTotal(playlistId)
            if (ogTotal > firstPageTracks.size) {
                totalCount = ogTotal
                totalSource = "og"
            }
        }

        logI(TAG, "MBoxStream spotify total source=$totalSource total=$totalCount listed=${firstPageTracks.size}")

        val accessToken = findStringValue(root, "accessToken")
        var finalTracks = firstPageTracks

        if (!accessToken.isNullOrBlank() && totalCount > firstPageTracks.size) {
            finalTracks = fetchRemainingPages(
                playlistId = playlistId,
                accessToken = accessToken,
                startOffset = firstPageTracks.size,
                totalCount = totalCount,
                initialItems = firstPageTracks
            )
        }

        val viaStr = if (finalTracks.size > firstPageTracks.size) "embed+pages" else "embed"
        logI(TAG, "MBoxStream spotify read total=$totalCount got=${finalTracks.size} via=$viaStr")

        SpotifyEmbedResult(
            playlistName = initialResult.playlistName,
            items = finalTracks,
            totalCount = totalCount
        )
    }

    private fun fetchOgTotal(playlistId: String): Int {
        try {
            val url = "https://open.spotify.com/playlist/$playlistId"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode in 200..299) {
                val html = conn.inputStream.bufferedReader().readText()
                val match = Regex("""meta\s+(?:property="og:description"|name="description")\s+content="[^"]*?(\d[\d,]*)\s+(?:items|songs|tracks)""", RegexOption.IGNORE_CASE).find(html)
                if (match != null) {
                    val countStr = match.groupValues[1].replace(",", "")
                    return countStr.toIntOrNull() ?: 0
                }
            }
        } catch (e: Exception) {
            logW(TAG, "MBoxStream og total fetch failed: ${e.message}")
        }
        return 0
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
                    matchStatus = "",
                    matchScore = null,
                    keep = true,
                    versionTag = TitleNormalizer.versionTag(title),
                    spotifyTrackId = trackId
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

    suspend fun fetchRemainingPages(
        playlistId: String,
        accessToken: String,
        startOffset: Int,
        totalCount: Int,
        initialItems: List<ImportRow>
    ): List<ImportRow> = withContext(Dispatchers.IO) {
        val allItems = initialItems.toMutableList()
        var offset = startOffset

        while (offset < totalCount) {
            kotlinx.coroutines.delay(1000)

            var pageUrl = "https://api.spotify.com/v1/playlists/$playlistId/items?offset=$offset&limit=100"
            var conn = URL(pageUrl).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("Authorization", "Bearer $accessToken")
            conn.setRequestProperty("User-Agent", USER_AGENT)

            var code = conn.responseCode
            if (code == 404) {
                pageUrl = "https://api.spotify.com/v1/playlists/$playlistId/tracks?offset=$offset&limit=100"
                conn = URL(pageUrl).openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.setRequestProperty("Authorization", "Bearer $accessToken")
                conn.setRequestProperty("User-Agent", USER_AGENT)
                code = conn.responseCode
            }

            if (code !in 200..299) {
                logW(TAG, "MBoxStream spotify page offset=$offset http=$code got=0")
                break
            }

            val jsonStr = conn.inputStream.bufferedReader().readText()
            val root = gson.fromJson(jsonStr, JsonObject::class.java)
            val itemsArray = root.getAsJsonArray("items") ?: root.getAsJsonObject("tracks")?.getAsJsonArray("items")

            if (itemsArray == null || itemsArray.size() == 0) {
                logI(TAG, "MBoxStream spotify page offset=$offset http=$code got=0")
                break
            }

            val pageTracks = mutableListOf<ImportRow>()
            for (i in 0 until itemsArray.size()) {
                val itemObj = itemsArray[i].asJsonObject ?: continue
                val trackObj = itemObj.getAsJsonObject("item") ?: itemObj.getAsJsonObject("track") ?: continue

                val title = trackObj.get("name")?.asString ?: "Unknown Title"
                val artistsArray = trackObj.getAsJsonArray("artists")
                val artistsList = mutableListOf<String>()
                if (artistsArray != null) {
                    for (j in 0 until artistsArray.size()) {
                        val aName = artistsArray[j].asJsonObject?.get("name")?.asString
                        if (!aName.isNullOrBlank()) artistsList.add(aName)
                    }
                }

                val albumObj = trackObj.getAsJsonObject("album")
                val albumName = albumObj?.get("name")?.asString ?: ""
                val durationMs = trackObj.get("duration_ms")?.asLong?.let { if (it > 0) it else null }

                val externalIds = trackObj.getAsJsonObject("external_ids")
                val isrc = externalIds?.get("isrc")?.asString?.uppercase() ?: ""

                val externalUrls = trackObj.getAsJsonObject("external_urls")
                val spotifyUrl = externalUrls?.get("spotify")?.asString ?: ""

                pageTracks.add(
                    ImportRow(
                        position = allItems.size + pageTracks.size + 1,
                        title = title,
                        artists = artistsList,
                        album = albumName,
                        durationMs = durationMs,
                        isrc = isrc,
                        sourceUrl = spotifyUrl,
                        videoId = "",
                        matchStatus = "",
                        matchScore = null,
                        keep = true,
                        versionTag = TitleNormalizer.versionTag(title)
                    )
                )
            }

            logI(TAG, "MBoxStream spotify page offset=$offset http=$code got=${pageTracks.size}")
            allItems.addAll(pageTracks)

            if (pageTracks.size < 100) break
            offset += 100
        }

        allItems
    }

    fun findStringValue(element: JsonElement, keyName: String): String? {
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

package com.mbox.stream.importing

import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.mbox.stream.csv.ImportRow
import com.mbox.stream.csv.TitleNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class PathfinderPlaylistResult(
    val playlistName: String,
    val items: List<ImportRow>,
    val totalCount: Int,
    val pageCount: Int,
    val skippedCount: Int
)

object SpotifyPathfinderReader {

    private const val TAG = "MBoxStream"
    const val FETCH_PLAYLIST_HASH = "a65e12194ed5fc443a1cdebed5fabe33ca5b07b987185d63c72483867ad13cb4"
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    private val gson = Gson()

    suspend fun getTrack(trackId: String): ImportRow? = withContext(Dispatchers.IO) {
        val cleanId = trackId.trim().removePrefix("spotify:track:").substringBefore("?").trim()
        if (cleanId.isBlank() || cleanId.length != 22) return@withContext null
        var token = SpotifyAnonToken.getToken() ?: return@withContext null

        val variablesJson = "{\"uri\":\"spotify:track:$cleanId\"}"
        val extensionsJson = "{\"persistedQuery\":{\"version\":1,\"sha256Hash\":\"$FETCH_PLAYLIST_HASH\"}}"

        val urlStr = "https://api-partner.spotify.com/pathfinder/v1/query?" +
                "operationName=getTrack" +
                "&variables=" + URLEncoder.encode(variablesJson, "UTF-8") +
                "&extensions=" + URLEncoder.encode(extensionsJson, "UTF-8")

        try {
            val conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("app-platform", "WebPlayer")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", USER_AGENT)

            if (conn.responseCode in 200..299) {
                val jsonStr = conn.inputStream.bufferedReader().readText()
                val root = gson.fromJson(jsonStr, JsonObject::class.java)
                val data = root.getAsJsonObject("data")
                val trackData = data?.getAsJsonObject("trackUnion") ?: data?.getAsJsonObject("track")
                if (trackData != null) {
                    val name = trackData.get("name")?.asString ?: ""
                    val isPlayable = trackData.getAsJsonObject("playability")?.get("playable")?.asBoolean ?: true
                    if (name.isNotBlank() && isPlayable) {
                        val durationMs = trackData.getAsJsonObject("trackDuration")?.get("totalMilliseconds")?.asLong
                        val artistsList = mutableListOf<String>()
                        val artistsItems = trackData.getAsJsonObject("artists")?.getAsJsonArray("items")
                        if (artistsItems != null) {
                            for (j in 0 until artistsItems.size()) {
                                val aName = artistsItems[j].asJsonObject?.getAsJsonObject("profile")?.get("name")?.asString
                                if (!aName.isNullOrBlank()) artistsList.add(aName)
                            }
                        }
                        val albumName = trackData.getAsJsonObject("albumOfTrack")?.get("name")?.asString ?: ""
                        return@withContext ImportRow(
                            position = 0,
                            title = name,
                            artists = artistsList,
                            album = albumName,
                            durationMs = durationMs,
                            isrc = "",
                            sourceUrl = "https://open.spotify.com/track/$cleanId",
                            videoId = "",
                            matchStatus = "",
                            matchScore = null,
                            keep = true,
                            versionTag = TitleNormalizer.versionTag(name),
                            spotifyTrackId = cleanId
                        )
                    }
                }
            }
        } catch (e: Exception) {
            try { Log.w(TAG, "MBoxStream spotify getTrack error id=$cleanId: ${e.message}") } catch (_: Throwable) {}
        }
        return@withContext null
    }

    suspend fun read(playlistId: String): PathfinderPlaylistResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        var token = SpotifyAnonToken.getToken()
        if (token.isNullOrBlank()) {
            throw IllegalStateException("Failed to obtain Spotify anonymous token")
        }

        val allItems = mutableListOf<ImportRow>()
        var offset = 0
        var totalCount = 0
        var playlistName = "Spotify Playlist"
        var pageCount = 0
        var totalSkipped = 0

        while (offset == 0 || offset < totalCount) {
            val pageStartTimeMs = System.currentTimeMillis()
            var tryNum = 1
            var backoffMs = 2000L
            var pageSuccess = false

            while (System.currentTimeMillis() - pageStartTimeMs < 600000L) { // max 10 min per page
                if (tryNum > 1) {
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(60000L)
                } else if (offset > 0) {
                    delay(300) // 300ms spacing between normal pages
                }

                val variablesJson = "{\"uri\":\"spotify:playlist:$playlistId\",\"offset\":$offset,\"limit\":100,\"enableWatchFeedEntrypoint\":false}"
                val extensionsJson = "{\"persistedQuery\":{\"version\":1,\"sha256Hash\":\"$FETCH_PLAYLIST_HASH\"}}"

                val urlStr = "https://api-partner.spotify.com/pathfinder/v1/query?" +
                        "operationName=fetchPlaylist" +
                        "&variables=" + URLEncoder.encode(variablesJson, "UTF-8") +
                        "&extensions=" + URLEncoder.encode(extensionsJson, "UTF-8")

                val conn = URL(urlStr).openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 15000
                conn.readTimeout = 15000
                conn.setRequestProperty("Authorization", "Bearer $token")
                conn.setRequestProperty("app-platform", "WebPlayer")
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("User-Agent", USER_AGENT)

                val responseCode = conn.responseCode

                if (responseCode == 401) {
                    try { Log.w(TAG, "MBoxStream spotify page 401 at offset $offset, refreshing token") } catch (_: Throwable) {}
                    val newToken = SpotifyAnonToken.getToken(forceRefresh = true)
                    if (!newToken.isNullOrBlank()) {
                        token = newToken
                    }
                    tryNum++
                    continue
                }

                if (responseCode in 400..599 && responseCode != 404) {
                    val retryAfter = conn.getHeaderField("Retry-After")?.toLongOrNull()
                    if (retryAfter != null && retryAfter > 0) {
                        backoffMs = retryAfter * 1000L
                    }
                    try { Log.w(TAG, "MBoxStream spotify page offset=$offset http=$responseCode got=0 try=$tryNum") } catch (_: Throwable) {}
                    tryNum++
                    continue
                }

                if (responseCode in 200..299) {
                    val jsonStr = conn.inputStream.bufferedReader().readText()

                    if (jsonStr.contains("PersistedQueryNotFound")) {
                        try { Log.e(TAG, "MBoxStream spotify pathfinder hash rotated") } catch (_: Throwable) {}
                        throw IllegalStateException("Spotify pathfinder hash rotated")
                    }

                    val root = gson.fromJson(jsonStr, JsonObject::class.java)
                    val parseResult = parsePathfinderPage(root, offset)

                    if (playlistName == "Spotify Playlist" && parseResult.playlistName != "Spotify Playlist") {
                        playlistName = parseResult.playlistName
                    }

                    if (parseResult.totalCount > 0) {
                        totalCount = parseResult.totalCount
                        if (offset == 0) {
                            try { Log.i(TAG, "MBoxStream spotify total source=pathfinder total=$totalCount") } catch (_: Throwable) {}
                        }
                    }

                    allItems.addAll(parseResult.items)
                    totalSkipped += parseResult.skippedCount
                    pageCount++
                    pageSuccess = true

                    try { Log.i(TAG, "MBoxStream spotify page offset=$offset http=$responseCode got=${parseResult.items.size} try=$tryNum") } catch (_: Throwable) {}
                    break
                } else {
                    try { Log.w(TAG, "MBoxStream spotify page offset=$offset http=$responseCode got=0 try=$tryNum") } catch (_: Throwable) {}
                    tryNum++
                }
            }

            if (!pageSuccess) {
                try { Log.w(TAG, "MBoxStream spotify page offset=$offset failed after multiple retries, stopping") } catch (_: Throwable) {}
                break
            }

            offset += 100
        }

        val totalMs = System.currentTimeMillis() - startMs
        try { Log.i(TAG, "MBoxStream spotify read total=$totalCount got=${allItems.size} via=pathfinder pages=$pageCount ms=$totalMs") } catch (_: Throwable) {}

        PathfinderPlaylistResult(
            playlistName = playlistName,
            items = allItems,
            totalCount = totalCount,
            pageCount = pageCount,
            skippedCount = totalSkipped
        )
    }

    fun parsePathfinderPage(root: JsonObject, baseOffset: Int): PathfinderPlaylistResult {
        var playlistName = "Spotify Playlist"
        var totalCount = 0
        var skipped = 0
        val items = mutableListOf<ImportRow>()

        val data = root.getAsJsonObject("data")
        val playlistV2 = data?.getAsJsonObject("playlistV2") ?: return PathfinderPlaylistResult(playlistName, items, 0, 0, 0)

        playlistName = playlistV2.get("name")?.asString ?: "Spotify Playlist"
        val content = playlistV2.getAsJsonObject("content")
        totalCount = content?.get("totalCount")?.asInt ?: 0

        val itemsArray = content?.getAsJsonArray("items") ?: JsonArray()

        for (i in 0 until itemsArray.size()) {
            val itemObj = itemsArray[i].asJsonObject ?: continue
            val itemV2 = itemObj.getAsJsonObject("itemV2")
            val trackData = itemV2?.getAsJsonObject("data") ?: itemObj.getAsJsonObject("data")

            val typeName = trackData?.get("__typename")?.asString ?: ""
            if (typeName != "Track") {
                skipped++
                continue
            }

            val title = trackData.get("name")?.asString ?: ""
            val uri = trackData.get("uri")?.asString ?: ""
            val durationMs = trackData.getAsJsonObject("trackDuration")?.get("totalMilliseconds")?.asLong

            // Artists
            val artistsList = mutableListOf<String>()
            val artistsItems = trackData.getAsJsonObject("artists")?.getAsJsonArray("items")
            if (artistsItems != null) {
                for (j in 0 until artistsItems.size()) {
                    val aObj = artistsItems[j].asJsonObject
                    val aName = aObj?.getAsJsonObject("profile")?.get("name")?.asString
                    if (!aName.isNullOrBlank()) artistsList.add(aName)
                }
            }

            // Album & Art
            val albumObj = trackData.getAsJsonObject("albumOfTrack")
            val albumName = albumObj?.get("name")?.asString ?: ""
            var artUrl = ""

            val coverArtSources = albumObj?.getAsJsonObject("coverArt")?.getAsJsonArray("sources")
            if (coverArtSources != null && coverArtSources.size() > 0) {
                var maxW = 0
                for (k in 0 until coverArtSources.size()) {
                    val src = coverArtSources[k].asJsonObject ?: continue
                    val w = src.get("width")?.asInt ?: 0
                    val url = src.get("url")?.asString ?: ""
                    if (url.isNotBlank() && w >= maxW) {
                        maxW = w
                        artUrl = url
                    }
                }
            }

            val trackId = uri.removePrefix("spotify:track:")
            val trackUrl = if (trackId.isNotBlank()) "https://open.spotify.com/track/$trackId" else uri

            items.add(
                ImportRow(
                    position = baseOffset + items.size + 1,
                    title = title,
                    artists = artistsList,
                    album = albumName,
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

        return PathfinderPlaylistResult(
            playlistName = playlistName,
            items = items,
            totalCount = totalCount,
            pageCount = 1,
            skippedCount = skipped
        )
    }
}

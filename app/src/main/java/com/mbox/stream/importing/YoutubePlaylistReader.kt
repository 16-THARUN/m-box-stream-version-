package com.mbox.stream.importing

import android.util.Log
import com.mbox.source.youtube.YouTubeMusicSource
import com.mbox.source.youtube.videoIdFromUrl
import com.mbox.stream.csv.ImportRow
import com.mbox.stream.csv.TitleNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

data class YoutubePlaylistResult(
    val playlistName: String,
    val items: List<ImportRow>,
    val pageCount: Int
)

object YoutubePlaylistReader {

    private const val TAG = "MBoxStream"

    fun isYoutubePlaylistUrl(url: String): Boolean {
        val u = url.trim()
        return (u.contains("youtube.com/playlist") ||
                u.contains("music.youtube.com/playlist") ||
                u.contains("list=")) &&
                extractListId(u).isNotBlank()
    }

    fun extractListId(url: String): String {
        val regex = Regex("[?&]list=([A-Za-z0-9_-]+)")
        val match = regex.find(url.trim())
        return match?.groupValues?.get(1) ?: ""
    }

    suspend fun read(url: String): YoutubePlaylistResult = withContext(Dispatchers.IO) {
        YouTubeMusicSource.ensureInitialized()

        val listId = extractListId(url)
        if (listId.isBlank()) {
            throw IllegalArgumentException("Invalid YouTube playlist link")
        }

        if (listId.startsWith("RD", ignoreCase = true)) {
            throw IllegalArgumentException("This is a mix, not a saved playlist")
        }

        val playlistUrl = "https://www.youtube.com/playlist?list=$listId"
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, playlistUrl)

        val playlistName = info.name ?: "YouTube Playlist"
        val allStreamItems = mutableListOf<StreamInfoItem>()

        val firstPageItems = info.relatedItems.filterIsInstance<StreamInfoItem>()
        allStreamItems.addAll(firstPageItems)

        var pageCount = 1
        var nextPage = info.nextPage

        while (nextPage != null) {
            try {
                val moreItems = PlaylistInfo.getMoreItems(ServiceList.YouTube, playlistUrl, nextPage)
                allStreamItems.addAll(moreItems.items.filterIsInstance<StreamInfoItem>())
                nextPage = moreItems.nextPage
                pageCount++
            } catch (e: Exception) {
                Log.w(TAG, "Error fetching next playlist page: ${e.message}")
                break
            }
        }

        val importRows = allStreamItems.mapIndexed { idx, item ->
            val vid = videoIdFromUrl(item.url) ?: ""
            val title = item.name ?: "Unknown Title"
            val rawUploader = item.uploaderName ?: ""
            val uploader = rawUploader.replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "").trim()
            val durationMs = if (item.duration > 0) item.duration * 1000L else null

            val rawArt = item.thumbnails.sortedByDescending { it.width }.firstOrNull()?.url
            val artUrl = YouTubeMusicSource.getHighResArtworkUrl(rawArt) ?: if (vid.isNotBlank()) "https://i.ytimg.com/vi/$vid/hqdefault.jpg" else ""

            ImportRow(
                position = idx + 1,
                title = title,
                artists = if (uploader.isNotBlank()) listOf(uploader) else emptyList(),
                album = "",
                durationMs = durationMs,
                sourceUrl = artUrl.ifBlank { item.url ?: "https://www.youtube.com/watch?v=$vid" },
                videoId = vid,
                matchScore = if (vid.isNotBlank()) 1.0f else null,
                matchStatus = if (vid.isNotBlank()) "source" else "",
                keep = true,
                versionTag = TitleNormalizer.versionTag(title)
            )
        }

        Log.i(TAG, "MBoxStream import source=youtube list=$listId items=${importRows.size} pages=$pageCount")

        YoutubePlaylistResult(
            playlistName = playlistName,
            items = importRows,
            pageCount = pageCount
        )
    }
}

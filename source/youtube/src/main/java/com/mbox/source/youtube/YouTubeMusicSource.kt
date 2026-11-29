package com.mbox.source.youtube

import android.util.Log
import com.mediaplayer.data.model.MusicSource
import com.mediaplayer.data.model.ResolvedStream
import com.mediaplayer.data.model.SourceTrack
import kotlinx.coroutines.*
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

fun videoIdFromUrl(url: String): String? {
    if (url.isBlank()) return null
    val trimmed = url.trim()

    if (trimmed.matches(Regex("^[A-Za-z0-9_-]{11}$"))) {
        return trimmed
    }

    val vParamRegex = Regex("[?&]v=([A-Za-z0-9_-]{11})")
    val vMatch = vParamRegex.find(trimmed)
    if (vMatch != null) {
        return vMatch.groupValues[1]
    }

    val youtuBeRegex = Regex("youtu\\.be/([A-Za-z0-9_-]{11})")
    val youtuBeMatch = youtuBeRegex.find(trimmed)
    if (youtuBeMatch != null) {
        return youtuBeMatch.groupValues[1]
    }

    return null
}

@Singleton
class YouTubeMusicSource @Inject constructor() : MusicSource {

    override val id: String = "youtube"
    override val displayName: String = "YouTube Music"
    override val unofficial: Boolean = true

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val inFlightResolves = ConcurrentHashMap<String, Deferred<ResolvedStream>>()
    private val inFlightRadioFetches = ConcurrentHashMap<String, Deferred<List<SourceTrack>>>()
    private val linkCache = ConcurrentHashMap<String, Pair<ResolvedStream, Long>>()

    fun getCachedStream(videoId: String): ResolvedStream? {
        val cleanId = videoIdFromUrl(videoId) ?: videoId
        val cached = linkCache[cleanId] ?: return null
        if (System.currentTimeMillis() < cached.second - 60000L) {
            return cached.first
        }
        return null
    }

    companion object {
        private const val TAG = "MBoxStream"
        private val initialized = AtomicBoolean(false)

        fun ensureInitialized() {
            if (initialized.compareAndSet(false, true)) {
                try {
                    NewPipe.init(
                        YouTubeDownloader.create(),
                        Localization.fromLocale(Locale.getDefault())
                    )
                    Log.i(TAG, "NewPipeExtractor initialized successfully")
                } catch (e: Exception) {
                    Log.e(TAG, "NewPipeExtractor init error: ${e.message}", e)
                }
            }
        }

        fun getHighResArtworkUrl(url: String?): String? {
            if (url.isNullOrBlank()) return null
            return when {
                url.contains("googleusercontent.com") -> {
                    val baseUrl = url.substringBefore("=")
                    "$baseUrl=w1200-h1200"
                }
                url.contains("i.ytimg.com") -> {
                    url.replace("hqdefault.jpg", "maxresdefault.jpg")
                        .replace("mqdefault.jpg", "maxresdefault.jpg")
                        .replace("default.jpg", "maxresdefault.jpg")
                }
                else -> url
            }
        }
    }

    init {
        ensureInitialized()
    }

    override suspend fun search(query: String): List<SourceTrack> = withContext(Dispatchers.IO) {
        ensureInitialized()
        Log.i(TAG, "search() query: '$query'")
        val service = ServiceList.YouTube
        val searchInfo = SearchInfo.getInfo(
            service,
            service.searchQHFactory.fromQuery(query, listOf("music_songs"), "")
        )

        val results = searchInfo.relatedItems
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { item ->
                val rawArt = item.thumbnails?.sortedByDescending { it.width }?.firstOrNull()?.url
                val rawUrl = item.url ?: return@mapNotNull null
                val videoId = videoIdFromUrl(rawUrl) ?: return@mapNotNull null

                SourceTrack(
                    id = videoId,
                    title = item.name ?: "Unknown Title",
                    artist = item.uploaderName ?: "Unknown Artist",
                    album = "YouTube Music",
                    durationMs = if (item.duration > 0) item.duration * 1000L else 0L,
                    artworkUrl = getHighResArtworkUrl(rawArt) ?: rawArt,
                    sourceId = id
                )
            }
        Log.i(TAG, "search() returned ${results.size} tracks")
        results
    }

    suspend fun fetchRadioMix(seedTrackId: String): List<SourceTrack> = withContext(Dispatchers.IO) {
        ensureInitialized()
        val videoId = videoIdFromUrl(seedTrackId) ?: seedTrackId
        if (inFlightRadioFetches.containsKey(videoId)) {
            Log.i(TAG, "radio fetch skipped (already running) seed=$videoId")
            return@withContext emptyList()
        }

        val deferred = inFlightRadioFetches.computeIfAbsent(videoId) { id ->
            scope.async(Dispatchers.IO) {
                try {
                    fetchRadioMixInternal(id)
                } finally {
                    inFlightRadioFetches.remove(id)
                }
            }
        }

        deferred.await()
    }

    private fun fetchRadioMixInternal(videoId: String): List<SourceTrack> {
        Log.i(TAG, "radio fetch start seed=$videoId source=mix")
        return try {
            val service = ServiceList.YouTube
            val playlistUrl = "https://www.youtube.com/watch?v=$videoId&list=RDAMVM$videoId"
            val playlistInfo = PlaylistInfo.getInfo(service, playlistUrl)
            val items = playlistInfo.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { item ->
                    val rawArt = item.thumbnails?.sortedByDescending { it.width }?.firstOrNull()?.url
                    val rawUrl = item.url ?: return@mapNotNull null
                    val itemVideoId = videoIdFromUrl(rawUrl) ?: return@mapNotNull null

                    SourceTrack(
                        id = itemVideoId,
                        title = item.name ?: "Unknown Title",
                        artist = item.uploaderName ?: "Unknown Artist",
                        album = "YouTube Music",
                        durationMs = if (item.duration > 0) item.duration * 1000L else 0L,
                        artworkUrl = getHighResArtworkUrl(rawArt) ?: rawArt,
                        sourceId = id
                    )
                }
            Log.i(TAG, "radio items added=${items.size} waiting=${items.size}")
            items
        } catch (e: Exception) {
            Log.w(TAG, "Radio mix fetch failed: ${e.message}, trying related fallback")
            try {
                val streamInfo = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
                val related = streamInfo.relatedItems
                    .filterIsInstance<StreamInfoItem>()
                    .mapNotNull { item ->
                        val rawArt = item.thumbnails?.sortedByDescending { it.width }?.firstOrNull()?.url
                        val rawUrl = item.url ?: return@mapNotNull null
                        val itemVideoId = videoIdFromUrl(rawUrl) ?: return@mapNotNull null

                        SourceTrack(
                            id = itemVideoId,
                            title = item.name ?: "Unknown Title",
                            artist = item.uploaderName ?: "Unknown Artist",
                            album = "YouTube Music",
                            durationMs = if (item.duration > 0) item.duration * 1000L else 0L,
                            artworkUrl = getHighResArtworkUrl(rawArt) ?: rawArt,
                            sourceId = id
                        )
                    }
                Log.i(TAG, "radio items added=${related.size} waiting=${related.size} (related fallback)")
                related
            } catch (err: Exception) {
                Log.e(TAG, "radio error ${err.message}", err)
                emptyList()
            }
        }
    }

    override suspend fun resolve(track: SourceTrack): ResolvedStream = withContext(Dispatchers.IO) {
        ensureInitialized()
        val videoId = videoIdFromUrl(track.id) ?: track.id

        val cached = getCachedStream(videoId)
        if (cached != null) {
            Log.i(TAG, "link reused id=$videoId")
            return@withContext cached
        }

        val deferred = inFlightResolves.computeIfAbsent(videoId) { id ->
            scope.async(Dispatchers.IO) {
                try {
                    resolveInternal(track, id)
                } finally {
                    inFlightResolves.remove(id)
                }
            }
        }

        deferred.await()
    }

    private suspend fun resolveInternal(track: SourceTrack, videoId: String): ResolvedStream {
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        Log.i(TAG, "resolve() start for videoId: $videoId (${track.title})")

        val streamInfo = try {
            StreamInfo.getInfo(ServiceList.YouTube, watchUrl)
        } catch (e: Exception) {
            Log.w(TAG, "resolve() initial attempt failed for ${track.title}: ${e.message}. Retrying in 500ms...")
            delay(500)
            try {
                StreamInfo.getInfo(ServiceList.YouTube, watchUrl)
            } catch (retryEx: Exception) {
                Log.e(TAG, "resolve() retry failed for ${track.title}: ${retryEx.message}", retryEx)
                throw retryEx
            }
        }

        val audioStreams: List<AudioStream> = streamInfo.audioStreams
        Log.i(TAG, "resolve() found ${audioStreams.size} audio streams")

        if (audioStreams.isEmpty()) {
            val err = IllegalStateException("No audio streams available for this song")
            Log.e(TAG, "resolve() error: ${err.message}", err)
            throw err
        }

        val bestStream = audioStreams
            .sortedWith(
                compareByDescending<AudioStream> { isOpus(it) }
                    .thenByDescending { it.averageBitrate }
            )
            .first()

        val codecName = when {
            isOpus(bestStream) -> "Opus"
            isAac(bestStream) -> "AAC"
            else -> bestStream.format?.name ?: "Audio"
        }

        val formatName = bestStream.format?.name?.lowercase() ?: ""
        val container = when {
            formatName.contains("webm") -> "webm"
            formatName.contains("m4a") -> "m4a"
            else -> "mp4"
        }

        val streamUrl = bestStream.url ?: run {
            val err = IllegalStateException("Stream URL is null")
            Log.e(TAG, "resolve() error: ${err.message}", err)
            throw err
        }

        val hostOnly = try { URI(streamUrl).host ?: "unknown" } catch (_: Exception) { "unknown" }

        val resolved = ResolvedStream(
            url = streamUrl,
            codec = codecName,
            bitrateKbps = if (bestStream.averageBitrate > 0) bestStream.averageBitrate else 160,
            sampleRateHz = 48000,
            container = container,
            lossy = true,
            expiresAtMs = System.currentTimeMillis() + (4 * 60 * 60 * 1000L)
        )

        linkCache[videoId] = Pair(resolved, resolved.expiresAtMs ?: (System.currentTimeMillis() + 14400000L))

        Log.i(
            TAG,
            "resolve() result: codec=${resolved.codec}, bitrate=${resolved.bitrateKbps} kbps, container=${resolved.container}, host=$hostOnly"
        )
        return resolved
    }

    private fun isOpus(stream: AudioStream): Boolean {
        val formatName = stream.format?.name ?: ""
        val codec = stream.codec ?: ""
        return formatName.contains("opus", ignoreCase = true) || codec.contains("opus", ignoreCase = true)
    }

    private fun isAac(stream: AudioStream): Boolean {
        val formatName = stream.format?.name ?: ""
        val codec = stream.codec ?: ""
        return formatName.contains("aac", ignoreCase = true) ||
                formatName.contains("m4a", ignoreCase = true) ||
                codec.contains("mp4a", ignoreCase = true)
    }
}

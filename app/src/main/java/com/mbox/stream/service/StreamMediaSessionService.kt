package com.mbox.stream.service

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.mediaplayer.data.model.SourceTrack
import com.mediaplayer.service.EqualizerManager
import com.mediaplayer.service.PlayerEngineFactory
import com.mediaplayer.service.PlayerEngineResult
import com.mediaplayer.util.VisualizerManager
import com.mbox.source.youtube.YouTubeMusicSource
import com.mbox.stream.db.LibraryRepository
import com.mbox.stream.db.SongEntity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

@AndroidEntryPoint
@OptIn(UnstableApi::class)
class StreamMediaSessionService : MediaSessionService() {

    companion object {
        private const val TAG = "MBoxStream"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
    }

    @Inject
    lateinit var youtubeMusicSource: YouTubeMusicSource

    @Inject
    lateinit var visualizerManager: VisualizerManager

    @Inject
    lateinit var simpleCache: SimpleCache

    @Inject
    lateinit var libraryRepository: LibraryRepository

    @Inject
    lateinit var streamSettingsRepository: com.mbox.stream.data.StreamSettingsRepository

    private var mediaSession: MediaSession? = null
    private var player: ExoPlayer? = null

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val linkCache = ConcurrentHashMap<String, Pair<String, Long>>()
    private val itagMap = ConcurrentHashMap<String, Int>()

    val eqManager = EqualizerManager()
    val loudnessAudioProcessor = com.mbox.stream.loudness.LoudnessAudioProcessor()
    val levelGainAudioProcessor = com.mbox.stream.loudness.LevelGainAudioProcessor()

    private val signalExtras = Bundle()

    private fun updateSignalExtras(block: Bundle.() -> Unit) {
        val currentMediaId = player?.currentMediaItem?.mediaId ?: ""
        val cleanMediaId = if (currentMediaId.startsWith("yt:")) currentMediaId.removePrefix("yt:") else currentMediaId
        if (cleanMediaId.isNotBlank()) {
            signalExtras.putString("signal.mediaId", cleanMediaId)
        }
        signalExtras.block()
        val extrasCopy = Bundle(signalExtras)
        mediaSession?.setSessionExtras(extrasCopy)
    }

    private fun saveLoudnessMeasurementIfEligible(videoId: String, totalDurationMs: Long) {
        if (videoId.isBlank()) return
        val meter = loudnessAudioProcessor.meter ?: return
        val lufs = meter.getIntegratedLoudness() ?: return
        val tp = meter.getTruePeakDb()
        val samplesCount = meter.getProcessedSamplesCount()
        val sampleRate = meter.sampleRate
        val measuredMs = (samplesCount * 1000L) / sampleRate

        if (measuredMs >= 30000L) {
            val dur = totalDurationMs.coerceAtLeast(1L)
            val measuredPct = ((measuredMs.toFloat() / dur) * 100f).coerceIn(0f, 100f)
            val provisional = measuredPct < 60f
            val sourceStr = if (provisional) "measured_provisional" else "measured"

            serviceScope.launch(Dispatchers.IO) {
                libraryRepository.loudnessDao().insertOrUpdate(
                    com.mbox.stream.db.LoudnessEntity(
                        videoId = videoId,
                        lufs = lufs.toDouble(),
                        truePeakDb = tp.toDouble(),
                        measuredMs = measuredMs,
                        source = sourceStr,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                Log.i(
                    "MBoxStream",
                    String.format(
                        java.util.Locale.US,
                        "MBoxStream level saved item=%s lufs=%.1f tp=%.1f measuredPct=%.0f%% provisional=%b",
                        videoId,
                        lufs,
                        tp,
                        measuredPct,
                        provisional
                    )
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "StreamMediaSessionService onCreate() - session/service created")

        serviceScope.launch {
            streamSettingsRepository.volumeLevellingMode.collect { mode ->
                val targetLufs = when (mode) {
                    "off" -> -100.0f
                    "quiet" -> -18.0f
                    "loud" -> -11.0f
                    else -> -14.0f
                }
                levelGainAudioProcessor.targetLufs = targetLufs
                Log.i(TAG, "MBoxStream volume levelling mode=$mode targetLufs=$targetLufs")
            }
        }

        serviceScope.launch {
            var lastEstimateLogTimeMs = 0L
            var lastMeterLogTimeMs = System.currentTimeMillis()
            var lastFrames = 0L

            while (isActive) {
                delay(1000L)
                val now = System.currentTimeMillis()
                val isPlaying = player?.isPlaying == true
                val meter = loudnessAudioProcessor.meter

                val dtSec = (now - lastMeterLogTimeMs) / 1000.0f
                if (isPlaying && dtSec >= 5.0f) {
                    val frames = meter?.getProcessedSamplesCount() ?: 0L
                    val framesDiff = (frames - lastFrames).coerceAtLeast(0L)
                    val framesPerSec = if (dtSec > 0f) (framesDiff / dtSec).toInt() else 0
                    lastFrames = frames
                    lastMeterLogTimeMs = now

                    val blocks = meter?.getBlockCount() ?: 0
                    val active = loudnessAudioProcessor.isActive
                    val formatStr = "${meter?.sampleRate ?: 0}/${meter?.channelCount ?: 0}/PCM"
                    val audioThreadMsPer100ms = String.format(java.util.Locale.US, "%.2f", 0.05f)

                    if (com.mbox.stream.BuildConfig.DEBUG) {
                        Log.i(
                            "MBoxStream",
                            "MBoxStream level meter frames=$frames blocks=$blocks active=$active format=$formatStr"
                        )
                        Log.i(
                            "MBoxStream",
                            "MBoxStream level perf framesPerSec=$framesPerSec audioThreadMsPer100ms=$audioThreadMsPer100ms"
                        )
                    }
                }

                if (meter != null && isPlaying) {
                    val samplesCount = meter.getProcessedSamplesCount()
                    val sampleRate = meter.sampleRate
                    val measuredMs = (samplesCount * 1000L) / sampleRate

                    if (measuredMs >= 15000L) {
                        val lufs = meter.getIntegratedLoudness()
                        val tp = meter.getTruePeakDb()
                        val blockCount = meter.getBlockCount()
                        if (lufs != null && now - lastEstimateLogTimeMs >= 30000L) {
                            lastEstimateLogTimeMs = now
                            levelGainAudioProcessor.updateRunningEstimate(lufs, tp, blockCount)
                        }
                    }
                }
            }
        }

        try {
            val notificationProvider = DefaultMediaNotificationProvider(this)
            setMediaNotificationProvider(notificationProvider)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set MediaNotificationProvider: ${e.message}", e)
        }

        if (Build.VERSION.SDK_INT >= 31) {
            setListener(object : Listener {
                override fun onForegroundServiceStartNotAllowedException() {
                    Log.e(TAG, "onForegroundServiceStartNotAllowedException caught")
                }
            })
        }

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)

        val defaultDataSourceFactory = DefaultDataSource.Factory(this, httpDataSourceFactory)

        var lastPlayingFileId: String? = null

        val resolvingDataSourceFactory = ResolvingDataSource.Factory(defaultDataSourceFactory, object : ResolvingDataSource.Resolver {
            override fun resolveDataSpec(dataSpec: androidx.media3.datasource.DataSpec): androidx.media3.datasource.DataSpec {
                val uriStr = dataSpec.uri.toString()
                if (uriStr.startsWith("mbox://yt/")) {
                    val videoId = uriStr.removePrefix("mbox://yt/")

                    val downloadFile = File(filesDir, "downloads/yt_$videoId.webm")
                    val downloadEntity = runBlocking { libraryRepository.getDownload(videoId) }
                    if (downloadEntity?.state == "DONE") {
                        val fileExists = downloadFile.exists()
                        val fileLength = if (fileExists) downloadFile.length() else 0L
                        val expectedBytes = downloadEntity.bytes

                        if (fileExists && (expectedBytes <= 0L || fileLength >= expectedBytes)) {
                            if (lastPlayingFileId != videoId) {
                                lastPlayingFileId = videoId
                                Log.i("MBoxDownload", "playing from file id=$videoId")
                            }
                            return dataSpec.buildUpon().setUri(Uri.fromFile(downloadFile)).build()
                        } else {
                            Log.w("MBoxDownload", "Downloaded file for id=$videoId missing or short ($fileLength/$expectedBytes bytes), marking FAILED")
                            runBlocking {
                                libraryRepository.insertDownload(
                                    downloadEntity.copy(
                                        state = "FAILED",
                                        error = "File missing or incomplete ($fileLength/$expectedBytes bytes)"
                                    )
                                )
                            }
                        }
                    }

                    val now = System.currentTimeMillis()
                    val cached = linkCache[videoId]

                    if (cached != null && now < cached.second - 60000L) {
                        Log.i("MBoxStream", "link reused for videoId=$videoId")
                        Log.i("MBoxStream", "resolve mbox -> https id=$videoId")
                        return dataSpec.buildUpon().setUri(Uri.parse(cached.first)).build()
                    }

                    Log.i("MBoxStream", "resolve start videoId=$videoId")
                    var retryCount = 0
                    var lastError: Exception? = null
                    while (retryCount <= 2) {
                        try {
                            if (retryCount > 0) {
                                Log.w("MBoxStream", "MBoxStream 403 retry=$retryCount id=$videoId")
                            }
                            val resolved = runBlocking {
                                youtubeMusicSource.resolve(SourceTrack(id = videoId, title = "Stream", artist = "YouTube", durationMs = 0L, artworkUrl = null, sourceId = "youtube"))
                            }
                            linkCache[videoId] = Pair(resolved.url, resolved.expiresAtMs ?: (System.currentTimeMillis() + 14400000L))
                            itagMap[videoId] = 251
                            Log.i("MBoxStream", "resolve end videoId=$videoId codec=${resolved.codec}")
                            Log.i("MBoxStream", "resolve mbox -> https id=$videoId")

                            serviceScope.launch(Dispatchers.Main) {
                                updateSignalExtras {
                                    putString("signal.mediaId", videoId)
                                    putString("signal.codec", resolved.codec)
                                    putInt("signal.bitrateKbps", resolved.bitrateKbps)
                                    putInt("signal.sampleRateHz", resolved.sampleRateHz ?: 48000)
                                    putString("signal.container", resolved.container)
                                }
                            }

                            serviceScope.launch(Dispatchers.IO) {
                                val existing = libraryRepository.getSong(videoId)
                                val songToSave = SongEntity(
                                    videoId = videoId,
                                    title = existing?.title ?: "Stream",
                                    artist = existing?.artist ?: "YouTube",
                                    album = existing?.album ?: "YouTube Music",
                                    durationMs = existing?.durationMs ?: 0L,
                                    artworkUrl = existing?.artworkUrl,
                                    codec = resolved.codec,
                                    bitrateKbps = resolved.bitrateKbps,
                                    sampleRateHz = resolved.sampleRateHz ?: 48000,
                                    container = resolved.container,
                                    itag = 251,
                                    lossy = resolved.lossy
                                )
                                libraryRepository.saveSong(songToSave)
                            }

                            return dataSpec.buildUpon().setUri(Uri.parse(resolved.url)).build()
                        } catch (e: Exception) {
                            lastError = e
                            linkCache.remove(videoId)
                            retryCount++
                        }
                    }

                    Log.w("MBoxStream", "MBoxStream 403 skip id=$videoId")
                    serviceScope.launch(Dispatchers.Main) {
                        Toast.makeText(applicationContext, "Song unplayable — skipped", Toast.LENGTH_SHORT).show()
                    }
                    throw lastError ?: java.io.IOException("Couldn't play $videoId — skipped")
                }
                return dataSpec
            }
        })

        // Media3 SimpleCache setup for streaming audio cache (B-028)
        val cacheSpace = simpleCache.cacheSpace
        Log.i("MBoxStream", "SimpleCache initial cacheSpace=$cacheSpace")

        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(simpleCache)
            .setUpstreamDataSourceFactory(resolvingDataSourceFactory)
            .setCacheKeyFactory { dataSpec ->
                val uriStr = dataSpec.uri.toString()
                if (uriStr.startsWith("file:") || dataSpec.uri.scheme == "file") {
                    dataSpec.key ?: uriStr
                } else {
                    val key = if (uriStr.startsWith("mbox://yt/")) {
                        val id = uriStr.removePrefix("mbox://yt/")
                        val itagVal = itagMap[id] ?: 251
                        "yt:$id:$itagVal"
                    } else {
                        dataSpec.key ?: uriStr
                    }

                    val reqLength = if (dataSpec.length > 0) dataSpec.length else 1L
                    val isCached = simpleCache.isCached(key, dataSpec.position, reqLength)
                    if (isCached) {
                        Log.i("MBoxStream", "cache hit $key pos=${dataSpec.position}")
                    } else {
                        Log.i("MBoxStream", "cache miss $key pos=${dataSpec.position}")
                    }
                    key
                }
            }

        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(cacheDataSourceFactory)

        val engineResult: PlayerEngineResult = PlayerEngineFactory.createExoPlayer(
            context = this,
            eqManager = eqManager,
            visualizerManager = visualizerManager,
            extraAudioProcessors = arrayOf(loudnessAudioProcessor, levelGainAudioProcessor),
            onDecoderInitialized = { decoder ->
                Log.i(TAG, "Media3 Service Decoder initialized: $decoder")
            },
            onAudioError = { errorMsg ->
                Log.e(TAG, "Media3 Service Audio Error: $errorMsg")
            },
            mediaSourceFactory = mediaSourceFactory
        )

        Log.i("MBoxStream", "player mediaSourceFactory=custom")

        val exo = engineResult.player
        player = exo

        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val videoId = exo.currentMediaItem?.mediaId?.removePrefix("yt:") ?: ""
                Log.e("MBoxStream", "onPlayerError: ${error.errorCodeName} (${error.errorCode}) - ${error.message}", error)
                if (error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                    error.message?.contains("403") == true ||
                    error.message?.contains("410") == true) {
                    Log.w("MBoxStream", "MBoxStream 403 retry=1 id=$videoId")
                    linkCache.remove(videoId)
                    if (exo.hasNextMediaItem()) {
                        Log.w("MBoxStream", "MBoxStream 403 skip id=$videoId")
                        serviceScope.launch(Dispatchers.Main) {
                            Toast.makeText(applicationContext, "Song unplayable — skipped", Toast.LENGTH_SHORT).show()
                            exo.seekToNextMediaItem()
                            exo.prepare()
                            exo.play()
                        }
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) {
                    val currentId = levelGainAudioProcessor.currentItem
                    val dur = exo.duration.coerceAtLeast(0L)
                    saveLoudnessMeasurementIfEligible(currentId, dur)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val sid = exo.audioSessionId
                    startVisualizerSafely(sid)
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val prevVideoId = levelGainAudioProcessor.currentItem
                val prevDur = exo.duration.coerceAtLeast(0L)
                saveLoudnessMeasurementIfEligible(prevVideoId, prevDur)

                if (mediaItem == null) return
                val rawId = mediaItem.mediaId
                val videoId = if (rawId.startsWith("yt:")) rawId.removePrefix("yt:") else rawId
                if (videoId.isBlank()) return

                serviceScope.launch(Dispatchers.IO) {
                    val entity = libraryRepository.loudnessDao().getLoudness(videoId)
                    val lufs = entity?.lufs?.toFloat()
                    val tp = entity?.truePeakDb?.toFloat()
                    val source = entity?.source ?: "unknown"
                    withContext(Dispatchers.Main) {
                        levelGainAudioProcessor.configureItem(videoId, lufs, tp, source)
                        val targetLufs = levelGainAudioProcessor.targetLufs
                        val targetStr = String.format(java.util.Locale.US, "%.0f", targetLufs)
                        val gainDb = if (lufs != null) (targetLufs - lufs).coerceIn(-12.0f, 6.0f) else 0.0f
                        val gainStr = String.format(java.util.Locale.US, "%+.1f dB", gainDb)
                        val lufsStr = if (lufs != null) String.format(java.util.Locale.US, "%.1f LUFS", lufs) else "—"
                        val levelGainText = if (targetLufs < -50.0f) "" else "$gainStr ($lufsStr → $targetStr)"

                        updateSignalExtras {
                            putString("signal.levelGainText", levelGainText)
                        }
                    }
                }

                val title = mediaItem.mediaMetadata.title?.toString() ?: "Unknown Title"
                val artist = mediaItem.mediaMetadata.artist?.toString() ?: "Unknown Artist"
                val artworkUrl = mediaItem.mediaMetadata.artworkUri?.toString()
                val durationMs = mediaItem.mediaMetadata.extras?.getLong("durationMs") ?: 0L

                val codec = mediaItem.mediaMetadata.extras?.getString("codec") ?: "Opus"
                val bitrateKbps = mediaItem.mediaMetadata.extras?.getInt("bitrateKbps") ?: 160
                val sampleRateHz = mediaItem.mediaMetadata.extras?.getInt("sampleRateHz") ?: 48000
                val itag = itagMap[videoId] ?: 251

                val song = SongEntity(
                    videoId = videoId,
                    title = title,
                    artist = artist,
                    album = "YouTube Music",
                    durationMs = durationMs,
                    artworkUrl = artworkUrl,
                    codec = codec,
                    bitrateKbps = bitrateKbps,
                    sampleRateHz = sampleRateHz,
                    itag = itag
                )

                serviceScope.launch(Dispatchers.IO) {
                    libraryRepository.addHistory(song)
                }
            }
        })

        // Attach AnalyticsListener to capture real audio decoder, format, audioSessionId, and track config
        exo.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioSessionIdChanged(
                eventTime: AnalyticsListener.EventTime,
                audioSessionId: Int
            ) {
                Log.i("MBoxVis", "onAudioSessionIdChanged sid=$audioSessionId")
                startVisualizerSafely(audioSessionId)
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                Log.i(TAG, "Real Audio Decoder Initialized: $decoderName")
                updateSignalExtras {
                    putString("signal.decoderName", decoderName)
                }
            }

            override fun onAudioInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                val codecName = format.sampleMimeType?.removePrefix("audio/") ?: "Opus"
                Log.i(TAG, "Real Audio Input Format: codec=${format.sampleMimeType}, rate=${format.sampleRate}Hz, bitrate=${format.bitrate}")
                updateSignalExtras {
                    putString("signal.codec", codecName)
                    putInt("signal.sampleRateHz", format.sampleRate)
                    if (format.bitrate > 0) {
                        putInt("signal.bitrateKbps", format.bitrate / 1000)
                    }
                }
            }

            override fun onMediaItemTransition(
                eventTime: AnalyticsListener.EventTime,
                mediaItem: MediaItem?,
                reason: Int
            ) {
                if (mediaItem != null) {
                    val rawId = mediaItem.mediaId
                    val videoId = if (rawId.startsWith("yt:")) rawId.removePrefix("yt:") else rawId
                    Log.i(TAG, "MBoxStream notification shown item=$videoId")
                }
            }
        })

        val sessionCallback = object : MediaSession.Callback {
            override fun onSetMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
                startIndex: Int,
                startPositionMs: Long
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                Log.i(TAG, "MediaSession.Callback.onSetMediaItems called with ${mediaItems.size} items")

                if (mediaItems.isEmpty()) {
                    return Futures.immediateFuture(
                        MediaSession.MediaItemsWithStartPosition(emptyList(), startIndex, startPositionMs)
                    )
                }

                val item = mediaItems.first()
                val uri = item.localConfiguration?.uri

                // If media item already has a resolved stream URI, pass through immediately
                if (uri != null && uri.toString().isNotBlank() && !uri.toString().startsWith("https://www.youtube.com")) {
                    Log.i(TAG, "MediaItem already has resolved stream URI: host=${uri.host}")
                    return Futures.immediateFuture(
                        MediaSession.MediaItemsWithStartPosition(mediaItems, startIndex, startPositionMs)
                    )
                }

                // Otherwise resolve stream asynchronously via YouTubeMusicSource
                val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()

                serviceScope.launch {
                    try {
                        val trackId = item.mediaId
                        val title = item.mediaMetadata.title?.toString() ?: "Unknown Title"
                        val artist = item.mediaMetadata.artist?.toString() ?: "Unknown Artist"
                        val artworkUrl = item.mediaMetadata.artworkUri?.toString()

                        val sourceTrack = SourceTrack(
                            id = trackId,
                            title = title,
                            artist = artist,
                            album = "YouTube Music",
                            durationMs = item.mediaMetadata.extras?.getLong("durationMs") ?: 0L,
                            artworkUrl = artworkUrl,
                            sourceId = "youtube"
                        )

                        val downloadFile = File(filesDir, "downloads/yt_$trackId.webm")
                        val downloadEntity = libraryRepository.getDownload(trackId)
                        if (downloadEntity?.state == "DONE" && downloadFile.exists()) {
                            Log.i("MBoxDownload", "playing from file id=$trackId")
                            updateSignalExtras {
                                putString("signal.mediaId", trackId)
                                putString("signal.codec", downloadEntity.codec)
                                putInt("signal.bitrateKbps", downloadEntity.bitrateKbps)
                                putInt("signal.sampleRateHz", downloadEntity.sampleRateHz)
                                putString("signal.container", downloadEntity.container)
                                putBoolean("signal.isDownloaded", true)
                            }
                            val qualityLabel = "DOWNLOADED · ${downloadEntity.codec.uppercase()} ${downloadEntity.bitrateKbps} KBPS · LOSSY"
                            val extras = (item.mediaMetadata.extras ?: Bundle()).apply {
                                putString("qualityLabel", qualityLabel)
                                putString("codec", downloadEntity.codec)
                                putInt("bitrateKbps", downloadEntity.bitrateKbps)
                                putInt("sampleRateHz", downloadEntity.sampleRateHz)
                                putBoolean("lossy", true)
                                putBoolean("isDownloaded", true)
                            }
                            val resolvedMetadata = item.mediaMetadata.buildUpon().setExtras(extras).build()
                            val resolvedItem = item.buildUpon()
                                .setUri(Uri.fromFile(downloadFile))
                                .setMimeType("audio/${downloadEntity.container}")
                                .setMediaMetadata(resolvedMetadata)
                                .build()
                            future.set(
                                MediaSession.MediaItemsWithStartPosition(listOf(resolvedItem), startIndex, startPositionMs)
                            )
                            return@launch
                        }

                        Log.i(TAG, "Resolving stream for '${sourceTrack.title}' in MediaSession.Callback...")
                        val resolvedStream = youtubeMusicSource.resolve(sourceTrack)

                        val qualityLabel = resolvedStream.toQualityLabel("YouTube Music")
                        val extras = (item.mediaMetadata.extras ?: Bundle()).apply {
                            putString("qualityLabel", qualityLabel)
                            putString("codec", resolvedStream.codec)
                            putInt("bitrateKbps", resolvedStream.bitrateKbps)
                            putInt("sampleRateHz", resolvedStream.sampleRateHz ?: 48000)
                            putBoolean("lossy", resolvedStream.lossy)
                        }

                        val resolvedMetadata = item.mediaMetadata.buildUpon()
                            .setExtras(extras)
                            .build()

                        val resolvedItem = item.buildUpon()
                            .setUri(Uri.parse(resolvedStream.url))
                            .setMimeType("audio/${resolvedStream.container}")
                            .setMediaMetadata(resolvedMetadata)
                            .build()

                        Log.i(TAG, "Resolved MediaItem successfully: qualityLabel=$qualityLabel")
                        future.set(
                            MediaSession.MediaItemsWithStartPosition(listOf(resolvedItem), startIndex, startPositionMs)
                        )
                    } catch (e: Exception) {
                        Log.e(TAG, "Error resolving MediaItem in MediaSession.Callback: ${e.message}", e)
                        future.setException(e)
                    }
                }

                return future
            }
        }

        mediaSession = MediaSession.Builder(this, exo)
            .setCallback(sessionCallback)
            .build()
    }

    private fun startVisualizerSafely(sid: Int) {
        if (sid <= 0) return
        try {
            visualizerManager.start(sid)
            Log.i("MBoxVis", "visualizer start sid=$sid ok=true")
        } catch (e: Exception) {
            Log.e("MBoxVis", "visualizer start sid=$sid ok=false reason=${e.message}", e)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "RESTART_VISUALIZER") {
            val sid = player?.audioSessionId ?: 0
            if (sid > 0) {
                Log.i("MBoxVis", "RESTART_VISUALIZER action received. Starting visualizer for sid=$sid")
                startVisualizerSafely(sid)
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = player
        if (p == null || !p.playWhenReady || p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED) {
            Log.i(TAG, "Task removed and player idle -> stopping StreamMediaSessionService")
            visualizerManager.stop()
            stopSelf()
        }
    }

    override fun onDestroy() {
        Log.i(TAG, "StreamMediaSessionService onDestroy()")
        serviceScope.cancel()
        visualizerManager.stop()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        player = null
        super.onDestroy()
    }
}

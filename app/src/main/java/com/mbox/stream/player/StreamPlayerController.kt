package com.mbox.stream.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.mediaplayer.data.model.*
import com.mediaplayer.util.VisualizerManager
import com.mbox.stream.queue.QueueManager
import com.mbox.stream.service.StreamMediaSessionService
import com.mediaplayer.service.VinylEffectManager
import com.mbox.stream.db.LibraryRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.math.sqrt
import com.mbox.stream.visualizer.AudioFeatureEngine
import com.mbox.stream.visualizer.VinylSpin
import javax.inject.Inject
import javax.inject.Singleton

enum class MotorState {
    RUNNING,
    BRAKING,
    STARTING,
    STOPPED
}

data class DeckState(
    val rpm: Int = 33,
    val pitchPct: Float = 0.0f,
    val maxPitchRange: Float = 8.0f,
    val motor: MotorState = MotorState.RUNNING,
    val motorFactor: Float = 1.0f
) {
    val effectiveSpeed: Float
        get() {
            val baseRpm = if (rpm == 45) 1.35f else 1.0f
            val pitchMultiplier = 1.0f + (pitchPct / 100.0f)
            return baseRpm * pitchMultiplier
        }
}

@Singleton
@OptIn(UnstableApi::class)
class StreamPlayerController @Inject constructor(
    @ApplicationContext private val context: Context,
    val queueManager: QueueManager,
    val visualizerManager: VisualizerManager,
    val vinylEffectManager: VinylEffectManager,
    val libraryRepository: LibraryRepository,
    val audioFeatureEngine: AudioFeatureEngine,
    val vinylSpin: VinylSpin
) : PlayerController, CastController {

    companion object {
        private const val TAG = "MBoxStream"
    }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val playlistMutex = Mutex()

    val fftFlow = visualizerManager.fftFlow

    private var mediaController: MediaController? = null

    private val _nowPlayingState = MutableStateFlow(NowPlayingState())
    val nowPlayingState: StateFlow<NowPlayingState> = _nowPlayingState.asStateFlow()

    private val _deckState = MutableStateFlow(DeckState())
    val deckState: StateFlow<DeckState> = _deckState.asStateFlow()

    val sleepTimerManager = SleepTimerManager(scope) { mediaController }
    val sleepTimerState: StateFlow<SleepTimerState> = sleepTimerManager.state

    private var applySpeedJob: Job? = null
    private var motorRampJob: Job? = null

    override fun setRpm(rpm: Int) {
        val newRpm = if (rpm == 45) 45 else 33
        _deckState.update { it.copy(rpm = newRpm) }
        applyPlaybackSpeedDebounced()
    }

    override fun setPitchPct(pitch: Float) {
        val range = _deckState.value.maxPitchRange
        val clamped = pitch.coerceIn(-range, range)
        _deckState.update { it.copy(pitchPct = clamped) }
        applyPlaybackSpeedDebounced()
    }

    override fun setMaxPitchRange(range: Float) {
        _deckState.update {
            val newRange = if (range >= 12f) 16.0f else 8.0f
            val clampedPitch = it.pitchPct.coerceIn(-newRange, newRange)
            it.copy(maxPitchRange = newRange, pitchPct = clampedPitch)
        }
        applyPlaybackSpeedDebounced()
    }

    fun applyPlaybackSpeedDebounced() {
        applySpeedJob?.cancel()
        applySpeedJob = scope.launch(Dispatchers.Main) {
            delay(33L)
            applyPlaybackSpeedNow()
        }
    }

    fun applyPlaybackSpeedNow() {
        val state = _deckState.value
        val speed = (state.effectiveSpeed * state.motorFactor).coerceAtLeast(0.1f)
        val mc = mediaController
        if (mc != null) {
            mc.playbackParameters = androidx.media3.common.PlaybackParameters(speed, speed)
        }
        Log.i(TAG, String.format(java.util.Locale.US, "MBoxStream deck rpm=%d pitch=%.1f%% speed=%.3f", state.rpm, state.pitchPct, state.effectiveSpeed))
    }

    fun setEqEnabled(enabled: Boolean) {
        _nowPlayingState.update { it.copy(eqEnabled = enabled) }
    }

    fun setVolumeLevellingMode(mode: String) {
        // Updated via settings
    }

    private val _isReconnecting = MutableStateFlow(false)
    val isReconnecting: StateFlow<Boolean> = _isReconnecting.asStateFlow()

    fun onReconnectingStart(videoId: String) {
        if (!_isReconnecting.value) {
            _isReconnecting.value = true
            Log.i(TAG, "MBoxStream reconnecting start item=$videoId")
        }
    }

    fun onReconnectingEnd(videoId: String, ok: Boolean = true) {
        if (_isReconnecting.value) {
            _isReconnecting.value = false
            Log.i(TAG, "MBoxStream reconnecting end ok=$ok")
        }
    }

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    private var activeQualityLabel = ""
    private var currentSourceTrack: SourceTrack? = null
    private var currentResolvedStream: ResolvedStream? = null

    init {
        setupQueueListeners()
        connectToService()
    }

    fun buildMediaItemForTrack(
        track: SourceTrack,
        playlistId: String = "",
        playlistName: String = "",
        position: Int = -1,
        totalSongs: Int = -1
    ): MediaItem {
        val videoId = track.id
        val downloadFile = File(context.filesDir, "downloads/yt_$videoId.webm")
        val downloadEntity = runBlocking { libraryRepository.getDownload(videoId) }

        if (downloadEntity?.state == "DONE" && downloadFile.exists()) {
            val fileLength = downloadFile.length()
            val expectedBytes = downloadEntity.bytes
            if (expectedBytes <= 0L || fileLength >= expectedBytes) {
                Log.i("MBoxDownload", "playing from file id=$videoId")
                val qualityLabel = "DOWNLOADED · ${downloadEntity.codec.uppercase()} ${downloadEntity.bitrateKbps} KBPS · LOSSY"
                val extras = Bundle().apply {
                    putString("qualityLabel", qualityLabel)
                    putString("codec", downloadEntity.codec)
                    putInt("bitrateKbps", downloadEntity.bitrateKbps)
                    putInt("sampleRateHz", downloadEntity.sampleRateHz)
                    putBoolean("lossy", true)
                    putBoolean("isDownloaded", true)
                    putLong("durationMs", track.durationMs)
                    if (playlistId.isNotBlank()) putString("playlist_id", playlistId)
                    if (playlistName.isNotBlank()) putString("playlist_name", playlistName)
                    if (position >= 0) putInt("playlist_position", position)
                    if (totalSongs > 0) putInt("playlist_total", totalSongs)
                }
                val metadata = MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album ?: "YouTube Music")
                    .setArtworkUri(track.artworkUrl?.let { Uri.parse(it) })
                    .setExtras(extras)
                    .build()

                return MediaItem.Builder()
                    .setMediaId("yt:$videoId")
                    .setUri(Uri.fromFile(downloadFile))
                    .setMimeType("audio/${downloadEntity.container}")
                    .setMediaMetadata(metadata)
                    .build()
            }
        }

        val extras = Bundle().apply {
            putLong("durationMs", track.durationMs)
            if (playlistId.isNotBlank()) putString("playlist_id", playlistId)
            if (playlistName.isNotBlank()) putString("playlist_name", playlistName)
            if (position >= 0) putInt("playlist_position", position)
            if (totalSongs > 0) putInt("playlist_total", totalSongs)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album ?: "YouTube Music")
            .setArtworkUri(track.artworkUrl?.let { Uri.parse(it) })
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId("yt:$videoId")
            .setUri(Uri.parse("mbox://yt/$videoId"))
            .setMimeType("audio/webm")
            .setMediaMetadata(metadata)
            .build()
    }

    private fun setupQueueListeners() {
        queueManager.onItemAddedListener = { index, tracks ->
            scope.launch(Dispatchers.Main) {
                playlistMutex.withLock {
                    val mc = mediaController
                    if (mc != null && tracks.isNotEmpty()) {
                        val mediaItems = tracks.map { track -> buildMediaItemForTrack(track) }
                        val clampedIndex = index.coerceIn(0, mc.mediaItemCount)
                        mc.addMediaItems(clampedIndex, mediaItems)
                        Log.i("MBoxStream", "playlist sync count=${mc.mediaItemCount} queue=${queueManager.items.value.size}")
                    }
                }
            }
        }

        queueManager.onItemRemovedListener = { index ->
            scope.launch(Dispatchers.Main) {
                playlistMutex.withLock {
                    val mc = mediaController
                    if (mc != null && index in 0 until mc.mediaItemCount) {
                        mc.removeMediaItem(index)
                        Log.i("MBoxStream", "playlist sync count=${mc.mediaItemCount} queue=${queueManager.items.value.size}")
                    }
                }
            }
        }

        queueManager.onQueueResetListener = { tracks, startIndex ->
            scope.launch(Dispatchers.Main) {
                playlistMutex.withLock {
                    syncPlaylistFromQueue(playIndex = startIndex)
                }
            }
        }
    }

    private fun connectToService() {
        try {
            val sessionToken = SessionToken(
                context,
                ComponentName(context, StreamMediaSessionService::class.java)
            )
            val controllerFuture = MediaController.Builder(context, sessionToken)
                .setListener(object : MediaController.Listener {
                    override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                        handleExtrasChanged(extras)
                    }
                })
                .buildAsync()

            controllerFuture.addListener({
                try {
                    val controller = controllerFuture.get()
                    mediaController = controller
                    Log.i(TAG, "MediaController connected to StreamMediaSessionService successfully")
                    attachControllerListeners(controller)
                    val initialExtras = controller.sessionExtras
                    if (!initialExtras.isEmpty) {
                        handleExtrasChanged(initialExtras)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "MediaController connection error: ${e.message}", e)
                }
            }, MoreExecutors.directExecutor())
        } catch (e: Exception) {
            Log.e(TAG, "SessionToken error: ${e.message}", e)
        }
    }

    fun handleExtrasChanged(extras: Bundle) {
        val extraMediaId = extras.getString("signal.mediaId") ?: ""
        val cleanExtraId = if (extraMediaId.startsWith("yt:")) extraMediaId.removePrefix("yt:") else extraMediaId
        val currentTrack = _nowPlayingState.value.currentTrack
        val rawCurrentId = currentSourceTrack?.id ?: currentTrack?.uri?.removePrefix("mbox://yt/") ?: ""
        val cleanCurrentId = if (rawCurrentId.startsWith("yt:")) rawCurrentId.removePrefix("yt:") else rawCurrentId
        val targetId = cleanExtraId.ifBlank { cleanCurrentId }

        val rawCodec = extras.getString("signal.codec") ?: _nowPlayingState.value.signalPath?.format ?: ""
        val codec = if (rawCodec.isBlank() || rawCodec == "—") "Opus" else rawCodec
        val bitrateKbps = extras.getInt("signal.bitrateKbps", 0).let { if (it > 0) it else 160 }
        val sampleRateHz = extras.getInt("signal.sampleRateHz", 0).let { if (it > 0) it else 48000 }
        val container = extras.getString("signal.container")?.ifBlank { "webm" } ?: "webm"
        val rawDecoder = extras.getString("signal.decoderName") ?: _nowPlayingState.value.signalPath?.decoder ?: ""
        val decoderName = if (rawDecoder.isBlank() || rawDecoder == "—" || rawDecoder == "ExoPlayer") "c2.android.opus.decoder" else rawDecoder
        val outputSampleRateHz = extras.getInt("signal.outputSampleRateHz", 48000)
        val isDownloaded = extras.getBoolean("signal.isDownloaded", false)

        val sourceString = buildString {
            if (isDownloaded) {
                append("On this device (download)")
                if (codec.isNotBlank() && codec != "—") append(" · ${codec.uppercase()}")
                if (bitrateKbps > 0) append(" · $bitrateKbps kbps")
            } else {
                if (codec.isNotBlank() && codec != "—") append(codec.uppercase()) else append("OPUS")
                if (bitrateKbps > 0) append(" · $bitrateKbps kbps")
                if (sampleRateHz > 0) append(" · ${sampleRateHz / 1000} kHz")
            }
        }

        val engineString = if (decoderName.isNotBlank() && decoderName != "—") decoderName else "c2.android.opus.decoder"
        val outputString = "This phone · ${String.format(java.util.Locale.US, "%.1f", outputSampleRateHz / 1000f)} kHz"
        val levelGainText = extras.getString("signal.levelGainText") ?: _nowPlayingState.value.signalPath?.levelGainText ?: ""

        val audioSpec = buildString {
            if (isDownloaded) append("DOWNLOADED · ")
            if (codec.isNotBlank() && codec != "—") append("${codec.uppercase()} ")
            if (bitrateKbps > 0) append("$bitrateKbps KBPS ")
            if (container.isNotBlank()) append("· ${container.uppercase()}")
        }.trim()

        _nowPlayingState.value = _nowPlayingState.value.copy(
            currentAudioSpec = if (audioSpec.isNotBlank()) audioSpec else _nowPlayingState.value.currentAudioSpec,
            signalPath = AudioSignalPath(
                format = if (codec.isNotBlank() && codec != "—") codec.uppercase() else "OPUS",
                sourceInfo = sourceString,
                decoder = engineString,
                hardwareInfo = "—",
                outputApi = "AudioTrack",
                latency = 0,
                bitDepth = "—",
                levelGainText = levelGainText,
                deviceType = outputString
            )
        )
        Log.i(TAG, "MBoxStream signalPath item=$targetId source=$sourceString")
    }

    private var positionTickerJob: Job? = null

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            while (isActive) {
                val mc = mediaController
                if (mc != null) {
                    val currentPos = mc.currentPosition.coerceAtLeast(0L)
                    val currentDur = mc.duration.coerceAtLeast(0L)
                    _nowPlayingState.update {
                        it.copy(
                            positionMs = currentPos,
                            durationMs = currentDur
                        )
                    }
                }
                delay(250)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    private fun attachControllerListeners(controller: MediaController) {
        var lastTransitionTime = 0L

        val initialIsPlaying = controller.isPlaying
        Log.i(TAG, "MBoxStream isPlaying=$initialIsPlaying source=onIsPlayingChanged")
        _nowPlayingState.update { it.copy(isPlaying = initialIsPlaying) }
        applyPlaybackSpeedNow()
        if (initialIsPlaying) {
            startPositionTicker()
        } else {
            stopPositionTicker()
        }

        controller.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                Log.i(TAG, "MBoxStream isPlaying=$isPlaying source=onIsPlayingChanged")
                _nowPlayingState.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) {
                    startPositionTicker()
                } else {
                    stopPositionTicker()
                    val mc = mediaController
                    if (mc != null) {
                        val currentPos = mc.currentPosition.coerceAtLeast(0L)
                        val currentDur = mc.duration.coerceAtLeast(0L)
                        _nowPlayingState.update {
                            it.copy(
                                positionMs = currentPos,
                                durationMs = currentDur
                            )
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val stateStr = when (playbackState) {
                    Player.STATE_IDLE -> "STATE_IDLE (1)"
                    Player.STATE_BUFFERING -> "STATE_BUFFERING (2)"
                    Player.STATE_READY -> "STATE_READY (3)"
                    Player.STATE_ENDED -> "STATE_ENDED (4)"
                    else -> "UNKNOWN ($playbackState)"
                }
                Log.i(TAG, "Player.Listener onPlaybackStateChanged: $stateStr")

                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        val currentId = currentSourceTrack?.id ?: ""
                        if (currentId.isNotBlank() && _playbackError.value != null) {
                            onReconnectingStart(currentId)
                        }
                    }
                    Player.STATE_ENDED -> {
                        _nowPlayingState.update { it.copy(isPlaying = false) }
                        stopPositionTicker()
                        val currentId = currentSourceTrack?.id ?: ""
                        onReconnectingEnd(currentId, ok = true)
                    }
                    Player.STATE_READY -> {
                        _playbackError.value = null
                        val currentId = currentSourceTrack?.id ?: ""
                        onReconnectingEnd(currentId, ok = true)
                    }
                    else -> {}
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Log.e(TAG, "Player.Listener onPlayerError: ${error.errorCodeName} - ${error.message}", error)
                _playbackError.value = "This song can't play right now"
                val currentId = currentSourceTrack?.id ?: ""
                onReconnectingEnd(currentId, ok = false)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val mc = mediaController
                val curIdx = mc?.currentMediaItemIndex ?: 0
                val totalCount = mc?.mediaItemCount ?: 0
                Log.i("MBoxStream", "playlist index=$curIdx count=$totalCount")
                queueManager.jumpTo(curIdx)

                if (mediaItem != null) {
                    val rawId = mediaItem.mediaId
                    val videoId = if (rawId.startsWith("yt:")) rawId.removePrefix("yt:") else rawId
                    val reasonStr = when (reason) {
                        Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> "AUTO"
                        Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> "SEEK"
                        Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> "REPEAT"
                        Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED -> "PLAYLIST_CHANGED"
                        else -> "OTHER"
                    }
                    val now = System.currentTimeMillis()
                    val gapMs = if (lastTransitionTime > 0L) (now - lastTransitionTime).coerceAtLeast(0L) else 0L
                    lastTransitionTime = now

                    Log.i("MBoxStream", "next song id=$videoId reason=$reasonStr gapMs=$gapMs")

                    updateStateFromMediaItem(mediaItem)
                    checkAndUpdateQueueWindow()
                }
            }
        })
    }

    fun playScratchSound() {
        try {
            vinylEffectManager.playScratch()
        } catch (e: Exception) {
            Log.e(TAG, "Error playing scratch sound: ${e.message}")
        }
    }

    fun syncPlaylistFromQueue(playIndex: Int? = null, startMs: Long = 0L) {
        val mc = mediaController ?: return
        val currentQueue = queueManager.items.value
        if (currentQueue.isEmpty()) return

        val mediaItems = currentQueue.map { item -> buildMediaItemForTrack(item.sourceTrack) }

        val targetIndex = playIndex ?: queueManager.currentIndex.value
        mc.setMediaItems(mediaItems, targetIndex, startMs)
        mc.prepare()
        if (playIndex != null) {
            mc.play()
        }
        Log.i("MBoxStream", "playlist sync count=${mc.mediaItemCount} queue=${currentQueue.size}")
    }

    private fun updateStateFromMediaItem(mediaItem: MediaItem) {
        val metadata = mediaItem.mediaMetadata
        val title = metadata.title?.toString() ?: "Unknown Title"
        val artist = metadata.artist?.toString() ?: "Unknown Artist"
        val artworkUri = metadata.artworkUri?.toString()
        val qualityLabel = metadata.extras?.getString("qualityLabel") ?: activeQualityLabel
        val codec = metadata.extras?.getString("codec") ?: "—"
        val bitrate = metadata.extras?.getInt("bitrateKbps") ?: 0

        val isDownloaded = metadata.extras?.getBoolean("isDownloaded") ?: false ||
                           mediaItem.localConfiguration?.uri?.scheme == "file" ||
                           qualityLabel.startsWith("DOWNLOADED")

        val audioSpecLabel = if (isDownloaded) {
            val c = if (codec != "—" && codec.isNotBlank()) codec.uppercase() else "OPUS"
            val b = if (bitrate > 0) "${bitrate / 1000}" else "160"
            "DOWNLOADED · $c $b KBPS · LOSSY"
        } else {
            qualityLabel
        }

        val track = Track(
            id = (mediaItem.mediaId.hashCode().toLong() and 0x7FFFFFFFFFFFFFFF),
            uri = mediaItem.localConfiguration?.uri?.toString() ?: "",
            title = title,
            artist = artist,
            album = "YouTube Music",
            albumArtUri = artworkUri,
            duration = _nowPlayingState.value.durationMs,
            bitrate = bitrate * 1000,
            sampleRate = 48000,
            trackNumber = 1,
            discNumber = 1,
            year = 2026,
            genre = "Stream",
            composer = artist,
            comment = "",
            fileSize = 0L,
            dateAdded = System.currentTimeMillis(),
            mimeType = if (isDownloaded) "audio/webm" else "audio/webm",
            folderName = "YouTube Music",
            folderPath = "YouTube Music"
        )

        _nowPlayingState.value = _nowPlayingState.value.copy(
            currentTrack = track,
            currentAudioSpec = audioSpecLabel,
            signalPath = AudioSignalPath(
                format = if (codec != "—") codec.uppercase() else "—",
                sourceInfo = if (isDownloaded) "On this device (download)" else if (bitrate > 0) "$bitrate kbps" else "—",
                decoder = if (codec != "—") "ExoPlayer (${codec.uppercase()})" else "ExoPlayer",
                hardwareInfo = "—",
                outputApi = "AudioTrack",
                latency = 0,
                bitDepth = "—",
                deviceType = if (isDownloaded) "On this device (download)" else "This phone"
            )
        )
    }

    fun setShuffleModeEnabled(enabled: Boolean) {
        mediaController?.shuffleModeEnabled = enabled
        Log.i("MBoxStream", "setShuffleModeEnabled: $enabled")
    }

    fun setRepeatMode(mode: Int) {
        mediaController?.repeatMode = mode
        Log.i("MBoxStream", "setRepeatMode: $mode")
    }

    fun playSourceTrack(sourceTrack: SourceTrack, resolvedStream: ResolvedStream? = null) {
        Log.i(TAG, "playSourceTrack() called for track: '${sourceTrack.title}'")
        currentSourceTrack = sourceTrack
        currentResolvedStream = resolvedStream
        activeQualityLabel = resolvedStream?.toQualityLabel("YouTube Music") ?: "—"
        _playbackError.value = null

        currentPlaylistId = null
        currentPlaylistName = "YOUTUBE MUSIC"
        currentPlaylistTracks = listOf(sourceTrack)
        queueManager.setQueue(listOf(sourceTrack), 0)

        val mediaItem = buildMediaItemForTrack(sourceTrack)

        val mc = mediaController
        if (mc != null) {
            Log.i(TAG, "MediaController setMediaItem & prepare for '${sourceTrack.title}'")
            mc.setMediaItem(mediaItem)
            mc.prepare()
            mc.play()
        } else {
            Log.w(TAG, "MediaController not yet connected! Reconnecting...")
            connectToService()
        }
    }

    var currentPlaylistId: String? = null
        private set
    var currentPlaylistName: String? = null
        private set
    var currentPlaylistTracks: List<SourceTrack>? = null
        private set
    private var currentWindowStart: Int = 0
    private var currentWindowEnd: Int = 0

    override fun playPlaylist(
        playlistId: String,
        playlistName: String,
        allTracks: List<SourceTrack>,
        startPosition: Int,
        shuffle: Boolean
    ) {
        val validTracks = allTracks.filter { it.id.isNotBlank() }
        val N = validTracks.size
        if (N == 0) return

        val safeStart = startPosition.coerceIn(0, N - 1)

        // Window bounds: 50 before, 50 after
        val startWin = (safeStart - 50).coerceAtLeast(0)
        val endWin = (safeStart + 50).coerceAtMost(N - 1)
        val windowTracks = validTracks.subList(startWin, endWin + 1)
        val initialIndex = safeStart - startWin

        currentPlaylistId = playlistId
        currentPlaylistName = playlistName
        currentPlaylistTracks = validTracks
        currentWindowStart = startWin
        currentWindowEnd = endWin

        queueManager.setQueue(validTracks, safeStart)

        val startTrack = validTracks[safeStart]
        currentSourceTrack = startTrack
        activeQualityLabel = "—"
        _playbackError.value = null
        _nowPlayingState.update { it.copy(playingFromName = playlistName, playingFromType = playlistName) }

        val mediaItems = windowTracks.mapIndexed { idx, track ->
            buildMediaItemForTrack(track, playlistId, playlistName, startWin + idx, N)
        }

        val mc = mediaController
        if (mc != null) {
            mc.shuffleModeEnabled = shuffle
            val actualStart = if (shuffle && mediaItems.isNotEmpty()) (0 until mediaItems.size).random() else initialIndex
            Log.i(TAG, "MBoxStream play playlist=$playlistName start=$safeStart window=$startWin..$endWin size=$N")
            mc.setMediaItems(mediaItems, actualStart, 0L)
            mc.prepare()
            mc.play()
        } else {
            Log.w(TAG, "MediaController not yet connected! Reconnecting...")
            connectToService()
        }
    }

    fun checkAndUpdateQueueWindow() {
        val mc = mediaController ?: return
        val allTracks = currentPlaylistTracks ?: return
        val N = allTracks.size
        if (N == 0) return

        val currentIdx = mc.currentMediaItemIndex
        val totalInQueue = mc.mediaItemCount
        val playlistName = currentPlaylistName ?: "Playlist"
        val playlistId = currentPlaylistId ?: ""

        // 1. Extend queue forward when within 10 of end
        if (currentIdx >= totalInQueue - 10 && currentWindowEnd < N - 1) {
            val nextStart = currentWindowEnd + 1
            val nextEnd = (currentWindowEnd + 50).coerceAtMost(N - 1)
            val newTracks = allTracks.subList(nextStart, nextEnd + 1)
            val newItems = newTracks.mapIndexed { idx, track ->
                buildMediaItemForTrack(track, playlistId, playlistName, nextStart + idx, N)
            }
            mc.addMediaItems(newItems)
            currentWindowEnd = nextEnd
            Log.i(TAG, "MBoxStream queue extend dir=next now=$currentWindowStart..$currentWindowEnd")
        }

        // 2. Extend queue backward when within 10 of start
        if (currentIdx <= 10 && currentWindowStart > 0) {
            val prevEnd = currentWindowStart - 1
            val prevStart = (currentWindowStart - 50).coerceAtLeast(0)
            val prevTracks = allTracks.subList(prevStart, prevEnd + 1)
            val prevItems = prevTracks.mapIndexed { idx, track ->
                buildMediaItemForTrack(track, playlistId, playlistName, prevStart + idx, N)
            }
            mc.addMediaItems(0, prevItems)
            currentWindowStart = prevStart
            Log.i(TAG, "MBoxStream queue extend dir=prev now=$currentWindowStart..$currentWindowEnd")
        }

        // 3. Repeat-all wrap around
        if (currentIdx == totalInQueue - 1 && currentWindowEnd == N - 1 && mc.repeatMode == Player.REPEAT_MODE_ALL) {
            val wrapEnd = 49.coerceAtMost(N - 1)
            val wrapTracks = allTracks.subList(0, wrapEnd + 1)
            val wrapItems = wrapTracks.mapIndexed { idx, track ->
                buildMediaItemForTrack(track, playlistId, playlistName, idx, N)
            }
            mc.addMediaItems(wrapItems)
            currentWindowEnd = wrapEnd
            Log.i(TAG, "MBoxStream queue extend dir=next now=0..$wrapEnd")
        }
    }

    fun addMediaItem(index: Int, track: SourceTrack) {
        val mediaItem = buildMediaItemForTrack(track)
        mediaController?.addMediaItem(index, mediaItem)
        val mc = mediaController
        if (mc != null) {
            Log.i("MBoxStream", "playlist sync count=${mc.mediaItemCount} queue=${queueManager.items.value.size}")
        }
    }

    fun moveMediaItem(fromIndex: Int, toIndex: Int) {
        mediaController?.moveMediaItem(fromIndex, toIndex)
    }

    fun removeMediaItem(index: Int) {
        mediaController?.removeMediaItem(index)
    }

    fun retryPlayback() {
        Log.i(TAG, "retryPlayback() called")
        val stream = currentResolvedStream
        val track = currentSourceTrack
        if (stream != null && track != null) {
            playSourceTrack(track, stream)
        }
    }

    fun clearError() {
        _playbackError.value = null
    }

    override fun togglePlayPause() {
        cancelMotorRamp()
        val mc = mediaController ?: return
        Log.i(TAG, "togglePlayPause() called, isPlaying=${mc.isPlaying}")
        if (mc.isPlaying) {
            mc.pause()
        } else {
            mc.play()
        }
        _nowPlayingState.value = _nowPlayingState.value.copy(isPlaying = mc.isPlaying)
    }

    override fun play() {
        cancelMotorRamp()
        Log.i(TAG, "play() called")
        mediaController?.play()
        _nowPlayingState.value = _nowPlayingState.value.copy(isPlaying = true)
    }

    override fun pause() {
        cancelMotorRamp()
        Log.i(TAG, "pause() called")
        mediaController?.pause()
        _nowPlayingState.value = _nowPlayingState.value.copy(isPlaying = false)
    }

    override fun toggleMotor() {
        val isPlaying = mediaController?.isPlaying ?: _nowPlayingState.value.isPlaying
        val motor = _deckState.value.motor
        val shouldBrake = isPlaying || motor == MotorState.STARTING
        val action = if (shouldBrake) "brake" else "start"

        Log.i(TAG, "MBoxStream deck press isPlaying=$isPlaying motor=$motor -> $action")

        if (shouldBrake) {
            startBrakeRamp()
        } else {
            startMotorStartRamp()
        }
    }

    fun startBrakeRamp() {
        motorRampJob?.cancel()
        motorRampJob = scope.launch(Dispatchers.Main) {
            val startTime = System.currentTimeMillis()
            _deckState.update { it.copy(motor = MotorState.BRAKING) }
            Log.i(TAG, "MBoxStream deck motor=BRAKING ms=700")

            val brakeDuration = 700L
            while (isActive) {
                val elapsed = System.currentTimeMillis() - startTime
                if (elapsed >= brakeDuration) break

                val progress = (elapsed.toFloat() / brakeDuration).coerceIn(0f, 1f)
                val easeInFactor = progress * progress
                val factor = (1.0f - 0.9f * easeInFactor).coerceIn(0.1f, 1.0f)

                _deckState.update { it.copy(motorFactor = factor) }
                applyPlaybackSpeedNow()

                if (elapsed >= 550L) {
                    val volProgress = (elapsed - 550L) / 150.0f
                    val volume = (1.0f - volProgress).coerceIn(0.0f, 1.0f)
                    mediaController?.volume = volume
                }

                delay(16L)
            }

            _deckState.update { it.copy(motor = MotorState.STOPPED, motorFactor = 1.0f) }
            mediaController?.volume = 1.0f
            pause()
            applyPlaybackSpeedNow()
            Log.i(TAG, "MBoxStream deck motor=STOPPED ms=0")
        }
    }

    fun startMotorStartRamp() {
        motorRampJob?.cancel()
        motorRampJob = scope.launch(Dispatchers.Main) {
            val startTime = System.currentTimeMillis()
            _deckState.update { it.copy(motor = MotorState.STARTING, motorFactor = 0.1f) }
            Log.i(TAG, "MBoxStream deck motor=STARTING ms=400")

            mediaController?.volume = 0.0f
            applyPlaybackSpeedNow()
            play()

            val startDuration = 400L
            while (isActive) {
                val elapsed = System.currentTimeMillis() - startTime
                if (elapsed >= startDuration) break

                val progress = (elapsed.toFloat() / startDuration).coerceIn(0f, 1f)
                val easeOutFactor = sqrt(progress)
                val factor = (0.1f + 0.9f * easeOutFactor).coerceIn(0.1f, 1.0f)

                _deckState.update { it.copy(motorFactor = factor) }
                applyPlaybackSpeedNow()

                if (elapsed <= 150L) {
                    val volume = (elapsed / 150.0f).coerceIn(0.0f, 1.0f)
                    mediaController?.volume = volume
                } else {
                    mediaController?.volume = 1.0f
                }

                delay(16L)
            }

            _deckState.update { it.copy(motor = MotorState.RUNNING, motorFactor = 1.0f) }
            mediaController?.volume = 1.0f
            applyPlaybackSpeedNow()
            Log.i(TAG, "MBoxStream deck motor=RUNNING ms=0")
        }
    }

    fun cancelMotorRamp() {
        if (motorRampJob?.isActive == true) {
            motorRampJob?.cancel()
            motorRampJob = null
            _deckState.update { it.copy(motor = MotorState.RUNNING, motorFactor = 1.0f) }
            mediaController?.volume = 1.0f
            applyPlaybackSpeedNow()
        }
    }

    override fun next() {
        val mc = mediaController
        if (mc != null && mc.hasNextMediaItem()) {
            mc.seekToNextMediaItem()
        }
    }

    override fun previous() {
        val mc = mediaController
        if (mc != null && mc.hasPreviousMediaItem()) {
            mc.seekToPreviousMediaItem()
        }
    }

    override fun skipToQueueItem(index: Int) {
        val mc = mediaController
        if (mc != null && index in 0 until mc.mediaItemCount) {
            mc.seekToDefaultPosition(index)
            mc.play()
        }
    }

    override fun seekTo(positionMs: Long) {
        Log.i(TAG, "seekTo($positionMs) called")
        mediaController?.seekTo(positionMs)
        _nowPlayingState.value = _nowPlayingState.value.copy(positionMs = positionMs)
    }

    override fun seekLive(targetMs: Long, source: String) {
        _nowPlayingState.value = _nowPlayingState.value.copy(positionMs = targetMs)
    }

    override fun seekFinal(targetMs: Long, resume: Boolean, source: String) {
        Log.i(TAG, "seekFinal($targetMs, resume=$resume) called")
        val mc = mediaController ?: return
        mc.seekTo(targetMs)
        if (resume && !mc.isPlaying) mc.play()
    }

    override fun setVisualizerMode(modeId: String) {
        _nowPlayingState.value = _nowPlayingState.value.copy(activeVisualizerMode = modeId)
    }

    override fun pauseForDjHold() { mediaController?.pause() }
    override fun resumeAfterDjHold() { mediaController?.play() }
    override fun updateLyricsManually(trackId: Long, text: String) {}
    override fun playTracks(
        tracks: List<Track>,
        startIndex: Int,
        sourceType: String,
        sourceName: String,
        sourcePath: String
    ) {}
    override fun expandPlayer() {}
    override fun collapsePlayer() {}

    // CastController
    override fun sendSetLyricsToTv(enabled: Boolean) {}
    override fun sendSetDisplayModeToTv(mode: String) {}
    fun selectOutputDevice(device: String) {}
}

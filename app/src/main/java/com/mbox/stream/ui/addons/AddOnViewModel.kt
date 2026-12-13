package com.mbox.stream.ui.addons

import android.content.Context
import android.os.StatFs
import android.util.Log
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.SimpleCache
import com.mbox.stream.data.StreamSettingsRepository
import com.mbox.stream.db.DownloadEntity
import com.mbox.stream.db.LibraryRepository
import com.mbox.stream.download.DownloadEngineManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
@OptIn(UnstableApi::class)
class AddOnViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val streamSettingsRepository: StreamSettingsRepository,
    private val libraryRepository: LibraryRepository,
    private val downloadEngineManager: DownloadEngineManager,
    val simpleCache: SimpleCache
) : ViewModel() {

    val isYouTubeEnabled: StateFlow<Boolean> = streamSettingsRepository.isYouTubeEnabled.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    val keepPlayingRadio: StateFlow<Boolean> = streamSettingsRepository.keepPlayingRadio.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = true
    )

    val maxCacheSizeMb: StateFlow<Long> = streamSettingsRepository.maxCacheSizeMb.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 512L
    )

    val downloadWifiOnly: StateFlow<Boolean> = streamSettingsRepository.downloadWifiOnly.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = true
    )

    val visualizerSensitivity: StateFlow<Float> = streamSettingsRepository.visualizerSensitivity.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 1.0f
    )

    val volumeLevellingMode: StateFlow<String> = streamSettingsRepository.volumeLevellingMode.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = "normal"
    )

    val loudnessCount: StateFlow<Int> = libraryRepository.loudnessDao().getCountFlow().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0
    )

    val spotifyClientId: StateFlow<String> = streamSettingsRepository.spotifyClientId.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ""
    )

    val downloads: StateFlow<List<DownloadEntity>> = libraryRepository.downloads.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun setYouTubeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            streamSettingsRepository.setYouTubeEnabled(enabled)
        }
    }

    fun setKeepPlayingRadio(enabled: Boolean) {
        viewModelScope.launch {
            streamSettingsRepository.setKeepPlayingRadio(enabled)
        }
    }

    fun setMaxCacheSizeMb(sizeMb: Long) {
        viewModelScope.launch {
            streamSettingsRepository.setMaxCacheSizeMb(sizeMb)
        }
    }

    fun setVisualizerSensitivity(sensitivity: Float) {
        viewModelScope.launch {
            streamSettingsRepository.setVisualizerSensitivity(sensitivity)
        }
    }

    fun setVolumeLevellingMode(mode: String) {
        viewModelScope.launch {
            streamSettingsRepository.setVolumeLevellingMode(mode)
        }
    }

    fun setDownloadWifiOnly(enabled: Boolean) {
        viewModelScope.launch {
            streamSettingsRepository.setDownloadWifiOnly(enabled)
        }
    }

    fun setSpotifyClientId(id: String) {
        viewModelScope.launch {
            streamSettingsRepository.setSpotifyClientId(id)
        }
    }

    fun removeAllDownloads() {
        viewModelScope.launch {
            libraryRepository.clearAllDownloads()
            val downloadDir = File(context.filesDir, "downloads")
            if (downloadDir.exists()) {
                downloadDir.listFiles()?.forEach { it.delete() }
            }
            val artDir = File(context.filesDir, "art")
            if (artDir.exists()) {
                artDir.listFiles()?.forEach { it.delete() }
            }
            Log.i("MBoxDownload", "All downloads removed from storage")
        }
    }

    private val _streamingCacheBytes = MutableStateFlow(0L)
    val streamingCacheBytes: StateFlow<Long> = _streamingCacheBytes.asStateFlow()

    private val _lyricsCount = MutableStateFlow(0)
    val lyricsCount: StateFlow<Int> = _lyricsCount.asStateFlow()

    private val _artworkCacheBytes = MutableStateFlow(0L)
    val artworkCacheBytes: StateFlow<Long> = _artworkCacheBytes.asStateFlow()

    init {
        refreshStorageStats()
    }

    fun refreshStorageStats() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val usedSpace = simpleCache.cacheSpace
                _streamingCacheBytes.value = usedSpace
                Log.i("MBoxStream", "MBoxStream storage cache=$usedSpace cleared=false")

                val lyricsFiles = context.cacheDir.listFiles()?.filter { it.name.startsWith("lyrics_") } ?: emptyList()
                _lyricsCount.value = lyricsFiles.size

                val glideCache = File(context.cacheDir, "image_manager_disk_cache")
                var artBytes = 0L
                if (glideCache.exists()) {
                    artBytes = glideCache.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                }
                _artworkCacheBytes.value = artBytes
            } catch (e: Exception) {
                Log.w("MBoxStream", "Failed to refresh storage stats: ${e.message}")
            }
        }
    }

    fun clearStreamingCache() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val keys = simpleCache.keys.toList()
                for (key in keys) {
                    simpleCache.removeResource(key)
                }
                val spaceAfter = simpleCache.cacheSpace
                _streamingCacheBytes.value = spaceAfter
                Log.i("MBoxStream", "MBoxStream storage cache=$spaceAfter cleared=true")
            } catch (e: Exception) {
                Log.e("MBoxStream", "Error clearing SimpleCache: ${e.message}", e)
            }
        }
    }

    fun clearLyricsCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val lyricsFiles = context.cacheDir.listFiles()?.filter { it.name.startsWith("lyrics_") } ?: emptyList()
            for (f in lyricsFiles) {
                f.delete()
            }
            _lyricsCount.value = 0
            Log.i("MBoxStream", "MBoxStream lyrics cache cleared")
        }
    }

    fun clearArtworkCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val glideCache = File(context.cacheDir, "image_manager_disk_cache")
            if (glideCache.exists()) {
                glideCache.deleteRecursively()
            }
            _artworkCacheBytes.value = 0L
            Log.i("MBoxStream", "MBoxStream artwork cache cleared")
        }
    }

    fun clearLoudnessData() {
        viewModelScope.launch(Dispatchers.IO) {
            libraryRepository.loudnessDao().deleteAll()
            Log.i("MBoxStream", "MBoxStream loudness data cleared")
        }
    }

    fun getFreeSpaceBytes(): Long {
        val stat = StatFs(context.filesDir.path)
        return stat.availableBytes
    }
}

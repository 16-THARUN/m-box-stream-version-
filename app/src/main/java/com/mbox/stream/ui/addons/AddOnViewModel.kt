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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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

    fun clearStreamingCache() {
        try {
            val keys = simpleCache.keys.toList()
            for (key in keys) {
                simpleCache.removeResource(key)
            }
            Log.i("MBoxStream", "SimpleCache cleared: removed ${keys.size} keys")
        } catch (e: Exception) {
            Log.e("MBoxStream", "Error clearing SimpleCache: ${e.message}", e)
        }
    }

    fun getFreeSpaceBytes(): Long {
        val stat = StatFs(context.filesDir.path)
        return stat.availableBytes
    }
}

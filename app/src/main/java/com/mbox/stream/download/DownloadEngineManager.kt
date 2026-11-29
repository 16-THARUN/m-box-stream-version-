package com.mbox.stream.download

import android.content.Context
import android.os.StatFs
import android.util.Log
import com.mediaplayer.data.model.SourceTrack
import com.mbox.source.youtube.YouTubeMusicSource
import com.mbox.source.youtube.videoIdFromUrl
import com.mbox.stream.data.StreamSettingsRepository
import com.mbox.stream.db.DownloadEntity
import com.mbox.stream.db.LibraryRepository
import com.mbox.stream.util.NetworkMonitor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadEngineManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val youtubeMusicSource: YouTubeMusicSource,
    private val streamSettingsRepository: StreamSettingsRepository,
    private val networkMonitor: NetworkMonitor
) {
    private val TAG = "MBoxDownload"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    val downloadDir = File(context.filesDir, "downloads").apply { parentFile?.mkdirs(); mkdirs() }
    val artDir = File(context.filesDir, "art").apply { parentFile?.mkdirs(); mkdirs() }

    fun checkFreeSpace(requiredBytes: Long): Boolean {
        val stat = StatFs(context.filesDir.path)
        val freeBytes = stat.availableBytes
        val remainingAfter = freeBytes - requiredBytes
        val minFreeSpace = 524_288_000L // 500 MB
        return remainingAfter >= minFreeSpace
    }

    fun startDownload(
        track: SourceTrack,
        onSpaceError: (String) -> Unit = {},
        onWifiError: (String) -> Unit = {},
        onFailure: (String) -> Unit = {}
    ) {
        val cleanId = videoIdFromUrl(track.id) ?: track.id
        if (!cleanId.matches(Regex("^[A-Za-z0-9_-]{11}$"))) {
            Log.e(TAG, "failed (reason: Invalid videoId '$cleanId') for '${track.title}'")
            onFailure("Invalid video ID: $cleanId")
            return
        }

        val estimatedBytes = (track.durationMs / 1000L).coerceAtLeast(180L) * (160 * 1000L / 8L)
        if (!checkFreeSpace(estimatedBytes)) {
            Log.w(TAG, "Not enough space for ${track.title}")
            onSpaceError("Not enough space for ${track.title}")
            return
        }

        val wifiOnly = runBlocking { streamSettingsRepository.downloadWifiOnly.first() }
        val isWifi = networkMonitor.isWifi.value
        if (wifiOnly && !isWifi) {
            Log.w(TAG, "Wi-Fi required for download: ${track.title}")
            onWifiError("Wi-Fi required to download")
            return
        }

        scope.launch {
            Log.i(TAG, "queued: ${track.title} ($cleanId)")
            val audioFile = File(downloadDir, "yt_$cleanId.webm").apply { parentFile?.mkdirs() }
            val entity = DownloadEntity(
                videoId = cleanId,
                itag = 251,
                codec = "Opus",
                bitrateKbps = 160,
                sampleRateHz = 48000,
                container = "webm",
                filePath = audioFile.absolutePath,
                bytes = estimatedBytes,
                state = "QUEUED",
                progress = 0f,
                requestedAt = System.currentTimeMillis()
            )
            libraryRepository.insertDownload(entity)

            downloadTrackInternal(track.copy(id = cleanId), entity, onFailure)
        }
    }

    private suspend fun downloadTrackInternal(
        track: SourceTrack,
        initialEntity: DownloadEntity,
        onFailure: (String) -> Unit = {}
    ) {
        val startTime = System.currentTimeMillis()
        val cleanId = initialEntity.videoId
        val audioFile = File(downloadDir, "yt_$cleanId.webm").apply { parentFile?.mkdirs() }

        try {
            Log.i(TAG, "start (itag=251, codec=Opus) for '${track.title}'")
            libraryRepository.insertDownload(initialEntity.copy(state = "DOWNLOADING", progress = 0.05f))

            val stream = youtubeMusicSource.resolve(track)

            val url = URL(stream.url)
            val connection = url.openConnection()
            connection.connectTimeout = 15000
            connection.readTimeout = 15000
            val totalSize = connection.contentLengthLong.coerceAtLeast(1L)

            connection.getInputStream().use { input ->
                audioFile.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var read: Int
                    var downloaded = 0L
                    var lastLoggedProgress = 0

                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloaded += read
                        val prog = (downloaded.toFloat() / totalSize.toFloat()).coerceIn(0f, 1f)
                        val prog25 = (prog * 100).toInt() / 25 * 25
                        if (prog25 > lastLoggedProgress) {
                            lastLoggedProgress = prog25
                            Log.i(TAG, "progress for '${track.title}': $prog25%")
                            libraryRepository.insertDownload(
                                initialEntity.copy(
                                    state = "DOWNLOADING",
                                    progress = prog,
                                    bytes = downloaded,
                                    filePath = audioFile.absolutePath
                                )
                            )
                        }
                    }
                }
            }

            val localArt = File(artDir, "$cleanId.jpg").apply { parentFile?.mkdirs() }
            if (!track.artworkUrl.isNullOrBlank()) {
                try {
                    URL(track.artworkUrl).openStream().use { input ->
                        localArt.outputStream().use { output -> input.copyTo(output) }
                    }
                } catch (_: Exception) {}
            }

            val elapsed = System.currentTimeMillis() - startTime
            Log.i(TAG, "done (${audioFile.length()} bytes, ${elapsed} ms) for '${track.title}'")

            libraryRepository.saveSong(
                track.copy(id = cleanId, artworkUrl = if (localArt.exists()) localArt.absolutePath else track.artworkUrl)
            )

            libraryRepository.insertDownload(
                initialEntity.copy(
                    state = "DONE",
                    progress = 1.0f,
                    filePath = audioFile.absolutePath,
                    bytes = audioFile.length(),
                    completedAt = System.currentTimeMillis()
                )
            )

        } catch (e: Exception) {
            val reason = e.message ?: "Unknown download error"
            Log.e(TAG, "failed (reason: $reason) for '${track.title}'", e)
            libraryRepository.insertDownload(initialEntity.copy(state = "FAILED", error = reason))
            withContext(Dispatchers.Main) {
                onFailure("Couldn't download ${track.title}")
            }
        }
    }

    fun cancelDownload(videoId: String) {
        removeDownload(videoId)
    }

    fun removeDownload(videoId: String) {
        val cleanId = videoIdFromUrl(videoId) ?: videoId
        scope.launch {
            val audioFile = File(downloadDir, "yt_$cleanId.webm")
            if (audioFile.exists()) audioFile.delete()
            val artFile = File(artDir, "$cleanId.jpg")
            if (artFile.exists()) artFile.delete()

            libraryRepository.removeDownload(cleanId)
            Log.i(TAG, "removed download for videoId=$cleanId")
        }
    }
}

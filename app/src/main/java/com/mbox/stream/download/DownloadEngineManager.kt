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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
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

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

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
        onFailure: (String) -> Unit = {},
        onSuccess: (String) -> Unit = {}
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
            val partFile = File(downloadDir, "yt_$cleanId.webm.part").apply { parentFile?.mkdirs() }
            val entity = DownloadEntity(
                videoId = cleanId,
                itag = 251,
                codec = "Opus",
                bitrateKbps = 160,
                sampleRateHz = 48000,
                container = "webm",
                filePath = partFile.absolutePath,
                bytes = estimatedBytes,
                state = "QUEUED",
                progress = 0f,
                requestedAt = System.currentTimeMillis()
            )
            libraryRepository.insertDownload(entity)

            downloadTrackInternal(track.copy(id = cleanId), entity, onFailure, onSuccess)
        }
    }

    private suspend fun downloadTrackInternal(
        track: SourceTrack,
        initialEntity: DownloadEntity,
        onFailure: (String) -> Unit = {},
        onSuccess: (String) -> Unit = {}
    ) {
        val cleanId = initialEntity.videoId
        val partFile = File(downloadDir, "yt_$cleanId.webm.part").apply { parentFile?.mkdirs() }
        val finalFile = File(downloadDir, "yt_$cleanId.webm").apply { parentFile?.mkdirs() }

        try {
            Log.i(TAG, "start (itag=251, codec=Opus) for '${track.title}'")
            libraryRepository.insertDownload(initialEntity.copy(state = "DOWNLOADING", progress = 0.05f))

            val cachedStream = youtubeMusicSource.getCachedStream(cleanId)
            val stream = if (cachedStream != null) {
                Log.i(TAG, "link reused id=$cleanId")
                cachedStream
            } else {
                youtubeMusicSource.resolve(track)
            }

            downloadAudioInChunks(
                track = track,
                initialStreamUrl = stream.url,
                initialEntity = initialEntity,
                partFile = partFile,
                finalFile = finalFile,
                onSuccess = { length ->
                    val localArt = File(artDir, "$cleanId.jpg").apply { parentFile?.mkdirs() }
                    if (!track.artworkUrl.isNullOrBlank()) {
                        try {
                            java.net.URL(track.artworkUrl).openStream().use { input ->
                                localArt.outputStream().use { output -> input.copyTo(output) }
                            }
                        } catch (_: Exception) {}
                    }

                    libraryRepository.saveSong(
                        track.copy(id = cleanId, artworkUrl = if (localArt.exists()) localArt.absolutePath else track.artworkUrl)
                    )

                    libraryRepository.insertDownload(
                        initialEntity.copy(
                            state = "DONE",
                            progress = 1.0f,
                            filePath = finalFile.absolutePath,
                            bytes = length,
                            completedAt = System.currentTimeMillis()
                        )
                    )
                    withContext(Dispatchers.Main) {
                        onSuccess("${track.title} downloaded")
                    }
                },
                onFailure = { reason ->
                    libraryRepository.insertDownload(initialEntity.copy(state = "FAILED", error = reason))
                    withContext(Dispatchers.Main) {
                        onFailure(reason)
                    }
                }
            )

        } catch (e: Exception) {
            val reason = e.message ?: "Unknown download error"
            Log.e(TAG, "failed (reason: $reason) for '${track.title}'", e)
            if (partFile.exists()) partFile.delete()
            libraryRepository.insertDownload(initialEntity.copy(state = "FAILED", error = reason))
            withContext(Dispatchers.Main) {
                onFailure("Couldn't download ${track.title}")
            }
        }
    }

    suspend fun downloadAudioInChunks(
        track: SourceTrack,
        initialStreamUrl: String,
        initialEntity: DownloadEntity,
        partFile: File,
        finalFile: File,
        onSuccess: suspend (Long) -> Unit,
        onFailure: suspend (String) -> Unit
    ) {
        val cleanId = initialEntity.videoId
        var currentStreamUrl = initialStreamUrl
        var downloadedBytes = if (partFile.exists()) partFile.length() else 0L

        partFile.parentFile?.mkdirs()

        var totalContentLength = getContentLength(currentStreamUrl)
        if (totalContentLength <= 0L) {
            totalContentLength = getContentLengthFromRange(currentStreamUrl)
        }

        if (totalContentLength <= 0L) {
            val err = "Could not determine content length for ${track.title}"
            Log.e(TAG, "failed (reason: $err) for '${track.title}'")
            if (partFile.exists()) partFile.delete()
            onFailure("Couldn't download ${track.title}")
            return
        }

        Log.i(TAG, "start chunked download (totalBytes=$totalContentLength, startingFrom=$downloadedBytes) for '${track.title}'")

        val chunkSize = 1_048_576L // 1 MiB
        var hasReResolved = false

        while (downloadedBytes < totalContentLength) {
            val startByte = downloadedBytes
            val endByte = (startByte + chunkSize - 1).coerceAtMost(totalContentLength - 1)
            var chunkSuccess = false
            var retryCount = 0

            while (!chunkSuccess && retryCount < 3) {
                val request = Request.Builder()
                    .url(currentStreamUrl)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
                    .header("Range", "bytes=$startByte-$endByte")
                    .build()

                try {
                    okHttpClient.newCall(request).execute().use { response ->
                        if (response.code == 403 && !hasReResolved) {
                            Log.w(TAG, "HTTP 403 on chunk $startByte-$endByte, re-resolving link for id=$cleanId")
                            hasReResolved = true
                            val newStream = youtubeMusicSource.resolve(track)
                            currentStreamUrl = newStream.url
                            throw IOException("HTTP 403 - Link re-resolved")
                        }

                        if (!response.isSuccessful && response.code != 206) {
                            throw IOException("HTTP error ${response.code}: ${response.message}")
                        }

                        val body = response.body ?: throw IOException("Empty response body")
                        body.byteStream().use { input ->
                            FileOutputStream(partFile, true).use { output ->
                                val buffer = ByteArray(8192)
                                var read: Int
                                while (input.read(buffer).also { read = it } != -1) {
                                    output.write(buffer, 0, read)
                                    downloadedBytes += read
                                }
                            }
                        }
                        chunkSuccess = true
                    }
                } catch (e: Exception) {
                    retryCount++
                    if (retryCount >= 3) {
                        Log.e(TAG, "failed chunk $startByte-$endByte after $retryCount retries: ${e.message}")
                        if (partFile.exists()) partFile.delete()
                        onFailure("Couldn't download ${track.title}")
                        return
                    } else {
                        val backoffMs = when (retryCount) {
                            1 -> 1000L
                            2 -> 2000L
                            else -> 4000L
                        }
                        Log.w(TAG, "retry chunk $startByte-$endByte (attempt $retryCount) in ${backoffMs}ms: ${e.message}")
                        delay(backoffMs)
                    }
                }
            }

            val progress = (downloadedBytes.toFloat() / totalContentLength.toFloat()).coerceIn(0f, 1f)
            Log.i(TAG, "progress for '${track.title}': ${(progress * 100).toInt()}%")

            libraryRepository.insertDownload(
                initialEntity.copy(
                    state = "DOWNLOADING",
                    progress = progress,
                    bytes = downloadedBytes,
                    filePath = partFile.absolutePath
                )
            )
        }

        if (partFile.length() == totalContentLength) {
            if (finalFile.exists()) finalFile.delete()
            if (partFile.renameTo(finalFile)) {
                onSuccess(finalFile.length())
            } else {
                Log.e(TAG, "failed to rename part file to ${finalFile.name}")
                if (partFile.exists()) partFile.delete()
                onFailure("Couldn't download ${track.title}")
            }
        } else {
            Log.e(TAG, "Size mismatch: expected $totalContentLength, got ${partFile.length()}")
            if (partFile.exists()) partFile.delete()
            onFailure("Couldn't download ${track.title}")
        }
    }

    private fun getContentLength(url: String): Long {
        return try {
            val request = Request.Builder().url(url).head().build()
            okHttpClient.newCall(request).execute().use { response ->
                response.header("Content-Length")?.toLongOrNull() ?: -1L
            }
        } catch (_: Exception) {
            -1L
        }
    }

    private fun getContentLengthFromRange(url: String): Long {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-0")
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                val rangeHeader = response.header("Content-Range") ?: ""
                val totalStr = rangeHeader.substringAfter("/", "")
                totalStr.toLongOrNull() ?: -1L
            }
        } catch (_: Exception) {
            -1L
        }
    }

    fun cancelDownload(videoId: String) {
        removeDownload(videoId)
    }

    fun removeDownload(videoId: String) {
        val cleanId = videoIdFromUrl(videoId) ?: videoId
        scope.launch {
            val partFile = File(downloadDir, "yt_$cleanId.webm.part")
            if (partFile.exists()) partFile.delete()
            val audioFile = File(downloadDir, "yt_$cleanId.webm")
            if (audioFile.exists()) audioFile.delete()
            val artFile = File(artDir, "$cleanId.jpg")
            if (artFile.exists()) artFile.delete()

            libraryRepository.removeDownload(cleanId)
            Log.i(TAG, "removed download for videoId=$cleanId")
        }
    }
}

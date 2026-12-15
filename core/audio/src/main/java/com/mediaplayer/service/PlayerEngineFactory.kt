package com.mediaplayer.service

import android.content.Context
import android.os.Handler
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.mediaplayer.util.DolbyCapabilityDetector
import com.mediaplayer.util.VisualizerManager

data class PlayerEngineResult(
    val player: ExoPlayer,
    val biquadEqProcessor: BiquadEqAudioProcessor,
    val stableAudioSessionId: Int
)

@OptIn(UnstableApi::class)
object PlayerEngineFactory {

    fun createExoPlayer(
        context: Context,
        eqManager: EqualizerManager,
        visualizerManager: VisualizerManager,
        extraAudioProcessors: Array<AudioProcessor> = emptyArray(),
        onDecoderInitialized: (String) -> Unit = {},
        onAudioError: (String) -> Unit = {},
        mediaSourceFactory: MediaSource.Factory? = null
    ): PlayerEngineResult {
        // Step 0: Query and Log Dolby Capabilities
        DolbyCapabilityDetector.queryCapabilities(context)

        val biquadEqProcessor = BiquadEqAudioProcessor()

        val allProcessors = mutableListOf<AudioProcessor>()
        allProcessors.add(biquadEqProcessor)
        allProcessors.addAll(extraAudioProcessors)
        allProcessors.add(visualizerManager.pcmAnalysisProcessor)

        // 1. Setup the Hardware-Aware AudioSink

        val customSink = DefaultAudioSink.Builder(context)
            .setAudioProcessors(allProcessors.toTypedArray())
            .build()

        // 2. Force MediaCodec over FFmpeg for Bitstream Passthrough & Provide Custom AudioSink
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink = customSink

            override fun buildAudioRenderers(
                ctx: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>
            ) {
                // Single hardware-accelerated MediaCodec audio renderer using our custom sink
                out.add(
                    MediaCodecAudioRenderer(
                        ctx,
                        mediaCodecSelector,
                        enableDecoderFallback,
                        eventHandler,
                        eventListener,
                        audioSink
                    )
                )
            }
        }

        // 3. Audio Offload: Disable offload when extra processors (Loudness/Levelling) are used
        val offloadMode = if (extraAudioProcessors.isNotEmpty()) {
            AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
        } else {
            AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        }

        val audioOffloadPreferences = AudioOffloadPreferences.Builder()
            .setAudioOffloadMode(offloadMode)
            .setIsGaplessSupportRequired(false) // GAPLESS usually breaks Atmos bitstream
            .build()

        val trackSelector = DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setMaxAudioChannelCount(Int.MAX_VALUE)
                    .setAudioOffloadPreferences(audioOffloadPreferences)
                    .build()
            )
        }

        val stableAudioSessionId = Util.generateAudioSessionIdV21(context)

        // 4. Build the Player
        val playerBuilder = ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)

        if (mediaSourceFactory != null) {
            playerBuilder.setMediaSourceFactory(mediaSourceFactory)
        }

        val player = playerBuilder.build()

        player.audioSessionId = stableAudioSessionId
        player.setSeekParameters(SeekParameters.CLOSEST_SYNC)

        // Attach Equalizer once for stable service lifetime audio session
        eqManager.attach(stableAudioSessionId)

        player.addAnalyticsListener(EventLogger())

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                Log.i("AudioPipeline", "Live Audio Decoder Initialized: $decoderName")
                onDecoderInitialized(decoderName)
            }

            override fun onAudioSinkError(
                eventTime: AnalyticsListener.EventTime,
                audioSinkError: Exception
            ) {
                Log.e("AudioPipeline", "AudioSink Error: ${audioSinkError.message}", audioSinkError)
                onAudioError("AudioSink Error: ${audioSinkError.message}")
            }

            override fun onPlayerError(
                eventTime: AnalyticsListener.EventTime,
                error: PlaybackException
            ) {
                Log.e("AudioPipeline", "Player Error: ${error.errorCodeName} - ${error.message}", error)
                onAudioError("Player Error: ${error.message}")
            }
        })

        return PlayerEngineResult(player, biquadEqProcessor, stableAudioSessionId)
    }
}

package com.mbox.stream.visualizer.lab

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.Log
import android.view.Choreographer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.mediaplayer.ui.components.VinylStage
import com.mediaplayer.util.DeviceState
import com.mbox.stream.player.StreamPlayerController
import com.mbox.stream.visualizer.AudioFeatures
import kotlinx.coroutines.isActive

val glStyleIds = setOf(
    "hexagonal_grid",
    "analog_glitch",
    "anamorphic_flare",
    "aurora_borealis",
    "groovebleed"
)

val coreRingStyleIds = setOf(
    "circular_rings",
    "orbiting_stardust",
    "acoustic_ripples",
    "symmetrical_waves"
)

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun LabVisualizerStage(
    selectedStyleId: String,
    playerController: StreamPlayerController,
    accentColor: Color,
    imageUri: String?,
    stageDim: Dp,
    modifier: Modifier = Modifier
) {
    val features by playerController.audioFeatureEngine.featuresFlow.collectAsState()
    val nowPlayingState by playerController.nowPlayingState.collectAsState()

    var renderTimeNanos by remember { mutableLongStateOf(0L) }

    // Frame clock ticker for 60 fps Canvas rendering
    LaunchedEffect(selectedStyleId) {
        while (isActive) {
            withFrameNanos { frameTimeNanos ->
                renderTimeNanos = frameTimeNanos
            }
        }
    }

    // Choreographer frame timing metrics (5-second logging)
    DisposableEffect(selectedStyleId) {
        var frameCount = 0
        var totalFrameTimeNanos = 0L
        var worstFrameTimeNanos = 0L
        var lastFrameNanos = 0L
        var lastLogNanos = System.nanoTime()

        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (lastFrameNanos > 0L) {
                    val frameDuration = frameTimeNanos - lastFrameNanos
                    frameCount++
                    totalFrameTimeNanos += frameDuration
                    if (frameDuration > worstFrameTimeNanos) {
                        worstFrameTimeNanos = frameDuration
                    }
                }
                lastFrameNanos = frameTimeNanos

                if (frameTimeNanos - lastLogNanos >= 5_000_000_000L) {
                    if (frameCount > 0) {
                        val avgMs = (totalFrameTimeNanos / frameCount.toDouble()) / 1_000_000.0
                        val worstMs = worstFrameTimeNanos / 1_000_000.0
                        val fps = (frameCount / 5.0).toInt()
                        Log.i(
                            "MBoxVis",
                            "frame avg=${String.format(java.util.Locale.US, "%.2f", avgMs)} worst=${String.format(java.util.Locale.US, "%.2f", worstMs)} fps=$fps style=$selectedStyleId"
                        )
                    }
                    frameCount = 0
                    totalFrameTimeNanos = 0L
                    worstFrameTimeNanos = 0L
                    lastLogNanos = frameTimeNanos
                }

                Choreographer.getInstance().postFrameCallback(this)
            }
        }

        Choreographer.getInstance().postFrameCallback(callback)

        onDispose {
            Choreographer.getInstance().removeFrameCallback(callback)
        }
    }

    Box(
        modifier = modifier
            .size(stageDim)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF17191B))
            .clipToBounds(),
        contentAlignment = Alignment.Center
    ) {
        if (selectedStyleId in coreRingStyleIds) {
            val stageDimPx = with(androidx.compose.ui.platform.LocalDensity.current) { stageDim.toPx() }
            VinylStage(
                activeVisualizerMode = selectedStyleId,
                fftFlow = playerController.visualizerManager.fftFlow,
                accentColor = accentColor,
                deviceState = DeviceState.OPTIMAL,
                isPlaying = nowPlayingState.isPlaying,
                imageUri = imageUri,
                playerState = nowPlayingState,
                onSeekTo = { playerController.seekTo(it) },
                playerVm = playerController,
                showLyrics = false,
                vinylDiameterPx = stageDimPx * 0.70f,
                stageSizePx = stageDimPx,
                onStagePositioned = { _, _ -> },
                modifier = Modifier.fillMaxSize()
            )
        } else if (selectedStyleId in glStyleIds) {
            AndroidView(
                factory = { ctx ->
                    GLTextureOrSurfaceView(ctx, selectedStyleId, accentColor, features)
                },
                update = { view ->
                    view.updateFeatures(selectedStyleId, accentColor, features)
                },
                modifier = Modifier.fillMaxSize()
            )
        } else if (selectedStyleId != "off") {
            LabCanvasStyleRenderer(
                styleId = selectedStyleId,
                renderTimeNanos = renderTimeNanos,
                features = features,
                primaryColor = accentColor,
                secondaryColor = Color(0xFF7FD3A8),
                albumArtUri = imageUri,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Center Album Art Disc (30% of stage size) for all styles EXCEPT Ambient Cover, Analog Glitch, and Aurora Borealis
        val showCenterDisc = selectedStyleId !in setOf("ambient_cover", "analog_glitch", "aurora_borealis", "off") && selectedStyleId !in coreRingStyleIds
        if (showCenterDisc) {
            val discScale = 1.0f + 0.03f * features.pulse
            Surface(
                shape = CircleShape,
                color = Color.Black,
                modifier = Modifier
                    .size(stageDim * 0.30f)
                    .graphicsLayer {
                        rotationZ = nowPlayingState.vinylRotation
                        scaleX = discScale
                        scaleY = discScale
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (!imageUri.isNullOrBlank()) {
                        GlideImage(
                            model = imageUri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(CircleShape)
                        )
                    } else {
                        Surface(shape = CircleShape, color = accentColor, modifier = Modifier.size(stageDim * 0.10f)) {}
                    }
                }
            }
        }
    }
}

class GLTextureOrSurfaceView(
    context: Context,
    initialStyle: String,
    accentColor: Color,
    initialFeatures: AudioFeatures
) : GLSurfaceView(context) {

    private val renderer = LabGlRenderer()

    init {
        setEGLContextClientVersion(3)
        renderer.activeStyle = initialStyle
        renderer.primaryColor = floatArrayOf(accentColor.red, accentColor.green, accentColor.blue)
        renderer.features = initialFeatures
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun updateFeatures(styleId: String, accentColor: Color, feat: AudioFeatures) {
        renderer.activeStyle = styleId
        renderer.primaryColor = floatArrayOf(accentColor.red, accentColor.green, accentColor.blue)
        renderer.features = feat
    }
}

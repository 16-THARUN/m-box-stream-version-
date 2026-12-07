package com.mbox.stream.visualizer.lab

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mediaplayer.util.DeviceState
import com.mbox.stream.player.StreamPlayerController
import com.mbox.stream.ui.faceplate.components.VinylRecord
import com.mbox.stream.visualizer.AudioFeatures
import com.mbox.stream.visualizer.VinylSpin
import kotlinx.coroutines.isActive

val glStyleIds = setOf(
    "hexagonal_grid",
    "analog_glitch",
    "anamorphic_flare",
    "aurora_borealis",
    "groovebleed"
)

val ringStyleIds = setOf(
    "circular_rings",
    "orbiting_stardust",
    "acoustic_ripples",
    "symmetrical_waves",
    "particle_swarms",
    "volumetric_particles"
)

val backgroundStyleIds = setOf(
    "plain_bars",
    "digital_bars",
    "glass_bars",
    "bottom_glass_bars",
    "liquid_spline",
    "oscilloscope",
    "hexagonal_grid",
    "analog_glitch",
    "anamorphic_flare",
    "aurora_borealis",
    "groovebleed",
    "ambient_cover"
)

@Composable
fun LabVisualizerStage(
    selectedStyleId: String,
    playerController: StreamPlayerController,
    accentColor: Color,
    imageUri: String?,
    stageDim: Dp,
    vinylSpin: VinylSpin,
    modifier: Modifier = Modifier
) {
    val features by playerController.audioFeatureEngine.featuresFlow.collectAsState()
    val nowPlayingState by playerController.nowPlayingState.collectAsState()

    var renderTimeNanos by remember { mutableLongStateOf(0L) }
    var stageCenter by remember { mutableStateOf(Offset.Zero) }
    var stageRadius by remember { mutableFloatStateOf(0f) }

    val density = LocalDensity.current

    // Single Frame Clock & Metric Logger for current style
    LaunchedEffect(selectedStyleId) {
        if (selectedStyleId == "off") {
            Log.i("MBoxVis", "loop stop style=$selectedStyleId")
            return@LaunchedEffect
        }

        Log.i("MBoxVis", "loop start style=$selectedStyleId")

        var frameCount = 0
        var totalFrameTimeNanos = 0L
        var worstFrameTimeNanos = 0L
        var lastFrameNanos = 0L
        var lastLogNanos = System.nanoTime()

        try {
            while (isActive) {
                withFrameNanos { frameTimeNanos ->
                    if (lastFrameNanos > 0L) {
                        val frameDuration = frameTimeNanos - lastFrameNanos
                        frameCount++
                        totalFrameTimeNanos += frameDuration
                        if (frameDuration > worstFrameTimeNanos) {
                            worstFrameTimeNanos = frameDuration
                        }
                    }
                    lastFrameNanos = frameTimeNanos
                    renderTimeNanos = frameTimeNanos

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
                }
            }
        } finally {
            Log.i("MBoxVis", "loop stop style=$selectedStyleId")
        }
    }

    val ctx = LocalContext.current
    var artBitmap by remember(imageUri) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(imageUri) {
        if (!imageUri.isNullOrBlank()) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    artBitmap = com.bumptech.glide.Glide.with(ctx)
                        .asBitmap()
                        .load(imageUri)
                        .submit()
                        .get()
                } catch (_: Exception) {
                    artBitmap = null
                }
            }
        } else {
            artBitmap = null
        }
    }

    val recordDiameter = stageDim * 0.62f
    val recordRadiusPx = (with(density) { stageDim.toPx() }) * 0.62f / 2f
    var lastLoggedState by remember { mutableStateOf("") }

    Box(
        modifier = modifier
            .size(stageDim)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF17191B))
            .clipToBounds()
            .onGloballyPositioned { coords ->
                val stageDimPx = with(density) { stageDim.toPx() }
                val centerInRoot = coords.positionInRoot() + Offset(coords.size.width / 2f, coords.size.height / 2f)
                val radiusPx = stageDimPx * 0.35f
                if (centerInRoot != Offset.Zero && radiusPx > 0f) {
                    stageCenter = centerInRoot
                    stageRadius = radiusPx
                    val rendererType = if (selectedStyleId in glStyleIds) "gl" else if (selectedStyleId == "off") "none" else "canvas"
                    val logKey = "$selectedStyleId-$rendererType-${stageDimPx.toInt()}-${centerInRoot.x}-${centerInRoot.y}-$radiusPx"
                    if (logKey != lastLoggedState) {
                        lastLoggedState = logKey
                        Log.i(
                            "MBoxVis",
                            "style=$selectedStyleId renderer=$rendererType stage=${stageDimPx.toInt()}x${stageDimPx.toInt()} centre=(${String.format(java.util.Locale.US, "%.1f", centerInRoot.x)},${String.format(java.util.Locale.US, "%.1f", centerInRoot.y)}) radius=${String.format(java.util.Locale.US, "%.1f", radiusPx)}"
                        )
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // LAYER A — Full-field background visualizer
        if (selectedStyleId in backgroundStyleIds) {
            if (selectedStyleId in glStyleIds) {
                AndroidView(
                    factory = { ctx ->
                        GLTextureOrSurfaceView(ctx, selectedStyleId, accentColor, features, artBitmap)
                    },
                    update = { view ->
                        view.updateFeatures(selectedStyleId, accentColor, features, artBitmap)
                    },
                    onRelease = { view ->
                        view.onPause()
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                LabCanvasStyleRenderer(
                    styleId = selectedStyleId,
                    renderTimeNanos = renderTimeNanos,
                    features = features,
                    primaryColor = accentColor,
                    secondaryColor = Color(0xFF7FD3A8),
                    albumArtUri = imageUri,
                    vinylAngle = vinylSpin.angle,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // LAYER B — VinylRecord (centred, 62% stageDim, ALWAYS fully visible with soft dark drop shadow)
        Box(
            modifier = Modifier
                .size(recordDiameter)
                .shadow(elevation = 12.dp, shape = CircleShape),
            contentAlignment = Alignment.Center
        ) {
            VinylRecord(
                angle = { vinylSpin.angle },
                artBitmap = artBitmap,
                accent = accentColor,
                modifier = Modifier.fillMaxSize()
            )
        }

        // LAYER C — Ring/edge visualizers drawn AROUND the record (inner radius = record radius + 4 dp)
        if (selectedStyleId in ringStyleIds) {
            val fftData = playerController.visualizerManager.fftFlow.collectAsState().value
            when (selectedStyleId) {
                "circular_rings" -> {
                    com.mediaplayer.ui.player.CircularSpectrumVisualizer(
                        fftData = fftData,
                        accentColor = accentColor,
                        deviceState = DeviceState.OPTIMAL,
                        vinylScale = 1f,
                        vinylRadiusOverride = recordRadiusPx,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                "orbiting_stardust" -> {
                    com.mediaplayer.ui.components.OrbitingStardustVisualizer(
                        fftData = fftData,
                        accentColor = accentColor,
                        deviceState = DeviceState.OPTIMAL,
                        vinylScale = 1f,
                        vinylRadiusOverride = recordRadiusPx,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                "acoustic_ripples" -> {
                    com.mediaplayer.ui.components.AcousticRipplesVisualizer(
                        fftData = fftData,
                        accentColor = accentColor,
                        deviceState = DeviceState.OPTIMAL,
                        vinylScale = 1f,
                        vinylRadiusOverride = recordRadiusPx,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                "symmetrical_waves" -> {
                    com.mediaplayer.ui.components.SymmetricalVisualizer(
                        fftFlow = playerController.visualizerManager.fftFlow,
                        barColor = accentColor,
                        deviceState = DeviceState.OPTIMAL,
                        vinylRadiusOverride = recordRadiusPx,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                "particle_swarms", "volumetric_particles" -> {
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
            }
        }

        // LAYER D — Optional thin beat glow on record rim
        if (features.pulse > 0.05f) {
            val glowAlpha = (0.35f * features.pulse).coerceIn(0f, 0.35f)
            androidx.compose.foundation.Canvas(modifier = Modifier.size(recordDiameter)) {
                drawCircle(
                    color = accentColor.copy(alpha = glowAlpha),
                    radius = size.width / 2f,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }
    }
}

class GLTextureOrSurfaceView(
    context: Context,
    initialStyle: String,
    accentColor: Color,
    initialFeatures: AudioFeatures,
    initialArtBitmap: android.graphics.Bitmap? = null
) : GLSurfaceView(context) {

    private val renderer = LabGlRenderer()

    init {
        setEGLContextClientVersion(3)
        renderer.activeStyle = initialStyle
        renderer.primaryColor = floatArrayOf(accentColor.red, accentColor.green, accentColor.blue)
        renderer.features = initialFeatures
        renderer.albumArtBitmap = initialArtBitmap
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun updateFeatures(styleId: String, accentColor: Color, feat: AudioFeatures, artBmp: android.graphics.Bitmap? = null) {
        renderer.activeStyle = styleId
        renderer.primaryColor = floatArrayOf(accentColor.red, accentColor.green, accentColor.blue)
        renderer.features = feat
        renderer.albumArtBitmap = artBmp
    }
}

package com.mbox.stream.ui.faceplate.components

import android.util.Log
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.mediaplayer.data.model.NowPlayingState
import com.mbox.stream.ui.faceplate.theme.FaceplateThemeColors
import java.util.Locale
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

const val PIVOT_X = 0.82f
const val PIVOT_Y = 0.22f
const val CENTER_X = 0.44f
const val CENTER_Y = 0.50f
const val RECORD_RADIUS = 0.42f
const val ARM_LENGTH = 0.42f

fun stylusDistanceFromRecordCenter(angleDeg: Float): Float {
    val alpha = angleDeg * (Math.PI / 180.0).toFloat()
    val sx = PIVOT_X - ARM_LENGTH * sin(alpha)
    val sy = PIVOT_Y + ARM_LENGTH * cos(alpha)
    val dx = sx - CENTER_X
    val dy = sy - CENTER_Y
    return sqrt(dx * dx + dy * dy)
}

fun tonearmAngle(progress: Float, playing: Boolean): Float {
    if (!playing && progress == 0f) return -24.0f

    val p = progress.coerceIn(0f, 1f)
    val r = (0.92f - 0.50f * p) * RECORD_RADIUS

    val dx = PIVOT_X - CENTER_X
    val dy = CENTER_Y - PIVOT_Y
    val D = sqrt(dx * dx + dy * dy)
    val L = ARM_LENGTH

    val cosGamma = ((D * D + L * L - r * r) / (2f * D * L)).coerceIn(-1f, 1f)
    val gamma = acos(cosGamma)

    val phiPC = atan2(dx, dy)
    val armAngleRad = phiPC - gamma
    val armAngleDeg = armAngleRad * (180f / Math.PI.toFloat())

    return armAngleDeg
}

@Composable
fun Turntable(
    isPlaying: Boolean,
    progress: Float,
    imageUri: String?,
    artBitmap: android.graphics.Bitmap? = null,
    angle: Float,
    accentColor: Color,
    nowPlayingState: NowPlayingState,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Turntable(
        isPlaying = isPlaying,
        progress = progress,
        imageUri = imageUri,
        artBitmap = artBitmap,
        angle = { angle },
        accentColor = accentColor,
        nowPlayingState = nowPlayingState,
        onSeekTo = onSeekTo,
        modifier = modifier
    )
}

@Composable
fun Turntable(
    isPlaying: Boolean,
    progress: Float,
    imageUri: String?,
    artBitmap: android.graphics.Bitmap? = null,
    angle: () -> Float = { 0f },
    accentColor: Color,
    nowPlayingState: NowPlayingState,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FaceplateThemeColors
    val density = LocalDensity.current
    val ctx = androidx.compose.ui.platform.LocalContext.current

    var loadedBitmap by remember(imageUri) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(imageUri) {
        if (!imageUri.isNullOrBlank()) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    loadedBitmap = com.bumptech.glide.Glide.with(ctx)
                        .asBitmap()
                        .load(imageUri)
                        .submit()
                        .get()
                } catch (_: Exception) {
                    loadedBitmap = null
                }
            }
        } else {
            loadedBitmap = null
        }
    }
    val effectiveBitmap = artBitmap ?: loadedBitmap

    val targetAngle = tonearmAngle(progress, isPlaying)
    val animAngle = remember { Animatable(if (isPlaying) targetAngle else -24.0f) }
    var tonearmState by rememberSaveable { mutableStateOf(if (isPlaying) "playing" else "rest") }

    val armScale by animateFloatAsState(
        targetValue = if (tonearmState == "lifting" || tonearmState == "lowering") 1.04f else 1.0f,
        animationSpec = tween(durationMillis = 250),
        label = "TonearmLift"
    )

    fun calcStylusR(ang: Float): Float {
        return stylusDistanceFromRecordCenter(ang) / RECORD_RADIUS
    }

    var isRestored by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!isRestored) {
            isRestored = true
            Log.i("MBoxStream", "MBoxStream tonearm restored state=$tonearmState angle=${String.format(Locale.US, "%.1f", animAngle.value)} stylusR=${String.format(Locale.US, "%.2f", calcStylusR(animAngle.value))}")
        }
    }

    LaunchedEffect(isPlaying, progress) {
        if (!isPlaying && progress == 0f) {
            if (tonearmState != "rest") {
                tonearmState = "lifting"
                Log.i("MBoxStream", "MBoxStream tonearm state=lifting angle=${String.format(Locale.US, "%.1f", animAngle.value)} stylusR=${String.format(Locale.US, "%.2f", calcStylusR(animAngle.value))}")
                animAngle.animateTo(-24.0f, animationSpec = tween(450, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)))
                tonearmState = "rest"
                Log.i("MBoxStream", "MBoxStream tonearm state=rest angle=-24.0 stylusR=${String.format(Locale.US, "%.2f", calcStylusR(-24.0f))}")
            }
        } else if (!isPlaying && progress > 0f) {
            if (tonearmState != "lifting") {
                tonearmState = "lifting"
                Log.i("MBoxStream", "MBoxStream tonearm state=lifting angle=${String.format(Locale.US, "%.1f", animAngle.value)} stylusR=${String.format(Locale.US, "%.2f", calcStylusR(animAngle.value))}")
                animAngle.animateTo(-24.0f, animationSpec = tween(450, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)))
            }
        } else if (isPlaying) {
            if (tonearmState == "rest" || tonearmState == "lifting") {
                tonearmState = "lowering"
                Log.i("MBoxStream", "MBoxStream tonearm state=lowering angle=${String.format(Locale.US, "%.1f", animAngle.value)} stylusR=${String.format(Locale.US, "%.2f", calcStylusR(animAngle.value))}")
                animAngle.animateTo(targetAngle, animationSpec = tween(450, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)))

                tonearmState = "dropping"
                Log.i("MBoxStream", "MBoxStream tonearm state=dropping angle=${String.format(Locale.US, "%.1f", animAngle.value)} stylusR=${String.format(Locale.US, "%.2f", calcStylusR(animAngle.value))}")
                kotlinx.coroutines.delay(120)

                tonearmState = "playing"
                Log.i("MBoxStream", "MBoxStream tonearm state=playing angle=${String.format(Locale.US, "%.1f", animAngle.value)} stylusR=${String.format(Locale.US, "%.2f", calcStylusR(animAngle.value))}")
            } else if (tonearmState == "playing") {
                animAngle.animateTo(targetAngle, animationSpec = tween(200, easing = LinearEasing))
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(1f)
            .shadow(elevation = 16.dp, shape = RoundedCornerShape(14.dp))
            .background(Color(0xFF17191B), shape = RoundedCornerShape(14.dp))
            .border(1.dp, Color(0xFF2A2D30), shape = RoundedCornerShape(14.dp))
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }

        val platterCenterX = widthPx * 0.44f
        val platterCenterY = heightPx * 0.50f
        val platterRadius = (widthPx * 0.78f) / 2f
        val slipmatRadius = platterRadius * 0.92f

        val pivotX = widthPx * 0.82f
        val pivotY = heightPx * 0.22f

        // LAYER 1 (z = 1f): Plinth, Platter, Strobe dots, Slipmat, Pitch slider, Lamp dot
        Canvas(modifier = Modifier.fillMaxSize().zIndex(1f)) {
            // 1. Top edge highlight (1-px white 6%)
            drawRect(
                color = Color.White.copy(alpha = 0.06f),
                topLeft = Offset(14.dp.toPx(), 1.dp.toPx()),
                size = Size(widthPx - 28.dp.toPx(), 1.dp.toPx())
            )

            // 2. Platter (#141618)
            drawCircle(
                color = Color(0xFF141618),
                radius = platterRadius,
                center = Offset(platterCenterX, platterCenterY)
            )

            // Platter outer rim line (#2A2D30)
            drawCircle(
                color = Color(0xFF2A2D30),
                radius = platterRadius,
                center = Offset(platterCenterX, platterCenterY),
                style = Stroke(width = 1.5.dp.toPx())
            )

            // 72 Strobe dots on platter rim (#3A3D41)
            val strobeRadius = platterRadius - 4.dp.toPx()
            for (i in 0 until 72) {
                val angleRad = (i * 360f / 72f) * (Math.PI / 180f).toFloat()
                val dotX = platterCenterX + strobeRadius * cos(angleRad)
                val dotY = platterCenterY + strobeRadius * sin(angleRad)
                val dotRadius = if (i % 4 == 0) 2.2.dp.toPx() else 1.3.dp.toPx()

                drawCircle(
                    color = Color(0xFF3A3D41),
                    radius = dotRadius,
                    center = Offset(dotX, dotY)
                )
            }

            // 3. Slipmat (#0E0F10)
            drawCircle(
                color = Color(0xFF0E0F10),
                radius = slipmatRadius,
                center = Offset(platterCenterX, platterCenterY)
            )

            // Pitch slider track on right edge
            val trackX = widthPx * 0.92f
            val trackTopY = heightPx * 0.40f
            val trackBottomY = heightPx * 0.80f
            drawLine(
                color = Color(0xFF2A2D30),
                start = Offset(trackX, trackTopY),
                end = Offset(trackX, trackBottomY),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            // Pitch knob at center
            drawRoundRect(
                color = Color(0xFF3A3D41),
                topLeft = Offset(trackX - 5.dp.toPx(), (trackTopY + trackBottomY) / 2f - 4.dp.toPx()),
                size = Size(10.dp.toPx(), 8.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            )

            // Lamp dot near bottom-right
            val lampX = widthPx * 0.88f
            val lampY = heightPx * 0.88f
            drawCircle(
                color = if (isPlaying) accentColor else Color(0xFF3A3D41),
                radius = 3.dp.toPx(),
                center = Offset(lampX, lampY)
            )

            // Progress Arc on record surface
            if (isPlaying && progress > 0f) {
                val arcRadius = (slipmatRadius * 0.85f)
                val sweepAngle = progress.coerceIn(0f, 1f) * 120f
                drawArc(
                    color = Color(0xFFECEAE4).copy(alpha = 0.22f),
                    startAngle = -90f,
                    sweepAngle = 120f,
                    useCenter = false,
                    topLeft = Offset(platterCenterX - arcRadius, platterCenterY - arcRadius),
                    size = Size(arcRadius * 2f, arcRadius * 2f),
                    style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                )
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    topLeft = Offset(platterCenterX - arcRadius, platterCenterY - arcRadius),
                    size = Size(arcRadius * 2f, arcRadius * 2f),
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        // LAYER 2 (z = 2f): Vinyl Record & Centre Album Art Label
        val recordSizeDp = maxWidth * 0.70f
        val recordOffsetX = maxWidth * 0.09f
        val recordOffsetY = maxHeight * 0.15f

        Box(
            modifier = Modifier
                .size(recordSizeDp)
                .offset(x = recordOffsetX, y = recordOffsetY)
                .zIndex(2f)
        ) {
            VinylRecord(
                angle = angle,
                artBitmap = effectiveBitmap,
                accent = accentColor,
                modifier = Modifier.fillMaxSize()
            )
        }

        // LAYER 3 (z = 3f): Tonearm Shadow, Tonearm Tube, Headshell, Cartridge, Stylus, Pivot Base Cap
        Canvas(modifier = Modifier.fillMaxSize().zIndex(3f)) {
            // Counterweight behind pivot
            drawRoundRect(
                color = Color(0xFFCFCBC2),
                topLeft = Offset(pivotX - 6.dp.toPx(), pivotY - 18.dp.toPx()),
                size = Size(12.dp.toPx(), 16.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )

            // S-Curved Tonearm & Headshell (drawn ON TOP of Vinyl Record)
            rotate(degrees = animAngle.value, pivot = Offset(pivotX, pivotY)) {
                val armLength = heightPx * 0.42f * armScale
                val shadowOffsetY = if (armScale > 1.01f) 6.dp.toPx() else 3.dp.toPx()
                val shadowOffsetX = if (armScale > 1.01f) 4.dp.toPx() else 2.dp.toPx()

                // 5. Tonearm Shadow on top of vinyl
                val shadowPath = Path().apply {
                    moveTo(pivotX + shadowOffsetX, pivotY + shadowOffsetY)
                    cubicTo(
                        pivotX - 21.dp.toPx() + shadowOffsetX, pivotY + armLength * 0.3f + shadowOffsetY,
                        pivotX + 19.dp.toPx() + shadowOffsetX, pivotY + armLength * 0.7f + shadowOffsetY,
                        pivotX - 6.dp.toPx() + shadowOffsetX, pivotY + armLength + shadowOffsetY
                    )
                }
                drawPath(
                    path = shadowPath,
                    color = Color.Black.copy(alpha = 0.30f),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                )

                // 6. Tonearm Tube & S-bend (0.045R wide solid metal)
                val armPath = Path().apply {
                    moveTo(pivotX, pivotY)
                    cubicTo(
                        pivotX - 25.dp.toPx(), pivotY + armLength * 0.3f,
                        pivotX + 15.dp.toPx(), pivotY + armLength * 0.7f,
                        pivotX - 10.dp.toPx(), pivotY + armLength
                    )
                }
                // Darker outer metal edge
                drawPath(
                    path = armPath,
                    color = Color(0xFF8C8880),
                    style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round)
                )
                // Light metal tube body
                drawPath(
                    path = armPath,
                    color = Color(0xFFCFCBC2),
                    style = Stroke(width = 4.0.dp.toPx(), cap = StrokeCap.Round)
                )
                // 1 px highlight line on metal tube
                drawPath(
                    path = armPath,
                    color = Color(0xFFECEAE4).copy(alpha = 0.80f),
                    style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
                )

                // 7. Headshell (Solid block 0.18R x 0.10R ~ 16x9.5 dp, cartridge & finger-lift tab)
                val headX = pivotX - 10.dp.toPx()
                val headY = pivotY + armLength
                val headPath = Path().apply {
                    moveTo(headX - 8.dp.toPx(), headY)
                    lineTo(headX + 8.dp.toPx(), headY)
                    lineTo(headX + 6.dp.toPx(), headY + 9.5.dp.toPx())
                    lineTo(headX - 6.dp.toPx(), headY + 9.5.dp.toPx())
                    close()
                }
                drawPath(path = headPath, color = Color(0xFFECEAE4))

                // Finger-lift tab extending from right side
                drawLine(
                    color = Color(0xFFCFCBC2),
                    start = Offset(headX + 8.dp.toPx(), headY + 3.dp.toPx()),
                    end = Offset(headX + 12.dp.toPx(), headY + 1.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Dark cartridge block under headshell
                drawRoundRect(
                    color = Color(0xFF2A2D30),
                    topLeft = Offset(headX - 4.5.dp.toPx(), headY + 2.dp.toPx()),
                    size = Size(9.dp.toPx(), 6.5.dp.toPx()),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )

                // Stylus dot under headshell
                drawCircle(
                    color = accentColor,
                    radius = 3.dp.toPx(),
                    center = Offset(headX, headY + 11.dp.toPx())
                )
            }

            // 8. Pivot Base Cap (on top of pivot point)
            drawCircle(
                color = Color(0xFF141618),
                radius = 11.dp.toPx(),
                center = Offset(pivotX, pivotY)
            )
            drawCircle(
                color = Color(0xFF3A3D41),
                radius = 11.dp.toPx(),
                center = Offset(pivotX, pivotY),
                style = Stroke(width = 1.5.dp.toPx())
            )
            drawCircle(
                color = Color(0xFFCFCBC2),
                radius = 4.dp.toPx(),
                center = Offset(pivotX, pivotY)
            )
        }

        // LAYER 4 (z = 4f): UI Speed dots & START·STOP pill
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 12.dp, start = 12.dp)
                .zIndex(4f),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = if (isPlaying) accentColor else Color(0xFF2A2D30),
                modifier = Modifier.size(16.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "33",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isPlaying) colors.inkOnAccent else Color(0xFF9A9C9F)
                    )
                }
            }

            Surface(
                shape = CircleShape,
                color = Color(0xFF2A2D30),
                modifier = Modifier.size(16.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "45",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF9A9C9F)
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Color(0xFF141618),
            border = BorderStroke(1.dp, Color(0xFF2A2D30)),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 12.dp, start = 12.dp)
                .zIndex(4f)
        ) {
            Text(
                text = "START·STOP",
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF9A9C9F),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

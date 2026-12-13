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
const val VINYL_RADIUS = 0.35f          // = recordSizeDp 0.70 / 2
const val ARM_LENGTH = 0.42f
const val HEAD_OFFSET_X = -0.18f * VINYL_RADIUS        // headX offset
const val HEAD_H = 0.10f * VINYL_RADIUS
const val STYLUS_LX = HEAD_OFFSET_X                     // ≈ -0.063
const val STYLUS_LY = ARM_LENGTH + HEAD_H * 1.15f       // ≈ 0.460
const val REST_ANGLE = -24.0f
const val START_R = 0.78f   // fraction of the VINYL radius
const val END_R = 0.40f

// needle position for an arm angle (same rotation as DrawScope.rotate)
fun stylusPoint(angleDeg: Float): Pair<Float, Float> {
    val a = Math.toRadians(angleDeg.toDouble()).toFloat()
    val x = PIVOT_X + STYLUS_LX * cos(a) - STYLUS_LY * sin(a)
    val y = PIVOT_Y + STYLUS_LX * sin(a) + STYLUS_LY * cos(a)
    return x to y
}

fun stylusDistanceFromRecordCenter(angleDeg: Float): Float {
    val (sx, sy) = stylusPoint(angleDeg)
    val dx = sx - CENTER_X; val dy = sy - CENTER_Y
    return sqrt(dx * dx + dy * dy)
}

fun tonearmAngle(progress: Float, playing: Boolean): Float {
    if (!playing && progress == 0f) return REST_ANGLE
    val p = progress.coerceIn(0f, 1f)
    val r = (START_R + (END_R - START_R) * p) * VINYL_RADIUS
    val dx = PIVOT_X - CENTER_X
    val dy = CENTER_Y - PIVOT_Y
    val d = sqrt(dx * dx + dy * dy)
    val ls = sqrt(STYLUS_LX * STYLUS_LX + STYLUS_LY * STYLUS_LY)
    val cosG = ((d * d + ls * ls - r * r) / (2f * d * ls)).coerceIn(-1f, 1f)
    val gamma = acos(cosG)
    val phi = atan2(dx, dy)
    val delta = kotlin.math.asin(-STYLUS_LX / ls)   // needle is left of the arm axis
    return ((phi - gamma - delta) * (180f / Math.PI.toFloat()))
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
    val animAngle = remember { Animatable(if (isPlaying) targetAngle else REST_ANGLE) }
    var tonearmState by rememberSaveable { mutableStateOf(if (isPlaying) "playing" else "rest") }

    val armScale by animateFloatAsState(
        targetValue = if (tonearmState == "lifting" || tonearmState == "lowering") 1.04f else 1.0f,
        animationSpec = tween(durationMillis = 250),
        label = "TonearmLift"
    )

    fun calcStylusR(ang: Float): Float {
        return stylusDistanceFromRecordCenter(ang) / VINYL_RADIUS
    }

    var isRestored by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!isRestored) {
            isRestored = true
            Log.i("MBoxStream", "MBoxStream tonearm restored state=$tonearmState angle=${String.format(Locale.US, "%.1f", animAngle.value)} stylusR=${String.format(Locale.US, "%.2f", calcStylusR(animAngle.value))}")
        }
    }

    val currentProgress by rememberUpdatedState(progress)

    LaunchedEffect(isPlaying) {
        if (!isPlaying) {
            if (tonearmState != "rest" && tonearmState != "lifting") {
                tonearmState = "lifting"
                val cur = animAngle.value
                Log.i("MBoxStream", "MBoxStream tonearm state=lifting angle=${String.format(Locale.US, "%.1f", cur)} stylusR=${String.format(Locale.US, "%.2f", calcStylusR(cur))}")
                animAngle.animateTo(REST_ANGLE, animationSpec = tween(450, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)))
                tonearmState = "rest"
                Log.i("MBoxStream", "MBoxStream tonearm state=rest angle=${String.format(Locale.US, "%.1f", REST_ANGLE)} stylusR=${String.format(Locale.US, "%.2f", calcStylusR(REST_ANGLE))}")
            }
        } else {
            if (tonearmState == "rest" || tonearmState == "lifting") {
                tonearmState = "lowering"
                val startAng = animAngle.value
                Log.i("MBoxStream", "MBoxStream tonearm state=lowering angle=${String.format(Locale.US, "%.1f", startAng)} stylusR=${String.format(Locale.US, "%.2f", calcStylusR(startAng))}")

                val currentTarget = tonearmAngle(currentProgress, true)
                animAngle.animateTo(currentTarget, animationSpec = tween(450, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)))

                tonearmState = "dropping"
                val dropAng = animAngle.value
                Log.i("MBoxStream", "MBoxStream tonearm state=dropping angle=${String.format(Locale.US, "%.1f", dropAng)} stylusR=${String.format(Locale.US, "%.2f", calcStylusR(dropAng))}")
                kotlinx.coroutines.delay(120)

                tonearmState = "playing"
                val playAng = animAngle.value
                Log.i("MBoxStream", "MBoxStream tonearm state=playing angle=${String.format(Locale.US, "%.1f", playAng)} stylusR=${String.format(Locale.US, "%.2f", calcStylusR(playAng))}")
            }
        }
    }

    LaunchedEffect(currentProgress, isPlaying, tonearmState) {
        if (isPlaying && tonearmState == "playing") {
            val pAngle = tonearmAngle(currentProgress, true)
            animAngle.animateTo(pAngle, animationSpec = tween(200, easing = LinearEasing))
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
            val R_px = widthPx * VINYL_RADIUS
            val armLength = heightPx * ARM_LENGTH * armScale
            val shadowOffsetX = 0.02f * R_px * (if (armScale > 1.01f) 1.5f else 1.0f)
            val shadowOffsetY = 0.03f * R_px * (if (armScale > 1.01f) 1.5f else 1.0f)
            val tubeW = 0.075f * R_px
            val headW = 0.22f * R_px
            val headH = HEAD_H * widthPx
            val pivotR = 0.11f * R_px

            // Counterweight cylinder behind pivot
            drawRoundRect(
                color = Color(0xFFC9CDD2),
                topLeft = Offset(pivotX - pivotR * 0.45f, pivotY - pivotR * 1.2f),
                size = Size(pivotR * 0.90f, pivotR * 1.1f),
                cornerRadius = CornerRadius(pivotR * 0.2f, pivotR * 0.2f)
            )

            // S-Curved Tonearm & Headshell (drawn ON TOP of Vinyl Record)
            rotate(degrees = animAngle.value, pivot = Offset(pivotX, pivotY)) {
                // 5. Tonearm Shadow on top of vinyl
                val shadowPath = Path().apply {
                    moveTo(pivotX + shadowOffsetX, pivotY + shadowOffsetY)
                    cubicTo(
                        pivotX - R_px * 0.45f + shadowOffsetX, pivotY + armLength * 0.3f + shadowOffsetY,
                        pivotX + R_px * 0.30f + shadowOffsetX, pivotY + armLength * 0.7f + shadowOffsetY,
                        pivotX - R_px * 0.18f + shadowOffsetX, pivotY + armLength + shadowOffsetY
                    )
                }
                drawPath(
                    path = shadowPath,
                    color = Color.Black.copy(alpha = 0.12f),
                    style = Stroke(width = tubeW * 1.6f, cap = StrokeCap.Round)
                )
                drawPath(
                    path = shadowPath,
                    color = Color.Black.copy(alpha = 0.25f),
                    style = Stroke(width = tubeW * 1.1f, cap = StrokeCap.Round)
                )

                // 6. Tonearm Tube & S-bend
                val armPath = Path().apply {
                    moveTo(pivotX, pivotY)
                    cubicTo(
                        pivotX - R_px * 0.45f, pivotY + armLength * 0.3f,
                        pivotX + R_px * 0.30f, pivotY + armLength * 0.7f,
                        pivotX - R_px * 0.18f, pivotY + armLength
                    )
                }
                // Darker outer metal edge (#8A9097)
                drawPath(
                    path = armPath,
                    color = Color(0xFF8A9097),
                    style = Stroke(width = tubeW, cap = StrokeCap.Round)
                )
                // Light metal tube body (#C9CDD2)
                drawPath(
                    path = armPath,
                    color = Color(0xFFC9CDD2),
                    style = Stroke(width = tubeW * 0.78f, cap = StrokeCap.Round)
                )
                // Highlight line (#F2F4F6) offset by -tubeW * 0.2f
                val highlightPath = Path().apply {
                    moveTo(pivotX - tubeW * 0.2f, pivotY)
                    cubicTo(
                        pivotX - R_px * 0.45f - tubeW * 0.2f, pivotY + armLength * 0.3f,
                        pivotX + R_px * 0.30f - tubeW * 0.2f, pivotY + armLength * 0.7f,
                        pivotX - R_px * 0.18f - tubeW * 0.2f, pivotY + armLength
                    )
                }
                drawPath(
                    path = highlightPath,
                    color = Color(0xFFF2F4F6).copy(alpha = 0.90f),
                    style = Stroke(width = tubeW * 0.18f, cap = StrokeCap.Round)
                )

                // 7. Headshell
                val headX = pivotX - R_px * 0.18f
                val headY = pivotY + armLength

                val headShadowPath = Path().apply {
                    moveTo(headX - headW * 0.5f + shadowOffsetX, headY + shadowOffsetY)
                    lineTo(headX + headW * 0.5f + shadowOffsetX, headY + shadowOffsetY)
                    lineTo(headX + headW * 0.4f + shadowOffsetX, headY + headH + shadowOffsetY)
                    lineTo(headX - headW * 0.4f + shadowOffsetX, headY + headH + shadowOffsetY)
                    close()
                }
                drawPath(path = headShadowPath, color = Color.Black.copy(alpha = 0.30f))

                val headPath = Path().apply {
                    moveTo(headX - headW * 0.5f, headY)
                    lineTo(headX + headW * 0.5f, headY)
                    lineTo(headX + headW * 0.4f, headY + headH)
                    lineTo(headX - headW * 0.4f, headY + headH)
                    close()
                }
                // SOLID filled headshell block #D5D9DE
                drawPath(path = headPath, color = Color(0xFFD5D9DE))

                // Dark cartridge #222222 band along bottom edge
                drawRoundRect(
                    color = Color(0xFF222222),
                    topLeft = Offset(headX - headW * 0.42f, headY + headH * 0.62f),
                    size = Size(headW * 0.84f, headH * 0.38f),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )

                // Finger-lift tab extending from right side
                drawLine(
                    color = Color(0xFFC9CDD2),
                    start = Offset(headX + headW * 0.5f, headY + headH * 0.3f),
                    end = Offset(headX + headW * 0.75f, headY + headH * 0.1f),
                    strokeWidth = tubeW * 0.6f,
                    cap = StrokeCap.Round
                )

                // Stylus tip under headshell
                drawCircle(
                    color = accentColor,
                    radius = tubeW * 0.35f,
                    center = Offset(headX, headY + headH * 1.15f)
                )
            }

            // 8. Pivot Base Cap (0.11R filled circle + cap on top of pivot point)
            drawCircle(
                color = Color(0xFF141618),
                radius = pivotR,
                center = Offset(pivotX, pivotY)
            )
            drawCircle(
                color = Color(0xFF3A3D41),
                radius = pivotR,
                center = Offset(pivotX, pivotY),
                style = Stroke(width = 1.5.dp.toPx())
            )
            drawCircle(
                color = Color(0xFFC9CDD2),
                radius = pivotR * 0.40f,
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

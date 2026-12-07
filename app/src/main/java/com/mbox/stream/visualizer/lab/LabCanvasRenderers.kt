package com.mbox.stream.visualizer.lab

// R6b Part 4: Oscilloscope phosphor trace & Ambient Cover album art rendering
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mbox.stream.visualizer.AudioFeatures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

@Composable
fun LabCanvasStyleRenderer(
    styleId: String,
    renderTimeNanos: Long,
    features: AudioFeatures,
    primaryColor: Color,
    secondaryColor: Color,
    albumArtUri: String?,
    vinylAngle: Float = 0f,
    modifier: Modifier = Modifier
) {
    when (styleId) {
        "plain_bars" -> PlainBarsCanvas(renderTimeNanos, features, primaryColor, secondaryColor, modifier)
        "digital_bars" -> DigitalBarsCanvas(renderTimeNanos, features, primaryColor, secondaryColor, modifier)
        "glass_bars" -> GlassBarsCanvas(renderTimeNanos, features, primaryColor, secondaryColor, modifier)
        "oscilloscope" -> OscilloscopeCanvas(renderTimeNanos, features, primaryColor, secondaryColor, vinylAngle, modifier)
        "liquid_spline" -> LiquidSplineCanvas(renderTimeNanos, features, primaryColor, secondaryColor, modifier)
        "particle_swarms" -> ParticleSwarmCanvas(renderTimeNanos, features, primaryColor, secondaryColor, modifier)
        "volumetric_particles" -> VolumetricParticlesCanvas(renderTimeNanos, features, primaryColor, secondaryColor, modifier)
        "ambient_cover" -> AmbientCoverCanvas(renderTimeNanos, features, primaryColor, secondaryColor, albumArtUri, modifier)
        else -> PlainBarsCanvas(renderTimeNanos, features, primaryColor, secondaryColor, modifier)
    }
}

@Composable
fun PlainBarsCanvas(
    renderTimeNanos: Long,
    features: AudioFeatures,
    primaryColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE")
        val _frame = renderTimeNanos

        val width = size.width
        val height = size.height
        val centerY = height * 0.5f
        val numBars = 64
        val areaWidth = min(width * 0.86f, 1100f)
        val barWidth = areaWidth / numBars
        val startX = (width - areaWidth) / 2f
        val maxBarHeight = height * 0.30f

        for (i in 0 until numBars) {
            val idx = (i * 256 / numBars).coerceIn(0, 255)
            val valFft = features.fft[idx].coerceIn(0f, 1.2f)
            val barH = max(2f, valFft * maxBarHeight)
            val cx = startX + barWidth * (i + 0.5f)
            val t = i.toFloat() / (numBars - 1)
            val color = Color(
                red = primaryColor.red + (secondaryColor.red - primaryColor.red) * t,
                green = primaryColor.green + (secondaryColor.green - primaryColor.green) * t,
                blue = primaryColor.blue + (secondaryColor.blue - primaryColor.blue) * t,
                alpha = 0.95f
            )

            drawLine(
                color = color,
                start = Offset(cx, centerY - barH),
                end = Offset(cx, centerY + barH),
                strokeWidth = max(2f, barWidth * 0.55f),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun DigitalBarsCanvas(
    renderTimeNanos: Long,
    features: AudioFeatures,
    primaryColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    val peaks = remember { FloatArray(32) }
    val holds = remember { FloatArray(32) }

    Canvas(modifier = modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE")
        val _frame = renderTimeNanos

        val width = size.width
        val height = size.height
        val numCols = 32
        val segs = 22
        val areaWidth = min(width * 0.9f, 1100f)
        val gap = max(3f, areaWidth / numCols * 0.18f)
        val colWidth = areaWidth / numCols - gap
        val startX = (width - areaWidth) / 2f
        val topY = height * 0.20f
        val totalH = height * 0.58f
        val segH = totalH / segs
        val segGap = max(2f, segH * 0.22f)

        for (i in 0 until numCols) {
            val idx = (i * 256 / numCols).coerceIn(0, 255)
            val valFft = features.fft[idx].coerceIn(0f, 1f)
            val lit = (valFft * segs).roundToInt()

            if (lit >= peaks[i]) {
                peaks[i] = lit.toFloat()
                holds[i] = 0.45f
            } else {
                holds[i] -= 0.016f
                if (holds[i] < 0) {
                    peaks[i] = max(0f, peaks[i] - 0.2f)
                }
            }

            val px = startX + i * (colWidth + gap)
            for (s in 0 until segs) {
                val sy = topY + totalH - (s + 1) * segH
                val frac = s.toFloat() / segs
                val color = if (frac < 0.6f) secondaryColor else if (frac < 0.85f) primaryColor else Color(1f, 0.3f, 0.3f)
                val alpha = if (s < lit) 0.95f else 0.08f

                drawRect(
                    color = color.copy(alpha = alpha),
                    topLeft = Offset(px, sy + segGap / 2f),
                    size = Size(colWidth, segH - segGap)
                )
            }

            val pk = peaks[i].toInt()
            if (pk > 0) {
                val py = topY + totalH - pk * segH - segH * 0.15f
                drawRect(
                    color = Color.White,
                    topLeft = Offset(px, py),
                    size = Size(colWidth, max(2f, segH * 0.18f))
                )
            }
        }
    }
}

@Composable
fun GlassBarsCanvas(
    renderTimeNanos: Long,
    features: AudioFeatures,
    primaryColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE")
        val _frame = renderTimeNanos

        val width = size.width
        val height = size.height
        val baselineY = height * 0.72f
        val numBars = 24
        val areaWidth = width * 0.90f
        val step = areaWidth / numBars
        val barWidth = step * 0.62f
        val startX = (width - areaWidth) / 2f

        for (i in 0 until numBars) {
            val idx = (i * 256 / numBars).coerceIn(0, 255)
            val valFft = features.fft[idx].coerceIn(0f, 1f)
            val barH = max(10f, valFft * height * 0.42f)
            val px = startX + i * step + (step - barWidth) / 2f
            val py = baselineY - barH

            // Frosted glass bar body standing on baseline at 72% height
            drawRoundRect(
                color = primaryColor.copy(alpha = 0.25f),
                topLeft = Offset(px, py),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            )

            // Glass specular top border highlight
            drawLine(
                color = Color.White.copy(alpha = 0.55f),
                start = Offset(px + 0.5f, py + 0.5f),
                end = Offset(px + barWidth - 0.5f, py + 0.5f),
                strokeWidth = 1.dp.toPx()
            )

            // Red/Blue chromatic fringes
            drawLine(
                color = Color(1f, 0.3f, 0.3f, 0.35f),
                start = Offset(px - 1.5f, py),
                end = Offset(px - 1.5f, py + barH),
                strokeWidth = 1.dp.toPx()
            )
            drawLine(
                color = Color(0.3f, 0.6f, 1f, 0.35f),
                start = Offset(px + barWidth + 1.5f, py),
                end = Offset(px + barWidth + 1.5f, py + barH),
                strokeWidth = 1.dp.toPx()
            )

            // Faded reflection below baseline
            val reflH = barH * 0.35f
            drawRoundRect(
                color = secondaryColor.copy(alpha = 0.12f),
                topLeft = Offset(px, baselineY + 2f),
                size = Size(barWidth, reflH),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            )
        }
    }
}

@Composable
fun OscilloscopeCanvas(
    renderTimeNanos: Long,
    features: AudioFeatures,
    primaryColor: Color,
    secondaryColor: Color,
    vinylAngle: Float = 0f,
    modifier: Modifier = Modifier
) {
    val history = remember { ArrayDeque<Path>() }

    Canvas(modifier = modifier.fillMaxSize()) {
        val width = size.width
        val height = size.height
        val center = Offset(width / 2f, height / 2f)

        val stageRadius = min(width, height) / 2f
        val recordRadius = stageRadius * 0.62f

        val innerR = recordRadius + 10.dp.toPx()
        val outerR = stageRadius - 8.dp.toPx()
        val midR = (innerR + outerR) / 2f
        val amplitude = (outerR - innerR) / 2f

        val phosphorGreen = Color(0xFF7FD3A8)
        val beatFactor = if (features.pulse > 0.3f || features.beat) 1.15f else 1.0f

        // 1. Graticule (dim green #7FD3A8 at alpha 0.15)
        val graticuleColor = phosphorGreen.copy(alpha = 0.15f)
        drawCircle(
            color = graticuleColor,
            radius = innerR,
            center = center,
            style = Stroke(width = 1.dp.toPx())
        )
        drawCircle(
            color = graticuleColor,
            radius = midR,
            center = center,
            style = Stroke(width = 1.dp.toPx())
        )
        drawCircle(
            color = graticuleColor,
            radius = outerR,
            center = center,
            style = Stroke(width = 1.dp.toPx())
        )

        // 12 short radial ticks spanning from innerR to outerR
        for (k in 0 until 12) {
            val tickAngleRad = (k * 30f) * (Math.PI / 180f).toFloat()
            val cosA = cos(tickAngleRad)
            val sinA = sin(tickAngleRad)
            val start = Offset(center.x + innerR * cosA, center.y + innerR * sinA)
            val end = Offset(center.x + outerR * cosA, center.y + outerR * sinA)
            drawLine(
                color = graticuleColor,
                start = start,
                end = end,
                strokeWidth = 1.dp.toPx()
            )
        }

        // 2. Build current Trace Path
        val wave = features.wave
        val waveLen = wave.size
        var isSilent = true
        for (i in 0 until waveLen) {
            if (abs(wave[i]) > 0.001f) {
                isSilent = false
                break
            }
        }

        val driftAngleDeg = vinylAngle * 0.25f
        val currentPath = Path()

        if (isSilent || waveLen == 0) {
            // Clean circle at r = midR
            currentPath.addOval(Rect(center.x - midR, center.y - midR, center.x + midR, center.y + midR))
        } else {
            val numPoints = 512
            val level = features.level.coerceIn(0f, 1f)
            val scaleFactor = amplitude * (0.6f + 0.6f * level)

            for (i in 0 until numPoints) {
                val waveIdx = (i * waveLen / numPoints).coerceIn(0, waveLen - 1)
                val sample = wave[waveIdx]
                val r = midR + sample * scaleFactor
                val angleDeg = (i.toFloat() / numPoints) * 360f + driftAngleDeg
                val angleRad = angleDeg * (Math.PI / 180f).toFloat()

                val px = center.x + r * cos(angleRad)
                val py = center.y + r * sin(angleRad)

                if (i == 0) {
                    currentPath.moveTo(px, py)
                } else {
                    currentPath.lineTo(px, py)
                }
            }
            currentPath.close()
        }

        // 3. Draw Phosphor History (last 4 traces)
        val historyAlphas = floatArrayOf(0.10f, 0.18f, 0.30f, 0.50f)
        val historyCount = history.size
        for (idx in 0 until historyCount) {
            val path = history[idx]
            val alphaIdx = (4 - historyCount + idx).coerceIn(0, 3)
            val alpha = (historyAlphas[alphaIdx] * beatFactor).coerceIn(0f, 1f)
            drawPath(
                path = path,
                color = phosphorGreen.copy(alpha = alpha),
                style = Stroke(
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }

        // 4. Draw Current Trace with soft glow
        val glowAlpha = (0.25f * beatFactor).coerceIn(0f, 1f)
        val mainAlpha = (1.0f * beatFactor).coerceIn(0f, 1f)

        drawPath(
            path = currentPath,
            color = phosphorGreen.copy(alpha = glowAlpha),
            style = Stroke(
                width = 6.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        drawPath(
            path = currentPath,
            color = phosphorGreen.copy(alpha = mainAlpha),
            style = Stroke(
                width = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        // Update Phosphor History buffer
        if (history.size >= 4) {
            history.removeFirst()
        }
        history.addLast(Path().apply { addPath(currentPath) })
    }
}

@Composable
fun LiquidSplineCanvas(
    renderTimeNanos: Long,
    features: AudioFeatures,
    primaryColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE")
        val _frame = renderTimeNanos

        val width = size.width
        val height = size.height
        val cy = height * 0.5f
        val x0 = width * 0.04f
        val x1 = width * 0.96f
        val amp = height * 0.30f
        val numNodes = 32

        for (layer in 2 downTo 0) {
            val path = Path()
            path.moveTo(x0, cy)

            for (i in 0 until numNodes) {
                val idx = (i * 256 / numNodes).coerceIn(0, 255)
                val valFft = features.fft[idx].coerceIn(0f, 1f)
                val px = x0 + (x1 - x0) * (i.toFloat() / (numNodes - 1))
                val py = cy - valFft * amp * (1f - layer * 0.18f)
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }

            for (i in numNodes - 1 downTo 0) {
                val idx = (i * 256 / numNodes).coerceIn(0, 255)
                val valFft = features.fft[idx].coerceIn(0f, 1f)
                val px = x0 + (x1 - x0) * (i.toFloat() / (numNodes - 1))
                val py = cy + valFft * amp * (1f - layer * 0.18f)
                path.lineTo(px, py)
            }
            path.close()

            val alpha = if (layer == 0) 0.85f else (0.35f - layer * 0.08f)
            val color = if (layer == 0) primaryColor else secondaryColor
            drawPath(path = path, color = color.copy(alpha = alpha.coerceIn(0.1f, 1f)))
        }
    }
}

@Composable
fun ParticleSwarmCanvas(
    renderTimeNanos: Long,
    features: AudioFeatures,
    primaryColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    val N = 2000
    val pAngle = remember { FloatArray(N) { (Math.random() * Math.PI * 2.0).toFloat() } }
    val pRadius = remember { FloatArray(N) { 0.10f + Math.random().toFloat() * 0.32f } }
    val px = remember { FloatArray(N) }
    val py = remember { FloatArray(N) }
    val vx = remember { FloatArray(N) }
    val vy = remember { FloatArray(N) }

    Canvas(modifier = modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE")
        val _frame = renderTimeNanos

        val width = size.width
        val height = size.height
        val asp = width / height
        val burst = if (features.beat) 0.9f * (0.4f + features.bass) else 0f
        val nowSec = renderTimeNanos / 1_000_000_000.0

        for (i in 0 until N) {
            // Orbital tangential velocity from mid
            pAngle[i] += (0.2f + features.mid * 0.8f) * 0.016f

            var targetR = pRadius[i] + (kotlin.math.sin(nowSec * 1.5 + i) * 0.02f).toFloat()
            if (burst > 0f) {
                targetR += burst * 0.15f
            }

            var X = 0.5f + cos(pAngle[i]) * targetR
            var Y = 0.5f + sin(pAngle[i]) * targetR

            val dx = X - 0.5f
            val dy = (Y - 0.5f) / asp
            val d = sqrt(dx * dx + dy * dy) + 1e-4f

            var ax = -dx * 0.35f
            var ay = -dy * 0.35f
            if (burst > 0f) {
                ax += (dx / d) * burst * 4f
                ay += (dy / d) * burst * 4f
            }

            vx[i] = (vx[i] + ax * 0.016f) * 0.96f
            vy[i] = (vy[i] + ay * 0.016f) * 0.96f
            X += vx[i] * 0.016f / asp
            Y += vy[i] * 0.016f

            px[i] = X
            py[i] = Y

            val sx = X * width
            val sy = Y * height
            val color = if (i % 2 == 0) primaryColor else secondaryColor

            val recordRadiusPx = min(width, height) * 0.62f / 2f
            val minRadiusPx = recordRadiusPx + 4.dp.toPx()
            val dxC = sx - width / 2f
            val dyC = sy - height / 2f
            val distC = sqrt(dxC * dxC + dyC * dyC)

            if (distC >= minRadiusPx) {
                drawCircle(
                    color = color.copy(alpha = 0.75f),
                    radius = 1.5f.dp.toPx(),
                    center = Offset(sx, sy)
                )
            }
        }
    }
}

@Composable
fun VolumetricParticlesCanvas(
    renderTimeNanos: Long,
    features: AudioFeatures,
    primaryColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    val N = 1000
    val p = remember {
        FloatArray(N * 3).apply {
            for (i in 0 until N) {
                val y = 1f - 2f * (i + 0.5f) / N
                val r = sqrt(1f - y * y)
                val a = i * 2.39996f
                this[i * 3] = cos(a) * r
                this[i * 3 + 1] = y
                this[i * 3 + 2] = sin(a) * r
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE")
        val _frame = renderTimeNanos

        val width = size.width
        val height = size.height
        val R = 1.25f + features.bass * 0.35f + features.pulse * 0.15f
        val focal = min(width, height) * 0.90f

        for (i in 0 until N) {
            val X = p[i * 3] * R
            val Y = p[i * 3 + 1] * R
            val Z = p[i * 3 + 2] * R + 4.2f

            if (Z > 0.2f) {
                val sx = width / 2f + (X / Z) * focal
                val sy = height / 2f + (Y / Z) * focal
                val size = (7f / Z) * (1f + features.pulse * 0.3f)
                val alpha = (1f / (1f + Z * 0.2f)).coerceIn(0.1f, 0.9f)

                val recordRadiusPx = min(width, height) * 0.62f / 2f
                val minRadiusPx = recordRadiusPx + 4.dp.toPx()
                val dxC = sx - width / 2f
                val dyC = sy - height / 2f
                val distC = sqrt(dxC * dxC + dyC * dyC)

                if (distC >= minRadiusPx) {
                    drawCircle(
                        color = primaryColor.copy(alpha = alpha),
                        radius = size.dp.toPx(),
                        center = Offset(sx, sy)
                    )
                }
            }
        }
    }
}

@Composable
fun AmbientCoverCanvas(
    renderTimeNanos: Long,
    features: AudioFeatures,
    primaryColor: Color,
    secondaryColor: Color,
    albumArtUri: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var artBitmap by remember(albumArtUri) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(albumArtUri) {
        if (!albumArtUri.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                try {
                    val drawable = com.bumptech.glide.Glide.with(context)
                        .asBitmap()
                        .load(albumArtUri)
                        .submit()
                        .get()
                    artBitmap = drawable.asImageBitmap()
                } catch (_: Exception) {
                    artBitmap = null
                }
            }
        } else {
            artBitmap = null
        }
    }

    val rotationAngle = (renderTimeNanos / 1_000_000_000.0 * 2.0).toFloat() % 360f

    Canvas(modifier = modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE")
        val _frame = renderTimeNanos

        val width = size.width
        val height = size.height
        val sizePx = min(width, height) * 0.42f * (1f + features.pulse * 0.04f + features.bass * 0.02f)
        val bmp = artBitmap

        drawRect(color = Color.Black)

        if (bmp != null) {
            // Blurred, slowly turning background cover
            rotate(degrees = rotationAngle, pivot = Offset(width / 2f, height / 2f)) {
                val bgDim = max(width, height) * 1.2f
                drawImage(
                    image = bmp,
                    dstOffset = IntOffset((width / 2f - bgDim / 2f).toInt(), (height / 2f - bgDim / 2f).toInt()),
                    dstSize = IntSize(bgDim.toInt(), bgDim.toInt()),
                    alpha = 0.45f
                )
            }

            drawRect(color = Color.Black.copy(alpha = 0.35f))

            // Sharp pulsing center cover
            drawImage(
                image = bmp,
                dstOffset = IntOffset((width / 2f - sizePx / 2f).toInt(), (height * 0.47f - sizePx / 2f).toInt()),
                dstSize = IntSize(sizePx.toInt(), sizePx.toInt())
            )
        } else {
            // Fallback generated glow & box
            drawCircle(
                color = primaryColor.copy(alpha = 0.25f + features.pulse * 0.15f),
                radius = sizePx * 1.2f,
                center = Offset(width / 2f, height * 0.47f)
            )

            drawRoundRect(
                color = primaryColor.copy(alpha = 0.8f),
                topLeft = Offset(width / 2f - sizePx / 2f, height * 0.47f - sizePx / 2f),
                size = Size(sizePx, sizePx),
                cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                style = Stroke(width = 2.dp.toPx())
            )
        }
    }
}

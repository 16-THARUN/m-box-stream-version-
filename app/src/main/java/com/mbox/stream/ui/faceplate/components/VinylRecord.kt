package com.mbox.stream.ui.faceplate.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.min

@Composable
fun VinylRecord(
    angle: Float,
    artBitmap: Bitmap?,
    accent: Color,
    modifier: Modifier = Modifier
) {
    VinylRecord(
        angle = { angle },
        artBitmap = artBitmap,
        accent = accent,
        modifier = modifier
    )
}

@Composable
fun VinylRecord(
    angle: Float,
    artImageBitmap: ImageBitmap?,
    accent: Color,
    modifier: Modifier = Modifier
) {
    VinylRecord(
        angle = { angle },
        artImageBitmap = artImageBitmap,
        accent = accent,
        modifier = modifier
    )
}

@Composable
fun VinylRecord(
    angle: () -> Float,
    artBitmap: Bitmap?,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val imageBitmap = remember(artBitmap) { artBitmap?.asImageBitmap() }
    VinylRecord(
        angle = angle,
        artImageBitmap = imageBitmap,
        accent = accent,
        modifier = modifier
    )
}

@Composable
fun VinylRecord(
    angle: () -> Float,
    artImageBitmap: ImageBitmap?,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        // Base black disc (fixed)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val recordRadius = min(size.width, size.height) / 2f
            drawCircle(
                color = Color(0xFF101214),
                radius = recordRadius,
                center = center
            )
        }

        // ROTATING LAYER: Grooves, run-out ring, album art label (angle read during graphicsLayer draw phase)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = angle()
                }
        ) {
            val width = size.width
            val height = size.height
            val recordRadius = min(width, height) / 2f
            val center = Offset(width / 2f, height / 2f)

            val outerGrooveR = recordRadius * 0.96f
            val innerGrooveR = recordRadius * 0.38f
            val stepPx = 1.5.dp.toPx()

            var r = innerGrooveR
            while (r <= outerGrooveR) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.08f),
                    radius = r,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
                r += stepPx
            }

            // Run-out ring
            drawCircle(
                color = Color(0xFF16181A),
                radius = recordRadius * 0.38f,
                center = center
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.06f),
                radius = recordRadius * 0.38f,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )

            // Album-art label at 36% of the record's diameter (radius = 36% of recordRadius)
            val labelRadius = recordRadius * 0.36f
            val labelPath = Path().apply {
                addOval(Rect(center.x - labelRadius, center.y - labelRadius, center.x + labelRadius, center.y + labelRadius))
            }

            clipPath(labelPath) {
                if (artImageBitmap != null) {
                    val srcW = artImageBitmap.width
                    val srcH = artImageBitmap.height
                    val minDim = minOf(srcW, srcH)
                    val srcX = (srcW - minDim) / 2
                    val srcY = (srcH - minDim) / 2

                    drawImage(
                        image = artImageBitmap,
                        srcOffset = IntOffset(srcX, srcY),
                        srcSize = IntSize(minDim, minDim),
                        dstOffset = IntOffset((center.x - labelRadius).toInt(), (center.y - labelRadius).toInt()),
                        dstSize = IntSize((labelRadius * 2f).toInt(), (labelRadius * 2f).toInt())
                    )
                } else {
                    drawRect(
                        color = accent,
                        topLeft = Offset(center.x - labelRadius, center.y - labelRadius),
                        size = Size(labelRadius * 2f, labelRadius * 2f)
                    )
                }
            }

            // Label outer rim ring
            drawCircle(
                color = Color.White.copy(alpha = 0.15f),
                radius = labelRadius,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
        }

        // NON-ROTATING LAYER: Fixed diagonal sheen & spindle hole
        Canvas(modifier = Modifier.fillMaxSize()) {
            val width = size.width
            val height = size.height
            val recordRadius = min(width, height) / 2f
            val center = Offset(width / 2f, height / 2f)

            val sheenBrush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.12f),
                    Color.White.copy(alpha = 0.02f),
                    Color.Transparent,
                    Color.White.copy(alpha = 0.02f),
                    Color.White.copy(alpha = 0.12f)
                ),
                start = Offset(center.x - recordRadius, center.y - recordRadius),
                end = Offset(center.x + recordRadius, center.y + recordRadius)
            )
            val sheenPath = Path().apply {
                addOval(Rect(center.x - recordRadius, center.y - recordRadius, center.x + recordRadius, center.y + recordRadius))
            }
            clipPath(sheenPath) {
                drawRect(
                    brush = sheenBrush,
                    topLeft = Offset(center.x - recordRadius, center.y - recordRadius),
                    size = Size(recordRadius * 2f, recordRadius * 2f)
                )
            }

            // Spindle hole
            val holeRadius = 4.dp.toPx()
            drawCircle(
                color = Color(0xFF090A0B),
                radius = holeRadius,
                center = center
            )
            drawCircle(
                color = Color(0xFFCFCBC2).copy(alpha = 0.7f),
                radius = holeRadius,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }
}

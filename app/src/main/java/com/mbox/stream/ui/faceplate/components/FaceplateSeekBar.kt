package com.mbox.stream.ui.faceplate.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp

@Composable
fun FaceplateSeekBar(
    currentPositionMs: Long,
    totalDurationMs: Long,
    accentColor: Color,
    onSeek: (Long) -> Unit,
    onDraggingChange: ((Boolean, Long) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    val duration = if (totalDurationMs > 0) totalDurationMs else 1L
    val actualProgress = (currentPositionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }

    val displayProgress = if (isDragging) dragProgress else actualProgress

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(duration) {
                detectTapGestures(
                    onTap = { tapOffset ->
                        val widthPx = size.width.toFloat()
                        if (widthPx > 0) {
                            val newProg = (tapOffset.x / widthPx).coerceIn(0f, 1f)
                            onSeek((newProg * duration).toLong())
                        }
                    }
                )
            }
            .pointerInput(duration) {
                detectDragGestures(
                    onDragStart = { startOffset ->
                        isDragging = true
                        val widthPx = size.width.toFloat()
                        if (widthPx > 0) {
                            dragProgress = (startOffset.x / widthPx).coerceIn(0f, 1f)
                            val targetMs = (dragProgress * duration).toLong()
                            onDraggingChange?.invoke(true, targetMs)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    },
                    onDragEnd = {
                        if (isDragging) {
                            val targetMs = (dragProgress * duration).toLong()
                            onSeek(targetMs)
                            onDraggingChange?.invoke(false, targetMs)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            isDragging = false
                        }
                    },
                    onDragCancel = {
                        if (isDragging) {
                            isDragging = false
                            onDraggingChange?.invoke(false, currentPositionMs)
                        }
                    },
                    onDrag = { change, _ ->
                        if (isDragging) {
                            val widthPx = size.width.toFloat()
                            if (widthPx > 0) {
                                dragProgress = (change.position.x / widthPx).coerceIn(0f, 1f)
                                val targetMs = (dragProgress * duration).toLong()
                                onDraggingChange?.invoke(true, targetMs)
                                change.consume()
                            }
                        }
                    }
                )
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .align(Alignment.Center)
                .clip(RoundedCornerShape(percent = 50))
                .background(Color.White.copy(alpha = 0.15f))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val widthPx = size.width
                val heightPx = size.height
                val filledWidthPx = (displayProgress * widthPx).coerceIn(0f, widthPx)

                if (filledWidthPx > 0f) {
                    drawRect(
                        color = accentColor,
                        size = Size(filledWidthPx, heightPx)
                    )
                }

                if (filledWidthPx > 0f && filledWidthPx < widthPx) {
                    drawRect(
                        color = Color.White,
                        topLeft = Offset(filledWidthPx - 1.5.dp.toPx(), 0f),
                        size = Size(3.dp.toPx(), heightPx)
                    )
                }
            }
        }
    }
}

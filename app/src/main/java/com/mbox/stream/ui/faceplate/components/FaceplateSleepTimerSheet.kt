package com.mbox.stream.ui.faceplate.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mbox.stream.player.SleepTimerMode
import com.mbox.stream.player.SleepTimerState
import com.mbox.stream.ui.faceplate.theme.FaceplateThemeColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaceplateSleepTimerSheet(
    sleepTimerState: SleepTimerState,
    onSetMinutes: (Int) -> Unit,
    onSetEndOfSong: () -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = FaceplateThemeColors

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.ground,
        contentColor = colors.text,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.lineStrong) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 16.dp)) {
                Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = colors.accent, modifier = Modifier.size(24.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "SLEEP TIMER",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = colors.accent,
                    letterSpacing = 0.5.sp
                )
            }

            Text(
                text = "Fade out and pause playback when timer finishes.",
                fontSize = 12.sp,
                color = colors.textMuted,
                modifier = Modifier.padding(bottom = 16.dp)
            )

            val options = listOf(
                "15 MINUTES" to 15,
                "30 MINUTES" to 30,
                "45 MINUTES" to 45,
                "60 MINUTES" to 60
            )

            options.forEach { (label, minutes) ->
                val isSelected = (sleepTimerState.mode is SleepTimerMode.Minutes && (sleepTimerState.mode as SleepTimerMode.Minutes).totalMinutes == minutes)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.surface,
                    border = BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) colors.accent else colors.line),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clickable {
                            onSetMinutes(minutes)
                            onDismiss()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = label,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isSelected) colors.accent else colors.text
                        )
                        if (isSelected) {
                            Icon(Icons.Rounded.Check, contentDescription = "Active", tint = colors.accent)
                        }
                    }
                }
            }

            // End of song option
            val isEndOfSong = sleepTimerState.mode is SleepTimerMode.EndOfSong
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors.surface,
                border = BorderStroke(if (isEndOfSong) 2.dp else 1.dp, if (isEndOfSong) colors.accent else colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clickable {
                        onSetEndOfSong()
                        onDismiss()
                    }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "END OF SONG",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isEndOfSong) colors.accent else colors.text
                    )
                    if (isEndOfSong) {
                        Icon(Icons.Rounded.Check, contentDescription = "Active", tint = colors.accent)
                    }
                }
            }

            // Turn off option
            if (sleepTimerState.isActive) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.surfaceRaised,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clickable {
                            onCancelTimer()
                            onDismiss()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "TURN OFF SLEEP TIMER",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

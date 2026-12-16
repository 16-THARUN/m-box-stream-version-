package com.mbox.stream.ui.faceplate.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaplayer.data.model.NowPlayingState
import com.mbox.stream.player.DeckState
import com.mbox.stream.ui.faceplate.theme.FaceplateThemeColors
import com.mbox.stream.util.AudioOutputDetector

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaceplateSignalPathSheet(
    nowPlayingState: NowPlayingState,
    deckState: DeckState? = null,
    onResetEq: (() -> Unit)? = null,
    onResetLevelling: (() -> Unit)? = null,
    onResetDeck: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val colors = FaceplateThemeColors
    val context = LocalContext.current
    val signal = nowPlayingState.signalPath
    val isLossless = signal?.format?.contains("lossless", ignoreCase = true) == true
    val realOutputDevice = AudioOutputDetector.getActiveOutputDeviceName(context)

    // Calculate processing lines
    val processingLines = mutableListOf<String>()

    if (nowPlayingState.eqEnabled) {
        processingLines.add("EQ: Active")
    }

    if (signal != null && signal.levelGainText.isNotBlank() && signal.levelGainText != "OFF") {
        processingLines.add("Levelling: ${signal.levelGainText}")
    }

    val rpm = deckState?.rpm ?: 33
    val pitch = deckState?.pitchPct ?: 0f
    val effectiveSpeed = deckState?.effectiveSpeed ?: 1.0f

    if (rpm != 33 || effectiveSpeed != 1.0f) {
        val rpmStr = "$rpm RPM"
        val speedStr = String.format(java.util.Locale.US, "Speed ×%.2f", effectiveSpeed)
        processingLines.add("$speedStr · $rpmStr")
    }

    if (pitch != 0f) {
        val sign = if (pitch > 0) "+" else ""
        processingLines.add(String.format(java.util.Locale.US, "Pitch %s%.1f %%", sign, pitch))
    }

    val processingSummary = if (processingLines.isEmpty()) "BYPASSED" else processingLines.joinToString("\n")
    val processingStatus = if (processingLines.isEmpty()) "BYPASSED" else "ACTIVE"

    val isTimeStretched = effectiveSpeed != 1.0f || pitch != 0f
    val resamplerVal = if (isTimeStretched) "USED (time-stretch by player)" else "NOT USED"
    val resamplerStatus = if (isTimeStretched) "ACTIVE" else "BYPASSED"

    val hasLevellingGain = signal != null && signal.levelGainText.isNotBlank() && signal.levelGainText != "OFF"
    val volumeVal = if (hasLevellingGain) "App gain ${signal?.levelGainText} (levelling)" else "System volume"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.ground,
        contentColor = colors.text,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.lineStrong) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
        ) {
            // Big Status Word
            Text(
                text = if (isLossless) "LOSSLESS STREAM" else "LOSSY STREAM",
                fontFamily = FontFamily.SansSerif,
                fontSize = 34.sp,
                fontWeight = FontWeight.ExtraBold,
                color = colors.accent,
                letterSpacing = 0.5.sp
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Plain sentence
            Text(
                text = if (isLossless)
                    "Audio is passed without loss of original resolution to output hardware."
                else
                    "Audio is compressed using YouTube's stream codec and played via ExoPlayer.",
                fontSize = 14.sp,
                color = colors.textSub,
                lineHeight = 20.sp
            )

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "AUDIO SIGNAL PATH",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textMuted,
                letterSpacing = 0.12.sp,
                modifier = Modifier.padding(bottom = 16.dp)
            )

            // Timeline Steps
            val steps = listOf(
                Triple("SOURCE", signal?.format ?: "OPUS · 160 kbps", "OK"),
                Triple("DECODER", signal?.decoder ?: "Media3 · Opus", "OK"),
                Triple("RESAMPLER", resamplerVal, resamplerStatus),
                Triple("PROCESSING", processingSummary, processingStatus),
                Triple("VOLUME", volumeVal, "PASSTHROUGH"),
                Triple("OUTPUT", "$realOutputDevice (AUDIOTRACK)", "OK")
            )

            steps.forEachIndexed { index, (label, valText, status) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (index == 0 || index == steps.lastIndex) colors.accent else colors.lineStrong)
                        )

                        Spacer(modifier = Modifier.width(16.dp))

                        Column {
                            Text(
                                text = label,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textMuted,
                                letterSpacing = 0.12.sp
                            )
                            Text(
                                text = valText.uppercase(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.text
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line)
                    ) {
                        Text(
                            text = status,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (status == "OK") colors.accent else colors.textMuted,
                            letterSpacing = 0.1.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                if (index < steps.lastIndex) {
                    Box(
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .width(2.dp)
                            .height(10.dp)
                            .background(colors.line)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // "What would change the path" Card
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "WHAT WOULD CHANGE THE PATH?",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textMuted,
                        letterSpacing = 0.12.sp,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    val hasActions = nowPlayingState.eqEnabled || hasLevellingGain || rpm != 33 || pitch != 0f

                    if (hasActions) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (nowPlayingState.eqEnabled && onResetEq != null) {
                                Button(
                                    onClick = onResetEq,
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceRaised),
                                    border = BorderStroke(1.dp, colors.line),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text("TURN OFF EQ", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                                }
                            }
                            if (hasLevellingGain && onResetLevelling != null) {
                                Button(
                                    onClick = onResetLevelling,
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceRaised),
                                    border = BorderStroke(1.dp, colors.line),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text("TURN OFF LEVELLING", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                                }
                            }
                            if ((rpm != 33 || pitch != 0f) && onResetDeck != null) {
                                Button(
                                    onClick = onResetDeck,
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceRaised),
                                    border = BorderStroke(1.dp, colors.line),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text("BACK TO 33 RPM / PITCH 0", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "• Path is untouched\n• Connect Bluetooth → Audio is re-encoded by codec (AAC / SBC)\n• Connect USB DAC → Direct bitstream output",
                            fontSize = 12.sp,
                            color = colors.textSub,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
        }
    }
}

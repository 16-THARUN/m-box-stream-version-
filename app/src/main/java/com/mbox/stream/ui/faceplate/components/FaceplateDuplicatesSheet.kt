package com.mbox.stream.ui.faceplate.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mbox.stream.csv.ImportRow
import com.mbox.stream.importing.DupAnalysisResult
import com.mbox.stream.importing.DupGroup
import com.mbox.stream.ui.faceplate.theme.FaceplateThemeColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaceplateDuplicatesSheet(
    playlistName: String,
    analysisResult: DupAnalysisResult,
    onUpdateOnSpotify: (DupAnalysisResult) -> Unit = {},
    onSaveCleanCopyOnSpotify: (DupAnalysisResult) -> Unit = {},
    onImportCleanIntoMbox: (List<ImportRow>) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = FaceplateThemeColors
    val context = LocalContext.current

    val groups = analysisResult.groups
    val totalSongs = analysisResult.totalSongs
    val totalToRemove = analysisResult.totalToRemove

    // Track which position is kept per group (defaults to first member = index 0)
    var keptPositionsMap by remember(analysisResult) {
        mutableStateOf(
            groups.associate { group ->
                group.groupId to (group.members.firstOrNull()?.position ?: -1)
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 24.dp)
        ) {
            // Header
            Text(
                text = "DUPLICATES ANALYSIS",
                fontFamily = FontFamily.Monospace,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = colors.text,
                letterSpacing = 0.5.sp,
                modifier = Modifier.padding(bottom = 6.dp)
            )

            // Sub-header summary
            val summaryStr = if (groups.isEmpty()) {
                "No duplicates in $playlistName"
            } else {
                "$playlistName · $totalSongs songs · ${groups.size} duplicate groups · $totalToRemove to remove"
            }

            Text(
                text = summaryStr,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = colors.accent,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            // Duplicate groups list or clean note
            if (groups.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(groups, key = { it.groupId }) { group ->
                        val keptPos = keptPositionsMap[group.groupId] ?: -1

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.surfaceRaised,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "GROUP #${group.groupId} · ${group.reason}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.accent
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = colors.surface,
                                        border = BorderStroke(1.dp, colors.line)
                                    ) {
                                        Text(
                                            text = group.layer,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.textSub,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                group.members.forEach { member ->
                                    val isKept = (member.position == keptPos)

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "#${member.position}",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            color = colors.textMuted,
                                            modifier = Modifier.width(36.dp)
                                        )

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = member.title,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = colors.text,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = member.artists.joinToString(", "),
                                                fontSize = 10.sp,
                                                color = colors.textMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        // Keep / Remove toggle button
                                        Button(
                                            onClick = {
                                                keptPositionsMap = keptPositionsMap.toMutableMap().apply {
                                                    put(group.groupId, member.position)
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (isKept) colors.accent else colors.surface
                                            ),
                                            border = BorderStroke(1.dp, if (isKept) colors.accent else colors.line),
                                            shape = RoundedCornerShape(6.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = if (isKept) "KEEP" else "REMOVE",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isKept) colors.inkOnAccent else colors.textSub
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.surfaceRaised,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                ) {
                    Text(
                        text = "No duplicates found in this playlist! It's already clean.",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = colors.textSub,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            // Credit line
            Text(
                text = "Playlist clean-up algorithm by Tharun",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = colors.textMuted,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            // Action Buttons
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (groups.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onUpdateOnSpotify(analysisResult) },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "UPDATE ON SPOTIFY",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.inkOnAccent
                            )
                        }

                        Button(
                            onClick = { onSaveCleanCopyOnSpotify(analysisResult) },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceRaised),
                            border = BorderStroke(1.dp, colors.line),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "SAVE CLEAN COPY",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.text
                            )
                        }
                    }
                }

                Button(
                    onClick = {
                        val keptPositions = keptPositionsMap.values.toSet()
                        val cleanRows = analysisResult.groups.flatMap { group ->
                            group.members.filter { keptPositions.contains(it.position) }
                        }.ifEmpty { analysisResult.groups.flatMap { it.members }.take(1) }

                        onImportCleanIntoMbox(cleanRows)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceRaised),
                    border = BorderStroke(1.dp, colors.accent),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "IMPORT CLEAN INTO m-BOX",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.accent
                    )
                }
            }
        }
    }
}

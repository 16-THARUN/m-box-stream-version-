package com.mbox.stream.ui.faceplate.components

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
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
import com.mbox.stream.csv.MboxCsvParseResult
import com.mbox.stream.ui.faceplate.theme.FaceplateThemeColors

enum class ImportSourceBadge {
    YOUTUBE, YT_MUSIC, SPOTIFY, CSV
}

data class UnifiedImportState(
    val defaultName: String,
    val sourceBadge: ImportSourceBadge,
    val rows: List<ImportRow>,
    val originalParseResult: MboxCsvParseResult? = null,
    val groupsCount: Int = 0
)

fun getCleanFileName(context: Context, uri: Uri): String {
    var fileName = ""
    try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1) {
                    fileName = cursor.getString(nameIndex) ?: ""
                }
            }
        }
    } catch (_: Exception) {}

    if (fileName.isBlank()) {
        fileName = uri.lastPathSegment ?: "Imported Playlist"
    }

    var clean = fileName
    if (clean.endsWith(".csv", ignoreCase = true)) clean = clean.dropLast(4)
    if (clean.endsWith(".txt", ignoreCase = true)) clean = clean.dropLast(4)
    if (clean.endsWith(".original", ignoreCase = true)) clean = clean.dropLast(9)
    if (clean.endsWith(".clean", ignoreCase = true)) clean = clean.dropLast(6)
    if (clean.endsWith(".original", ignoreCase = true)) clean = clean.dropLast(9)

    return clean.ifBlank { "Imported Playlist" }
}

data class MatchingProgress(
    val done: Int,
    val total: Int,
    val found: Int
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaceplateCsvPreviewSheet(
    importState: UnifiedImportState,
    matchingProgress: MatchingProgress? = null,
    onStopMatching: () -> Unit = {},
    onRetryMatching: () -> Unit = {},
    onReviewDuplicates: () -> Unit = {},
    onImport: (playlistName: String, finalRows: List<ImportRow>) -> Unit,
    onPreviewTrack: (videoId: String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val colors = FaceplateThemeColors
    val context = LocalContext.current
    val isMatching = matchingProgress != null

    DisposableEffect(isMatching) {
        val activity = context as? Activity
        if (isMatching && activity != null) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        } else {
            onDispose {}
        }
    }

    var playlistNameInput by remember { mutableStateOf(importState.defaultName) }
    var activeRows by remember(importState.rows) { mutableStateOf(importState.rows) }
    var skipSpotifyDuplicatesToggle by remember { mutableStateOf(true) }
    var skipSameVideoDuplicatesToggle by remember { mutableStateOf(true) }

    var showCheckList by remember { mutableStateOf(false) }

    val validVideoRowsCount = remember(activeRows) { activeRows.count { it.videoId.isNotBlank() && it.keep } }
    val dupSpotifyCount = remember(activeRows) { activeRows.count { !it.keep && (it.matchStatus == "dup_spotify" || it.matchStatus.isBlank()) } }
    val dupSameVideoCount = remember(activeRows) { activeRows.count { !it.keep && it.matchStatus == "dup_same_video" } }
    val duplicatesCount = remember(activeRows) { activeRows.count { !it.keep } }
    val checkCount = remember(activeRows) { activeRows.count { it.matchStatus == "check" && it.keep } }
    val notFoundCount = remember(activeRows) { activeRows.count { (it.matchStatus == "notfound" || it.matchStatus == "unavailable" || it.videoId.isBlank()) && it.keep } }

    val checkRows = remember(activeRows) { activeRows.filter { it.matchStatus == "check" && it.keep } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 16.dp)
        ) {
            // Scrollable Content Container
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                // Header with Source Badge
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "IMPORT PLAYLIST",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.text,
                        letterSpacing = 0.5.sp
                    )

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = colors.accent,
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text(
                            text = importState.sourceBadge.name.replace("_", " "),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.inkOnAccent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                // Playlist Name Field
                OutlinedTextField(
                    value = playlistNameInput,
                    onValueChange = { playlistNameInput = it },
                    label = { Text("PLAYLIST NAME", fontFamily = FontFamily.Monospace, fontSize = 10.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.line,
                        focusedLabelColor = colors.accent,
                        unfocusedLabelColor = colors.textMuted,
                        focusedTextColor = colors.text,
                        unfocusedTextColor = colors.text
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                )

                // Matching Progress Indicator
                if (matchingProgress != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.surfaceRaised,
                        border = BorderStroke(1.dp, colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "MATCHING SONGS (${matchingProgress.done} / ${matchingProgress.total})",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.accent
                                    )
                                    Text(
                                        text = "${matchingProgress.found} found so far",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        color = colors.textMuted
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = onStopMatching,
                                        contentPadding = PaddingValues(horizontal = 8.dp)
                                    ) {
                                        Text("STOP", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                                    }
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = colors.accent,
                                        strokeWidth = 2.dp
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { matchingProgress.done.toFloat() / matchingProgress.total.coerceAtLeast(1) },
                                modifier = Modifier.fillMaxWidth(),
                                color = colors.accent,
                                trackColor = colors.line
                            )
                        }
                    }
                } else {
                    // Summary Badge
                    val totalSongs = activeRows.size
                    val dupStr = if (duplicatesCount == 1) "1 duplicate" else "$duplicatesCount duplicates"
                    val songStr = if (totalSongs == 1) "1 song" else "$totalSongs songs"
                    val summaryText = "$songStr · $dupStr · $checkCount to check · $notFoundCount not found"

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.surfaceRaised,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Text(
                            text = summaryText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.accent,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                // Zero matched songs warning (shows ONLY when matching is finished and validVideoRowsCount == 0)
                if (matchingProgress == null && validVideoRowsCount == 0 && activeRows.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.surfaceRaised,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "No songs were found on YouTube. Try again, or check your connection.",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = onRetryMatching,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text("RETRY", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.inkOnAccent)
                            }
                        }
                    }
                }

                // Remove Spotify Duplicates Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "REMOVE DUPLICATES",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.text
                        )
                        val dupSpotifySongStr = if (dupSpotifyCount == 1) "1 duplicate song" else "$dupSpotifyCount duplicate songs"
                        Text(
                            text = "Removes $dupSpotifySongStr (one copy of each is kept)",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = colors.textMuted
                        )
                    }

                    Switch(
                        checked = skipSpotifyDuplicatesToggle,
                        onCheckedChange = { skipSpotifyDuplicatesToggle = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.inkOnAccent,
                            checkedTrackColor = colors.accent,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.surfaceRaised
                        )
                    )
                }

                if (dupSpotifyCount > 0) {
                    val dupSpotifyGroupsCount = remember(activeRows, importState.groupsCount) {
                        if (importState.groupsCount > 0) importState.groupsCount else 1
                    }
                    val dupSpotifyGroupStr = if (dupSpotifyGroupsCount == 1) "1 DUPLICATE GROUP" else "$dupSpotifyGroupsCount DUPLICATE GROUPS"
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = colors.surfaceRaised,
                        border = BorderStroke(1.dp, colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .clickable { onReviewDuplicates() }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "REVIEW $dupSpotifyGroupStr",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.accent
                            )
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = colors.accent
                            )
                        }
                    }
                }

                // Remove Same Video Duplicates Toggle
                if (matchingProgress == null && dupSameVideoCount > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SAME VIDEO DUPLICATES",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.text
                            )
                            val dupSameVideoSongStr = if (dupSameVideoCount == 1) "1 more song" else "$dupSameVideoCount more songs"
                            Text(
                                text = "$dupSameVideoSongStr matched the same YouTube video. Keep one copy",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = colors.textMuted
                            )
                        }

                        Switch(
                            checked = skipSameVideoDuplicatesToggle,
                            onCheckedChange = { skipSameVideoDuplicatesToggle = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = colors.inkOnAccent,
                                checkedTrackColor = colors.accent,
                                uncheckedThumbColor = colors.textMuted,
                                uncheckedTrackColor = colors.surfaceRaised
                            )
                        )
                    }
                }

                // Expandable Check These Section
                if (checkRows.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.surfaceRaised,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clickable { showCheckList = !showCheckList }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "CHECK THESE MATCHES (${checkRows.size})",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.accent
                                )
                                Icon(
                                    imageVector = if (showCheckList) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = colors.accent
                                )
                            }

                            AnimatedVisibility(visible = showCheckList) {
                                Column(modifier = Modifier.padding(top = 8.dp)) {
                                    checkRows.forEach { row ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = row.title,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = colors.text,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = row.artists.joinToString(", "),
                                                    fontSize = 10.sp,
                                                    color = colors.textMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }

                                            if (row.videoId.isNotBlank()) {
                                                IconButton(onClick = { onPreviewTrack(row.videoId) }) {
                                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = colors.accent)
                                                }
                                            }

                                            IconButton(onClick = {
                                                activeRows = activeRows.map { if (it.position == row.position) it.copy(keep = false) else it }
                                            }) {
                                                Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = colors.textSub)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Pinned Action Buttons (Always Visible!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text(
                        "CANCEL",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = colors.textSub
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Button(
                    onClick = {
                        val name = playlistNameInput.trim().ifBlank { importState.defaultName }
                        val effectiveAllRows = activeRows.map { row ->
                            if (!row.keep) {
                                if (row.matchStatus == "dup_same_video") {
                                    if (!skipSameVideoDuplicatesToggle) row.copy(keep = true) else row
                                } else {
                                    if (!skipSpotifyDuplicatesToggle) row.copy(keep = true) else row
                                }
                            } else {
                                row
                            }
                        }
                        onImport(name, effectiveAllRows)
                    },
                    enabled = (validVideoRowsCount > 0 && matchingProgress == null),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        "IMPORT",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = colors.inkOnAccent
                    )
                }
            }
        }
    }
}

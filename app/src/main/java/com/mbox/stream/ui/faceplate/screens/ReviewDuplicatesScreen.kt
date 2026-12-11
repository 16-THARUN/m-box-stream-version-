package com.mbox.stream.ui.faceplate.screens

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import com.mbox.stream.importing.DupGroup
import com.mbox.stream.ui.faceplate.theme.FaceplateThemeColors
import com.mbox.stream.ui.library.SpotifyDuplicatesViewModel
import java.io.File

fun exportDuplicatesCsv(context: Context, playlistName: String, rows: List<ImportRow>): File? {
    try {
        val fileName = "${playlistName.replace(Regex("[^A-Za-z0-9_-]"), "_")}_duplicates.csv"
        val file = File(context.cacheDir, fileName)
        file.bufferedWriter().use { out ->
            out.write("Position,Title,Artists,SpotifyUri,KeepOrRemove\n")
            for (r in rows) {
                val action = if (r.keep) "KEEP" else "REMOVE"
                val artStr = r.artists.joinToString("; ")
                out.write("${r.position},\"${r.title}\",\"$artStr\",${r.sourceUrl},$action\n")
            }
        }
        return file
    } catch (_: Exception) {
        return null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewDuplicatesScreen(
    viewModel: SpotifyDuplicatesViewModel,
    onUpdateOnSpotify: () -> Unit = {},
    onSaveCleanCopy: () -> Unit = {},
    onBack: () -> Unit
) {
    val colors = FaceplateThemeColors
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()

    var showMenu by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = colors.surface,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "REVIEW DUPLICATES",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.text
                        )
                        Text(
                            text = "${state.playlistName} · ${state.totalSongs} songs · ${state.groups.size} groups · ${state.totalToRemove} to remove",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = colors.text)
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More", tint = colors.text)
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Share list", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
                                onClick = {
                                    showMenu = false
                                    val shareText = "Duplicate review for ${state.playlistName}: ${state.totalToRemove} songs to remove out of ${state.totalSongs} songs."
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, shareText)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share Duplicate Summary"))
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Export CSV", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
                                onClick = {
                                    showMenu = false
                                    val csvFile = exportDuplicatesCsv(context, state.playlistName, state.rows)
                                    if (csvFile != null) {
                                        val uri = androidx.core.content.FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            csvFile
                                        )
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/csv"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Export Duplicates CSV"))
                                    }
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface)
            )
        },
        bottomBar = {
            if (state.groups.isNotEmpty()) {
                Surface(
                    color = colors.surfaceRaised,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onSaveCleanCopy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accent),
                            border = BorderStroke(1.dp, colors.accent),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("SAVE CLEAN COPY", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Button(
                            onClick = onUpdateOnSpotify,
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("UPDATE ON SPOTIFY", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.inkOnAccent)
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (state.groups.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No duplicates in ${state.playlistName}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.text
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    items(state.groups, key = { it.groupId }) { group ->
                        DupGroupItem(
                            group = group,
                            onSelectKept = { pos -> viewModel.selectKeptSong(group.groupId, pos) },
                            onMarkNotDuplicate = { viewModel.markGroupNotDuplicate(group.groupId) }
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun DupGroupItem(
    group: DupGroup,
    onSelectKept: (position: Int) -> Unit,
    onMarkNotDuplicate: () -> Unit
) {
    val colors = FaceplateThemeColors

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = colors.surfaceRaised,
        border = BorderStroke(1.dp, colors.line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Group Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "GROUP #${group.groupId} · ${group.reason}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.accent
                    )
                }

                TextButton(onClick = onMarkNotDuplicate, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                    Text(
                        text = "Not a duplicate",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = colors.textSub
                    )
                }
            }

            // Member Songs
            group.members.forEach { song ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable { onSelectKept(song.position) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Position badge
                    Text(
                        text = "#${song.position}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textMuted,
                        modifier = Modifier.width(36.dp)
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = song.artists.joinToString(", "),
                            fontSize = 10.sp,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = if (song.keep) colors.accent else colors.surface,
                        border = BorderStroke(1.dp, if (song.keep) colors.accent else colors.line),
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text(
                            text = if (song.keep) "KEEP" else "REMOVE",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (song.keep) colors.inkOnAccent else colors.textMuted,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

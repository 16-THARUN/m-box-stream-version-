package com.mbox.stream.ui.faceplate.screens

import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.mediaplayer.data.model.SourceTrack
import com.mbox.stream.csv.CsvPlaylistReader
import com.mbox.stream.csv.MboxPlaylistCsv
import com.mbox.stream.db.PlaylistEntity
import com.mbox.stream.db.SongEntity
import com.mbox.stream.importing.PlaylistMatcher
import com.mbox.stream.player.StreamPlayerController
import com.mbox.stream.ui.faceplate.components.FaceplateCsvPreviewSheet
import com.mbox.stream.ui.faceplate.components.FaceplateSongMenuSheet
import com.mbox.stream.ui.faceplate.components.ImportSourceBadge
import com.mbox.stream.ui.faceplate.components.SongMenuAction
import com.mbox.stream.ui.faceplate.components.UnifiedImportState
import com.mbox.stream.ui.faceplate.components.getCleanFileName
import com.mbox.stream.ui.faceplate.theme.FaceplateThemeColors
import com.mbox.stream.ui.library.LibraryViewModel
import com.mbox.stream.ui.library.toSourceTrack
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

enum class SpineKind {
    LIKED, DOWNLOADS, RECENTLY_PLAYED, PLAYLIST
}

data class LibrarySpine(
    val id: String,
    val kind: SpineKind,
    val name: String,
    val playlistEntity: PlaylistEntity? = null
)

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun FaceplateLibraryScreen(
    playerController: StreamPlayerController,
    libraryViewModel: LibraryViewModel,
    onNavigateToSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FaceplateThemeColors
    val context = LocalContext.current

    val likedSongs by libraryViewModel.likedSongs.collectAsState()
    val historySongs by libraryViewModel.historySongs.collectAsState()
    val downloads by libraryViewModel.downloads.collectAsState()
    val playlists by libraryViewModel.playlists.collectAsState()
    val downloadMap by libraryViewModel.downloadMap.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val importViewModel: com.mbox.stream.ui.library.ImportViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val duplicatesViewModel: com.mbox.stream.ui.library.SpotifyDuplicatesViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val importUiState by importViewModel.importUiState.collectAsState()
    val interruptedSession by importViewModel.interruptedSession.collectAsState()
    val pendingImportState by importViewModel.pendingImportState.collectAsState()

    var selectedFilterPill by remember { mutableStateOf("All") }
    val filterPills = listOf("All", "Online", "On this device")

    var selectedSpineId by remember { mutableStateOf("LIKED") }
    var showNewOptionSheet by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistNameInput by remember { mutableStateOf("") }

    var playlistToDelete by remember { mutableStateOf<PlaylistEntity?>(null) }
    var playlistToRename by remember { mutableStateOf<PlaylistEntity?>(null) }
    var renameInput by remember { mutableStateOf("") }

    var selectedMenuTrack by remember { mutableStateOf<SourceTrack?>(null) }

    val csvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val cleanName = getCleanFileName(context, uri)
                context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    val rows = CsvPlaylistReader.read(inputStream)
                    val deduplicated = PlaylistMatcher.deduplicate(rows)
                    importViewModel.setPendingImportState(
                        UnifiedImportState(
                            defaultName = cleanName,
                            sourceBadge = ImportSourceBadge.CSV,
                            rows = deduplicated
                        )
                    )
                }
            } catch (e: Exception) {
                Log.e("MBoxStream", "Error reading CSV file: ${e.message}", e)
                Toast.makeText(context, "Error reading CSV file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val spines = remember(playlists) {
        val list = mutableListOf(
            LibrarySpine("LIKED", SpineKind.LIKED, "LIKED SONGS"),
            LibrarySpine("DOWNLOADS", SpineKind.DOWNLOADS, "DOWNLOADS"),
            LibrarySpine("RECENTLY_PLAYED", SpineKind.RECENTLY_PLAYED, "RECENTLY PLAYED")
        )
        playlists.forEach { p ->
            list.add(LibrarySpine(p.id, SpineKind.PLAYLIST, p.name, p))
        }
        list
    }

    val activeSpine = spines.find { it.id == selectedSpineId } ?: spines.first()

    val activePlaylistSongs by remember(activeSpine.id) {
        if (activeSpine.kind == SpineKind.PLAYLIST) {
            libraryViewModel.getPlaylistSongs(activeSpine.id)
        } else {
            flowOf(emptyList())
        }
    }.collectAsState(initial = emptyList())

    val currentSpineSongs: List<SongEntity> = remember(activeSpine, likedSongs, historySongs, downloads, activePlaylistSongs) {
        when (activeSpine.kind) {
            SpineKind.LIKED -> likedSongs
            SpineKind.RECENTLY_PLAYED -> historySongs
            SpineKind.DOWNLOADS -> {
                val doneIds = downloads.filter { it.state == "DONE" }.map { it.videoId }.toSet()
                historySongs.filter { it.videoId in doneIds }
            }
            SpineKind.PLAYLIST -> activePlaylistSongs
        }
    }

    val filteredSongs = remember(currentSpineSongs, selectedFilterPill, downloadMap) {
        when (selectedFilterPill) {
            "On this device" -> currentSpineSongs.filter { downloadMap[it.videoId]?.state == "DONE" }
            else -> currentSpineSongs
        }
    }

    val firstSongArt = currentSpineSongs.firstOrNull()?.artworkUrl
    val totalDurationMs = currentSpineSongs.sumOf { it.durationMs }
    val totalDownloadedCount = currentSpineSongs.count { downloadMap[it.videoId]?.state == "DONE" }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LIBRARY",
                    fontSize = 40.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = colors.text,
                    letterSpacing = 0.5.sp
                )

                IconButton(
                    onClick = onNavigateToSearch,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.surface)
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = "Search", tint = colors.accent)
                }
            }

            // Segmented Control (Pill uses ACCENT colour)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                filterPills.forEach { pill ->
                    val isSelected = (selectedFilterPill == pill)
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedFilterPill = pill },
                        label = {
                            Text(
                                pill.uppercase(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = if (isSelected) colors.accent else colors.surface,
                            labelColor = if (isSelected) colors.inkOnAccent else colors.textSub,
                            selectedContainerColor = colors.accent,
                            selectedLabelColor = colors.inkOnAccent
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = if (isSelected) colors.accent else colors.line
                        )
                    )
                }
            }

            // Horizontal Crate of Spines
            Text(
                text = "YOUR CRATE",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textMuted,
                letterSpacing = 0.12.sp,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .padding(bottom = 16.dp)
            ) {
                items(spines) { spine ->
                    val isSelected = (spine.id == selectedSpineId)
                    CrateSpineItem(
                        title = spine.name,
                        isSelected = isSelected,
                        onClick = { selectedSpineId = spine.id }
                    )
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .width(52.dp)
                            .height(180.dp)
                            .clickable { showNewOptionSheet = true }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.Add, contentDescription = "New", tint = colors.accent)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "NEW",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.accent
                                )
                            }
                        }
                    }
                }
            }

            // Pulled-Out Record Header
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!firstSongArt.isNullOrBlank()) {
                        GlideImage(
                            model = firstSongArt,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.surfaceRaised,
                            modifier = Modifier.size(56.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = colors.textMuted)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeSpine.name.uppercase(),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${filteredSongs.size} SONGS · ${formatTotalDuration(totalDurationMs)} · $totalDownloadedCount DOWNLOADED",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (activeSpine.kind == SpineKind.PLAYLIST && activeSpine.playlistEntity != null) {
                        IconButton(onClick = {
                            playlistToRename = activeSpine.playlistEntity
                            renameInput = activeSpine.playlistEntity.name
                        }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Rename", tint = colors.textSub, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { playlistToDelete = activeSpine.playlistEntity }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = colors.textSub, modifier = Modifier.size(20.dp))
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.accent,
                        modifier = Modifier
                            .size(40.dp)
                            .clickable {
                                if (filteredSongs.isNotEmpty()) {
                                    playerController.playPlaylist(
                                        playlistId = activeSpine.id,
                                        playlistName = activeSpine.name,
                                        allTracks = filteredSongs.map { it.toSourceTrack() },
                                        startPosition = 0,
                                        shuffle = false
                                    )
                                }
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Play all", tint = colors.inkOnAccent)
                        }
                    }
                }
            }

            // Song Rows
            if (activeSpine.kind == SpineKind.DOWNLOADS && filteredSongs.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Nothing downloaded yet. Use ⋯ ▸ Download on any song.",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = colors.textMuted
                    )
                }
            } else if (filteredSongs.isNotEmpty()) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(filteredSongs) { index, song ->
                        val track = song.toSourceTrack()
                        val download = downloadMap[song.videoId]

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playerController.playPlaylist(
                                        playlistId = activeSpine.id,
                                        playlistName = activeSpine.name,
                                        allTracks = filteredSongs.map { it.toSourceTrack() },
                                        startPosition = index,
                                        shuffle = false
                                    )
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (!song.artworkUrl.isNullOrBlank()) {
                                    GlideImage(
                                        model = song.artworkUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                    )
                                } else {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = colors.surfaceRaised,
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = colors.textMuted)
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = song.title.uppercase(),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = song.artist.uppercase(),
                                        fontSize = 11.sp,
                                        color = colors.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (download != null) {
                                    when (download.state) {
                                        "DONE" -> Text("↓", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.accent, fontSize = 14.sp)
                                        "DOWNLOADING", "QUEUED" -> CircularProgressIndicator(progress = { download.progress }, modifier = Modifier.size(16.dp), color = colors.accent)
                                        "FAILED" -> Text("!", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                }

                                IconButton(onClick = { selectedMenuTrack = track }) {
                                    Icon(Icons.Rounded.MoreVert, contentDescription = "Menu", tint = colors.textSub, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No songs in this section",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = colors.textMuted
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.padding(bottom = 16.dp)
        )
    }

    // New Playlist Dialog
    if (showNewPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            title = { Text("NEW PLAYLIST", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newPlaylistNameInput,
                    onValueChange = { newPlaylistNameInput = it },
                    placeholder = { Text("Playlist name", fontFamily = FontFamily.Monospace) },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPlaylistNameInput.isNotBlank()) {
                            libraryViewModel.handleSongMenuAction(
                                action = SongMenuAction.AddToPlaylist(newPlaylistName = newPlaylistNameInput.trim()),
                                track = SourceTrack(id = "dummy", title = "dummy", artist = "dummy", durationMs = 0L, artworkUrl = null),
                                playerController = playerController
                            )
                            newPlaylistNameInput = ""
                            showNewPlaylistDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                ) {
                    Text("CREATE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.inkOnAccent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) {
                    Text("CANCEL", fontFamily = FontFamily.Monospace)
                }
            }
        )
    }

    // Delete Playlist Confirm Sheet
    if (playlistToDelete != null) {
        AlertDialog(
            onDismissRequest = { playlistToDelete = null },
            title = { Text("DELETE PLAYLIST?", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) },
            text = { Text("Delete playlist '${playlistToDelete?.name}'? Downloaded song files will stay on your device.", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        playlistToDelete?.let { libraryViewModel.deletePlaylist(it.id) }
                        playlistToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("DELETE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { playlistToDelete = null }) {
                    Text("CANCEL", fontFamily = FontFamily.Monospace)
                }
            }
        )
    }

    // Rename Playlist Dialog
    if (playlistToRename != null) {
        AlertDialog(
            onDismissRequest = { playlistToRename = null },
            title = { Text("RENAME PLAYLIST", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        playlistToRename?.let {
                            if (renameInput.isNotBlank()) {
                                libraryViewModel.renamePlaylist(it.id, renameInput.trim())
                            }
                        }
                        playlistToRename = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                ) {
                    Text("SAVE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.inkOnAccent)
                }
            },
            dismissButton = {
                TextButton(onClick = { playlistToRename = null }) {
                    Text("CANCEL", fontFamily = FontFamily.Monospace)
                }
            }
        )
    }

    var showReviewDuplicatesScreen by remember { mutableStateOf(false) }

    val duplicatesState by duplicatesViewModel.state.collectAsState()

    var initialLinkIntentText by remember { mutableStateOf<String?>(null) }

    // New Option Sheet: Choose between Blank Playlist, Import CSV, or Import Link
    if (showNewOptionSheet) {
        com.mbox.stream.ui.faceplate.components.FaceplateNewOptionDialog(
            initialLink = initialLinkIntentText,
            onCreateBlank = {
                showNewOptionSheet = false
                showNewPlaylistDialog = true
            },
            onImportCsv = {
                showNewOptionSheet = false
                csvLauncher.launch(
                    arrayOf(
                        "text/csv",
                        "text/comma-separated-values",
                        "text/plain",
                        "application/octet-stream",
                        "*/*"
                    )
                )
            },
            onImportLink = { link, status ->
                showNewOptionSheet = false
                coroutineScope.launch {
                    try {
                        if (status.type == "youtube" || status.type == "ytmusic") {
                            val result = com.mbox.stream.importing.YoutubePlaylistReader.read(link)
                            importViewModel.setPendingImportState(
                                UnifiedImportState(
                                    defaultName = result.playlistName,
                                    sourceBadge = if (status.type == "ytmusic") com.mbox.stream.ui.faceplate.components.ImportSourceBadge.YT_MUSIC else com.mbox.stream.ui.faceplate.components.ImportSourceBadge.YOUTUBE,
                                    rows = result.items
                                )
                            )
                        } else if (status.type == "spotify") {
                            val playlistId = com.mbox.stream.importing.SpotifyPlaylistReader.extractPlaylistId(link)
                            val existingSession = importViewModel.getActiveSessionForPlaylist(playlistId)
                            if (existingSession != null) {
                                importViewModel.attachToSession(existingSession)
                            } else {
                                try {
                                    val result = com.mbox.stream.importing.SpotifyPlaylistReader.read(context, link)
                                    importViewModel.setPendingImportState(
                                        UnifiedImportState(
                                            defaultName = result.playlistName,
                                            sourceBadge = com.mbox.stream.ui.faceplate.components.ImportSourceBadge.SPOTIFY,
                                            rows = result.items,
                                            groupsCount = result.groupsCount
                                        )
                                    )
                                } catch (e: Exception) {
                                    Log.w("MBoxStream", "Spotify direct fetch error: ${e.message}")
                                    Toast.makeText(context, "Spotify needs Client ID in Settings ▸ Import or export as CSV", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("MBoxStream", "Error importing link: ${e.message}", e)
                        Toast.makeText(context, e.message ?: "Error importing playlist link", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { showNewOptionSheet = false }
        )
    }

    if (interruptedSession != null) {
        val session = interruptedSession!!
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = colors.surfaceRaised,
            border = BorderStroke(1.dp, colors.accent),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Import '${session.name}' was interrupted",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.accent
                    )
                }
                Row {
                    TextButton(onClick = { importViewModel.clearInterruptedSession() }) {
                        Text("DISCARD", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = colors.textSub)
                    }
                    Button(
                        onClick = {
                            if (session.status == "READY") {
                                importViewModel.setPendingImportState(
                                    UnifiedImportState(
                                        defaultName = session.name,
                                        sourceBadge = com.mbox.stream.ui.faceplate.components.ImportSourceBadge.SPOTIFY,
                                        rows = session.rows,
                                        groupsCount = session.groupsCount
                                    )
                                )
                            } else {
                                importViewModel.startMatching(session.name, session.rows, session.groupsCount)
                            }
                            importViewModel.clearInterruptedSession()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text("RESUME", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.inkOnAccent)
                    }
                }
            }
        }
    }

    LaunchedEffect(duplicatesState.rows) {
        val current = pendingImportState
        if (duplicatesState.rows.isNotEmpty() && current != null) {
            importViewModel.setPendingImportState(current.copy(rows = duplicatesState.rows))
        }
    }

    LaunchedEffect(pendingImportState) {
        val state = pendingImportState
        if (state != null && importUiState is com.mbox.stream.ui.library.ImportUiState.Idle) {
            val needSearch = state.rows.count { it.keep && it.videoId.isBlank() && it.matchStatus.isBlank() }
            if (needSearch > 0) {
                importViewModel.startMatching(state.sourceBadge.name.lowercase(), state.rows, state.groupsCount)
            }
        }
    }

    LaunchedEffect(importUiState) {
        val state = importUiState
        if (state is com.mbox.stream.ui.library.ImportUiState.Ready) {
            val pending = pendingImportState
            if (pending != null) {
                importViewModel.setPendingImportState(pending.copy(rows = state.rows))
            }
        }
    }

    // CSV / Unified Preview Sheet
    val importState = pendingImportState
    if (importState != null) {
        val matchingProgress = when (val state = importUiState) {
            is com.mbox.stream.ui.library.ImportUiState.Matching -> com.mbox.stream.ui.faceplate.components.MatchingProgress(state.done, state.total, state.found)
            else -> null
        }

        FaceplateCsvPreviewSheet(
            importState = importState,
            matchingProgress = matchingProgress,
            onStopMatching = { importViewModel.stopMatching(importState.sourceBadge.name.lowercase()) },
            onRetryMatching = {
                val currentRows = importState.rows
                val retryableRows = currentRows.filter { it.keep && it.videoId.isBlank() && it.matchStatus != "notfound" && it.matchStatus != "unavailable" }
                if (retryableRows.isEmpty()) {
                    Toast.makeText(context, "Nothing left to retry", Toast.LENGTH_SHORT).show()
                } else {
                    importViewModel.retryMatching(importState.sourceBadge.name.lowercase())
                }
            },
            onReviewDuplicates = {
                coroutineScope.launch {
                    val dupRes = com.mbox.stream.importing.SpotifyDuplicateAnalyzer.analyze(importState.rows)
                    duplicatesViewModel.setInitialData(
                        playlistName = importState.defaultName,
                        playlistId = com.mbox.stream.importing.SpotifyPlaylistReader.extractPlaylistId(importState.rows.firstOrNull()?.sourceUrl ?: ""),
                        totalSongs = importState.rows.size,
                        groups = dupRes.groups,
                        rows = importState.rows
                    )
                    showReviewDuplicatesScreen = true
                }
            },
            onImport = { playlistName, finalRows ->
                importViewModel.setPendingImportState(null)
                importViewModel.reset()
                val mboxItems = finalRows.map { row ->
                    com.mbox.stream.csv.MboxCsvItem(
                        position = row.position,
                        title = row.title,
                        artists = row.artists.joinToString("; "),
                        album = row.album,
                        durationMs = row.durationMs ?: 0L,
                        isrc = row.isrc,
                        sourceUrl = row.sourceUrl,
                        videoId = row.videoId,
                        matchScore = row.matchScore ?: 1.0f,
                        matchStatus = row.matchStatus,
                        keep = if (row.keep) "yes" else "no",
                        versionTag = row.versionTag
                    )
                }
                val checkCount = importState.rows.count { it.matchStatus == "check" && it.keep }
                val notFoundCount = importState.rows.count { (it.matchStatus == "notfound" || it.matchStatus == "unavailable" || it.videoId.isBlank()) && it.keep }
                val importedCount = importState.rows.count { it.keep && it.videoId.isNotBlank() }
                libraryViewModel.importCsvPlaylist(
                    playlistName = playlistName,
                    items = mboxItems,
                    onSuccess = { newPlaylistId ->
                        selectedSpineId = newPlaylistId
                        Toast.makeText(
                            context,
                            "Imported $importedCount songs ($checkCount to check, $notFoundCount not found)",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
            },
            onPreviewTrack = { vid ->
                if (vid.isNotBlank()) {
                    playerController.playSourceTrack(
                        com.mediaplayer.data.model.SourceTrack(
                            id = vid,
                            title = "Preview",
                            artist = "Stream",
                            durationMs = 0L,
                            artworkUrl = null
                        ),
                        null
                    )
                }
            },
            onDismiss = { importViewModel.setPendingImportState(null) }
        )
    }

    // Song Menu Sheet
    val menuTrack = selectedMenuTrack
    if (menuTrack != null) {
        val downloadEntity = downloadMap[menuTrack.id]
        val isLiked by libraryViewModel.isLiked(menuTrack.id).collectAsState(initial = false)

        FaceplateSongMenuSheet(
            track = menuTrack,
            isLiked = isLiked,
            downloadEntity = downloadEntity,
            playlists = playlists,
            onAction = { action ->
                libraryViewModel.handleSongMenuAction(
                    action = action,
                    track = menuTrack,
                    playerController = playerController,
                    onSpaceError = { msg ->
                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                    },
                    onFailure = { msg ->
                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                    },
                    onSuccess = { msg ->
                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                )
            },
            onDismiss = { selectedMenuTrack = null }
        )
    }

    if (showReviewDuplicatesScreen) {
        ReviewDuplicatesScreen(
            viewModel = duplicatesViewModel,
            onUpdateOnSpotify = {
                // Spotify Update Flow (Part 2)
            },
            onSaveCleanCopy = {
                // Spotify Clean Copy Flow (Part 3)
            },
            onBack = { showReviewDuplicatesScreen = false }
        )
    }
}

@Composable
fun CrateSpineItem(
    title: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val colors = FaceplateThemeColors
    val elevation = if (isSelected) 8.dp else 0.dp
    val borderColor = if (isSelected) colors.accent else colors.line

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = colors.surface,
        border = BorderStroke(if (isSelected) 2.dp else 1.dp, borderColor),
        shadowElevation = elevation,
        modifier = Modifier
            .width(52.dp)
            .height(180.dp)
            .offset(y = if (isSelected) (-8).dp else 0.dp)
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 12.dp, horizontal = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                title.uppercase().take(12).forEach { char ->
                    Text(
                        text = char.toString(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) colors.accent else colors.text,
                        lineHeight = 12.sp
                    )
                }
            }
        }
    }
}

private fun formatTotalDuration(durationMs: Long): String {
    val totalSec = durationMs / 1000
    val min = totalSec / 60
    val hrs = min / 60
    val remMin = min % 60
    return if (hrs > 0) {
        if (remMin > 0) "${hrs} h ${remMin} m" else "${hrs} h"
    } else {
        "${min} m"
    }
}

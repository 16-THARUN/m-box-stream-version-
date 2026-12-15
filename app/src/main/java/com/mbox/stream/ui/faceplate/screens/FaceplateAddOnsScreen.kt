package com.mbox.stream.ui.faceplate.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mbox.stream.ui.addons.AddOnViewModel
import com.mbox.stream.ui.faceplate.theme.FaceplateThemeColors
import com.mbox.stream.util.BuildStamp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaceplateAddOnsScreen(
    viewModel: AddOnViewModel,
    selectedAccentColor: Color,
    onAccentColorSelected: (Color) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FaceplateThemeColors
    val context = LocalContext.current
    val isYouTubeEnabled by viewModel.isYouTubeEnabled.collectAsState()
    val keepPlayingRadio by viewModel.keepPlayingRadio.collectAsState()
    val maxCacheSizeMb by viewModel.maxCacheSizeMb.collectAsState()
    val downloadWifiOnly by viewModel.downloadWifiOnly.collectAsState()
    val visualizerSensitivity by viewModel.visualizerSensitivity.collectAsState()
    val volumeLevellingMode by viewModel.volumeLevellingMode.collectAsState()
    val loudnessCount by viewModel.loudnessCount.collectAsState()
    val downloads by viewModel.downloads.collectAsState()

    var showWarningDialog by remember { mutableStateOf(false) }
    var showRemoveDownloadsConfirm by remember { mutableStateOf(false) }

    val completedDownloads = downloads.filter { it.state == "DONE" }
    val totalDownloadBytes = completedDownloads.sumOf { entity ->
        val path = entity.filePath
        if (!path.isNullOrBlank()) {
            val file = java.io.File(path)
            if (file.exists()) file.length() else entity.bytes
        } else {
            entity.bytes
        }
    }
    val downloadsMb = totalDownloadBytes / (1024f * 1024f)
    val freeSpaceMb = viewModel.getFreeSpaceBytes() / (1024f * 1024f)

    val streamingCacheBytes by viewModel.streamingCacheBytes.collectAsState()
    val lyricsCount by viewModel.lyricsCount.collectAsState()
    val artworkCacheBytes by viewModel.artworkCacheBytes.collectAsState()

    fun formatBytes(bytes: Long): String {
        val mb = bytes / (1024f * 1024f)
        return if (mb >= 1.0f) String.format(java.util.Locale.US, "%.1f MB", mb) else String.format(java.util.Locale.US, "%.1f KB", (bytes / 1024f).coerceAtLeast(0f))
    }

    val cacheSizeOptions = listOf(256L, 512L, 1024L, 2048L)
    val accentOptions = listOf(
        Color(0xFFFFB000) to "GOLD",
        Color(0xFF7FD3A8) to "MINT",
        Color(0xFFF2EDE3) to "CREAM"
    )

    if (showWarningDialog) {
        AlertDialog(
            onDismissRequest = { showWarningDialog = false },
            icon = { Icon(Icons.Rounded.Warning, contentDescription = "Warning", tint = colors.accent) },
            title = { Text("ENABLE YOUTUBE MUSIC (UNOFFICIAL)?", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 14.sp) },
            text = { Text("YouTube Music is an unofficial streaming source. It is intended for personal use only.", style = MaterialTheme.typography.bodyMedium, color = colors.textSub) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setYouTubeEnabled(true)
                        showWarningDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                ) {
                    Text("TURN ON", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.inkOnAccent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWarningDialog = false }) {
                    Text("CANCEL", fontFamily = FontFamily.Monospace, color = colors.text)
                }
            }
        )
    }

    if (showRemoveDownloadsConfirm) {
        AlertDialog(
            onDismissRequest = { showRemoveDownloadsConfirm = false },
            title = { Text("REMOVE ALL DOWNLOADS?", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold) },
            text = { Text("This will delete all ${completedDownloads.size} downloaded songs from storage.", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.removeAllDownloads()
                        showRemoveDownloadsConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("REMOVE ALL", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveDownloadsConfirm = false }) {
                    Text("CANCEL", fontFamily = FontFamily.Monospace)
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 16.dp, bottom = 32.dp)
    ) {
        Text(
            text = "SETTINGS",
            fontSize = 40.sp,
            fontWeight = FontWeight.ExtraBold,
            color = colors.text,
            letterSpacing = 0.5.sp,
            modifier = Modifier.padding(bottom = 20.dp)
        )

        // Section 1: ADD-ONS & SOURCES
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
            Icon(Icons.Rounded.Extension, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("ADD-ONS & SOURCES", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
        }

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("YOUTUBE MUSIC (UNOFFICIAL)", fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.text)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Search and stream audio anonymously via NewPipeExtractor.", fontSize = 12.sp, color = colors.textMuted)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = isYouTubeEnabled,
                    onCheckedChange = { checked -> if (checked) showWarningDialog = true else viewModel.setYouTubeEnabled(false) },
                    colors = SwitchDefaults.colors(checkedThumbColor = colors.accent, checkedTrackColor = colors.accent.copy(alpha = 0.3f))
                )
            }
        }

        // Section: PLAYBACK & VOLUME
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("PLAYBACK & VOLUME", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
        }

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("VOLUME LEVELLING", fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.text)
                Spacer(modifier = Modifier.height(4.dp))
                Text("Equalize loudness across songs using ITU-R BS.1770.", fontSize = 12.sp, color = colors.textMuted)
                Spacer(modifier = Modifier.height(12.dp))

                val levellingOptions = listOf(
                    "off" to "OFF",
                    "quiet" to "QUIET (-18)",
                    "normal" to "NORMAL (-14)",
                    "loud" to "LOUD (-11)"
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    levellingOptions.forEach { (modeKey, label) ->
                        val isSelected = (volumeLevellingMode == modeKey)
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isSelected) colors.accent else colors.surfaceRaised,
                            border = BorderStroke(1.dp, if (isSelected) colors.accent else colors.line),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { viewModel.setVolumeLevellingMode(modeKey) }
                        ) {
                            Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) colors.inkOnAccent else colors.textSub
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section 2: DOWNLOADS & NETWORK
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
            Icon(Icons.Rounded.Download, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("DOWNLOADS & NETWORK", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
        }

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("DOWNLOAD ON WI-FI ONLY", fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.text)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Pause downloads when on cellular data.", fontSize = 12.sp, color = colors.textMuted)
                    }
                    Switch(
                        checked = downloadWifiOnly,
                        onCheckedChange = { viewModel.setDownloadWifiOnly(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = colors.accent, checkedTrackColor = colors.accent.copy(alpha = 0.3f))
                    )
                }

                HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("DOWNLOADS STORAGE", fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.text)
                        Text(
                            text = String.format(java.util.Locale.US, "Downloads %.1f MB · %d songs", downloadsMb, completedDownloads.size),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = colors.accent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Button(
                        onClick = { showRemoveDownloadsConfirm = true },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceRaised),
                        border = BorderStroke(1.dp, colors.line),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("REMOVE ALL", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        // Section 3: STORAGE & MEDIA CACHE
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
            Icon(Icons.Rounded.Storage, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("STORAGE & MEDIA CACHE", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
        }

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // Streaming cache row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("STREAMING CACHE", fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.text)
                        Text(
                            text = "Streaming cache · ${formatBytes(streamingCacheBytes)} of $maxCacheSizeMb MB",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = colors.accent,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Button(
                        onClick = { viewModel.clearStreamingCache() },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceRaised),
                        border = BorderStroke(1.dp, colors.line),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("CLEAR STREAMING CACHE", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.text)
                    }
                }

                HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 10.dp))

                // Lyrics cache row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("LYRICS CACHE", fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.text)
                        val songStr = if (lyricsCount == 1) "1 song" else "$lyricsCount songs"
                        Text(
                            text = "Lyrics cache · $songStr",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = colors.textMuted
                        )
                    }

                    Button(
                        onClick = { viewModel.clearLyricsCache() },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceRaised),
                        border = BorderStroke(1.dp, colors.line),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("CLEAR LYRICS CACHE", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.text)
                    }
                }

                HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 10.dp))

                // Artwork cache row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("ARTWORK CACHE", fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.text)
                        Text(
                            text = "Artwork cache · ${formatBytes(artworkCacheBytes)}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = colors.textMuted
                        )
                    }

                    Button(
                        onClick = { viewModel.clearArtworkCache() },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceRaised),
                        border = BorderStroke(1.dp, colors.line),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("CLEAR ARTWORK CACHE", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.text)
                    }
                }

                HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 10.dp))

                // Loudness data row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("LOUDNESS DATA", fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.text)
                        val songStr = if (loudnessCount == 1) "1 song" else "$loudnessCount songs"
                        Text(
                            text = "Loudness data · $songStr",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = colors.textMuted
                        )
                    }

                    Button(
                        onClick = { viewModel.clearLoudnessData() },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.surfaceRaised),
                        border = BorderStroke(1.dp, colors.line),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("CLEAR LOUDNESS DATA", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.text)
                    }
                }

                HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 12.dp))

                Column {
                    Text("VISUALIZER SENSITIVITY", fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.text)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text("Gain multiplier: ${String.format(java.util.Locale.US, "%.2f", visualizerSensitivity)}x", fontSize = 12.sp, color = colors.textMuted)
                    Spacer(modifier = Modifier.height(4.dp))
                    Slider(
                        value = visualizerSensitivity,
                        onValueChange = { viewModel.setVisualizerSensitivity(it) },
                        valueRange = 0.3f..2.5f,
                        colors = SliderDefaults.colors(thumbColor = colors.accent, activeTrackColor = colors.accent, inactiveTrackColor = colors.line),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Section 4: LOOK & ACCENT
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
            Icon(Icons.Rounded.Palette, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("LOOK & ACCENT COLOR", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
        }

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("FACEPLATE ACCENT", fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.text)
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    accentOptions.forEach { (colorOption, name) ->
                        val isSelected = (selectedAccentColor == colorOption)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.surfaceRaised,
                            border = BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) colorOption else colors.line),
                            modifier = Modifier.weight(1f).clickable { onAccentColorSelected(colorOption) }
                        ) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                                Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(colorOption))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(name, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (isSelected) colorOption else colors.textSub)
                            }
                        }
                    }
                }
            }
        }

        // Section 5: IMPORT & SPOTIFY
        val spotifyClientId by viewModel.spotifyClientId.collectAsState()

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
            Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("IMPORT & SPOTIFY", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
        }

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("SPOTIFY CLIENT ID", fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.text)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Optional. Only needed for private or collaborative Spotify playlists, or very long ones.",
                    fontSize = 11.sp,
                    color = colors.textMuted
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = spotifyClientId,
                    onValueChange = { viewModel.setSpotifyClientId(it) },
                    placeholder = { Text("Paste Spotify Client ID", fontFamily = FontFamily.Monospace, fontSize = 11.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.line,
                        focusedTextColor = colors.text,
                        unfocusedTextColor = colors.text
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        var showDataSourcesDialog by remember { mutableStateOf(false) }
        var showLicencesDialog by remember { mutableStateOf(false) }
        var showPrivacyDialog by remember { mutableStateOf(false) }

        if (showDataSourcesDialog) {
            AlertDialog(
                onDismissRequest = { showDataSourcesDialog = false },
                icon = { Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = colors.accent) },
                title = { Text("WHERE MUSIC COMES FROM", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 14.sp) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text("• YouTube / YouTube Music via NewPipeExtractor (unofficial, no account required)", style = MaterialTheme.typography.bodySmall, color = colors.text)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("• Spotify playlists read through Spotify's public web player endpoints (read-only, unofficial, may stop working)", style = MaterialTheme.typography.bodySmall, color = colors.text)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("• Lyrics from LRCLIB", style = MaterialTheme.typography.bodySmall, color = colors.text)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("• Artwork from i.ytimg.com / Spotify CDN", style = MaterialTheme.typography.bodySmall, color = colors.text)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("m-Box Stream is not affiliated with YouTube, Google or Spotify.", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showDataSourcesDialog = false }) {
                        Text("CLOSE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.accent)
                    }
                }
            )
        }

        if (showLicencesDialog) {
            AlertDialog(
                onDismissRequest = { showLicencesDialog = false },
                icon = { Icon(Icons.Rounded.Gavel, contentDescription = null, tint = colors.accent) },
                title = { Text("LICENCES & OPEN SOURCE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 14.sp) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text("• m-Box Stream (GPL-3.0)", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.text)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("• NewPipeExtractor (GPL-3.0)", style = MaterialTheme.typography.bodySmall, color = colors.textSub)
                        Text("• AndroidX & Jetpack Media3 (Apache-2.0)", style = MaterialTheme.typography.bodySmall, color = colors.textSub)
                        Text("• Kotlin & kotlinx.coroutines / serialization (Apache-2.0)", style = MaterialTheme.typography.bodySmall, color = colors.textSub)
                        Text("• Hilt & Dagger (Apache-2.0)", style = MaterialTheme.typography.bodySmall, color = colors.textSub)
                        Text("• Room Database (Apache-2.0)", style = MaterialTheme.typography.bodySmall, color = colors.textSub)
                        Text("• OkHttp (Apache-2.0)", style = MaterialTheme.typography.bodySmall, color = colors.textSub)
                        Text("• Glide (BSD / MIT / Apache-2.0)", style = MaterialTheme.typography.bodySmall, color = colors.textSub)
                        Text("• Archivo & IBM Plex Mono Fonts (OFL-1.1)", style = MaterialTheme.typography.bodySmall, color = colors.textSub)
                        Text("• Custom OpenGL Shader Visualizers (Ported)", style = MaterialTheme.typography.bodySmall, color = colors.textSub)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showLicencesDialog = false }) {
                        Text("CLOSE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.accent)
                    }
                }
            )
        }

        if (showPrivacyDialog) {
            AlertDialog(
                onDismissRequest = { showPrivacyDialog = false },
                icon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = colors.accent) },
                title = { Text("PRIVACY POLICY", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 14.sp) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text("• No accounts, no analytics, no ads.", style = MaterialTheme.typography.bodySmall, color = colors.text)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("• No data sent anywhere except media, metadata, artwork & lyrics endpoints.", style = MaterialTheme.typography.bodySmall, color = colors.text)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("• Playlists, likes, history, downloads, and loudness data stay on the phone.", style = MaterialTheme.typography.bodySmall, color = colors.text)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("• Optional Spotify Client ID is stored locally on the phone.", style = MaterialTheme.typography.bodySmall, color = colors.text)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showPrivacyDialog = false }) {
                        Text("CLOSE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.accent)
                    }
                }
            )
        }

        // Section 6: ABOUT
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("ABOUT M-BOX STREAM", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
        }

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("m-Box Stream 1.0.0", fontFamily = FontFamily.Monospace, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = colors.text)
                Spacer(modifier = Modifier.height(2.dp))
                Text("Free software under GPL-3.0", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = colors.accent)
                Spacer(modifier = Modifier.height(8.dp))

                Text("BUILD STAMP", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
                Spacer(modifier = Modifier.height(2.dp))
                Text(BuildStamp.fullStamp, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.textSub)
                Spacer(modifier = Modifier.height(10.dp))

                Text("CREDITS", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
                Spacer(modifier = Modifier.height(2.dp))
                Text("Clean-up algorithm by Tharun", fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.text)
                Spacer(modifier = Modifier.height(10.dp))

                Text("REPOSITORY", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
                Spacer(modifier = Modifier.height(2.dp))
                Text("https://github.com/mbox-stream/mbox-stream", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = colors.accent)

                HorizontalDivider(color = colors.line, modifier = Modifier.padding(vertical = 12.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { showDataSourcesDialog = true }) {
                        Text("DATA SOURCES", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                    }
                    TextButton(onClick = { showLicencesDialog = true }) {
                        Text("LICENCES", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                    }
                    TextButton(onClick = { showPrivacyDialog = true }) {
                        Text("PRIVACY", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                    }
                }
            }
        }

        if (!com.mbox.stream.BuildConfig.DJ_ENABLED) {
            Spacer(modifier = Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                Icon(Icons.Rounded.Headphones, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("PERSONAL DJ", fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("PERSONAL DJ", fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.text)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Personal DJ — coming soon", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = colors.textMuted)
                }
            }
        }
    }
}

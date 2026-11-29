package com.mbox.stream.ui.faceplate.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaplayer.data.model.SourceTrack
import com.mbox.stream.db.DownloadEntity
import com.mbox.stream.db.PlaylistEntity
import com.mbox.stream.ui.faceplate.theme.FaceplateThemeColors

sealed class SongMenuAction {
    object PlayNext : SongMenuAction()
    object AddToQueue : SongMenuAction()
    data class AddToPlaylist(val playlistId: String? = null, val newPlaylistName: String? = null) : SongMenuAction()
    object ToggleLike : SongMenuAction()
    object Download : SongMenuAction()
    object CancelDownload : SongMenuAction()
    object RemoveDownload : SongMenuAction()
    data class GoToArtist(val artistName: String) : SongMenuAction()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FaceplateSongMenuSheet(
    track: SourceTrack,
    isLiked: Boolean,
    downloadEntity: DownloadEntity?,
    playlists: List<PlaylistEntity>,
    onAction: (SongMenuAction) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = FaceplateThemeColors
    var showPlaylistSubSheet by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showNewPlaylistInput by remember { mutableStateOf(false) }

    fun handleMenuAction(action: SongMenuAction) {
        onAction(action)
        onDismiss()
    }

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
                .padding(bottom = 28.dp)
        ) {
            // Track Header
            Text(
                text = track.title.uppercase(),
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist.uppercase(),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = colors.accent,
                letterSpacing = 0.08.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 16.dp)
            )

            HorizontalDivider(color = colors.line, modifier = Modifier.padding(bottom = 12.dp))

            if (!showPlaylistSubSheet) {
                // Main Menu Options
                SongMenuItem(
                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    label = "PLAY NEXT",
                    onClick = { handleMenuAction(SongMenuAction.PlayNext) }
                )

                SongMenuItem(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    label = "ADD TO QUEUE",
                    onClick = { handleMenuAction(SongMenuAction.AddToQueue) }
                )

                SongMenuItem(
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    label = "ADD TO PLAYLIST…",
                    onClick = { showPlaylistSubSheet = true }
                )

                SongMenuItem(
                    icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    label = if (isLiked) "UNLIKE" else "LIKE",
                    iconTint = if (isLiked) colors.accent else colors.textSub,
                    onClick = { handleMenuAction(SongMenuAction.ToggleLike) }
                )

                val (downloadLabel, downloadIcon, downloadAction) = when {
                    downloadEntity?.state == "DONE" -> Triple("REMOVE DOWNLOAD", Icons.Rounded.Delete, SongMenuAction.RemoveDownload)
                    downloadEntity?.state == "DOWNLOADING" -> {
                        val progPercent = ((downloadEntity.progress) * 100).toInt()
                        Triple("Downloading $progPercent % (CANCEL)", Icons.Rounded.Close, SongMenuAction.CancelDownload)
                    }
                    downloadEntity?.state == "QUEUED" -> Triple("Downloading (CANCEL)", Icons.Rounded.Close, SongMenuAction.CancelDownload)
                    else -> Triple("DOWNLOAD", Icons.Rounded.Download, SongMenuAction.Download)
                }

                SongMenuItem(
                    icon = downloadIcon,
                    label = downloadLabel,
                    onClick = { handleMenuAction(downloadAction) }
                )

                SongMenuItem(
                    icon = Icons.Rounded.Person,
                    label = "GO TO ARTIST (${track.artist.uppercase()})",
                    onClick = { handleMenuAction(SongMenuAction.GoToArtist(track.artist)) }
                )
            } else {
                // Add to Playlist Sub-sheet
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showPlaylistSubSheet = false }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = colors.text)
                    }
                    Text(
                        text = "ADD TO PLAYLIST",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.accent,
                        letterSpacing = 0.1.sp
                    )
                }

                if (showNewPlaylistInput) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newPlaylistName,
                            onValueChange = { newPlaylistName = it },
                            placeholder = { Text("Playlist name", fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.accent,
                                unfocusedBorderColor = colors.line
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (newPlaylistName.isNotBlank()) {
                                    handleMenuAction(SongMenuAction.AddToPlaylist(newPlaylistName = newPlaylistName.trim()))
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("CREATE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.inkOnAccent)
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.surface,
                        border = BorderStroke(1.dp, colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .clickable { showNewPlaylistInput = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.accent)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "+ NEW PLAYLIST",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.accent,
                                letterSpacing = 0.1.sp
                            )
                        }
                    }
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                ) {
                    items(playlists) { playlist ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    handleMenuAction(SongMenuAction.AddToPlaylist(playlistId = playlist.id))
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.QueueMusic, contentDescription = null, tint = colors.textSub)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = playlist.name.uppercase(),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.text,
                                    letterSpacing = 0.08.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SongMenuItem(
    icon: ImageVector,
    label: String,
    iconTint: androidx.compose.ui.graphics.Color = FaceplateThemeColors.textSub,
    onClick: () -> Unit
) {
    val colors = FaceplateThemeColors
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = label,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = colors.text,
                letterSpacing = 0.08.sp
            )
        }
    }
}

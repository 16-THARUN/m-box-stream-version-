package com.mbox.stream.ui.faceplate.components

import android.content.Context
import android.util.Log
import androidx.compose.animation.*
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mbox.stream.ui.faceplate.theme.FaceplateThemeColors

private val LIST_ID_REGEX = Regex("[?&]list=([A-Za-z0-9_-]+)")
private val BARE_SPOTIFY_ID_REGEX = Regex("^[A-Za-z0-9]{22}$")

sealed class RecognizedLinkStatus {
    object None : RecognizedLinkStatus()
    data class Valid(val badgeText: String, val type: String) : RecognizedLinkStatus()
    data class Error(val message: String) : RecognizedLinkStatus()
}

fun recognizePlaylistLink(url: String): RecognizedLinkStatus {
    val u = url.trim()
    if (u.isBlank()) return RecognizedLinkStatus.None

    val listIdMatch = LIST_ID_REGEX.find(u)
    val listId = listIdMatch?.groupValues?.get(1) ?: ""

    if (listId.isNotBlank()) {
        if (listId.startsWith("RD", ignoreCase = true)) {
            return RecognizedLinkStatus.Error("This is a mix, not a saved playlist")
        }
        return if (u.contains("music.youtube.com")) {
            RecognizedLinkStatus.Valid("YT MUSIC ✓", "ytmusic")
        } else {
            RecognizedLinkStatus.Valid("YOUTUBE ✓", "youtube")
        }
    }

    if (u.contains("open.spotify.com/playlist/") || u.contains("spotify:playlist:") || (u.length == 22 && BARE_SPOTIFY_ID_REGEX.matches(u))) {
        return RecognizedLinkStatus.Valid("SPOTIFY ✓", "spotify")
    }

    return RecognizedLinkStatus.Error("Not a playlist link")
}

@Composable
fun FaceplateNewOptionDialog(
    initialLink: String? = null,
    onCreateBlank: () -> Unit,
    onImportCsv: () -> Unit,
    onImportLink: (link: String, status: RecognizedLinkStatus.Valid) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = FaceplateThemeColors
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    var linkRowExpanded by remember { mutableStateOf(!initialLink.isNullOrBlank()) }
    var linkInput by remember { mutableStateOf(initialLink ?: "") }

    var tapStartTimeMs by remember { mutableLongStateOf(0L) }

    // Clipboard prefill check on open
    LaunchedEffect(Unit) {
        var prefilled = false
        var kind = "none"

        if (!initialLink.isNullOrBlank()) {
            val status = recognizePlaylistLink(initialLink)
            if (status is RecognizedLinkStatus.Valid) {
                prefilled = true
                kind = status.type
            }
        } else {
            try {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                val clipData = clipboard?.primaryClip
                if (clipData != null && clipData.itemCount > 0) {
                    val text = clipData.getItemAt(0).text?.toString() ?: ""
                    val status = recognizePlaylistLink(text)
                    if (status is RecognizedLinkStatus.Valid) {
                        linkInput = text
                        linkRowExpanded = true
                        prefilled = true
                        kind = status.type
                    }
                }
            } catch (_: Exception) {}
        }
        Log.i("MBoxStream", "import link prefilled=$prefilled kind=$kind")
    }

    // Focus & keyboard request when expanded
    LaunchedEffect(linkRowExpanded) {
        if (linkRowExpanded) {
            focusRequester.requestFocus()
            keyboardController?.show()
            if (tapStartTimeMs > 0L) {
                val elapsed = System.currentTimeMillis() - tapStartTimeMs
                Log.i("MBoxStream", "importDialog expand ms=$elapsed")
            }
        }
    }

    val recognizedStatus = remember(linkInput) { recognizePlaylistLink(linkInput) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "NEW PLAYLIST",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = colors.text
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Row 1: CREATE BLANK PLAYLIST
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.surfaceRaised,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onCreateBlank() }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.accent)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            "CREATE BLANK PLAYLIST",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = colors.text
                        )
                    }
                }

                // Row 2: IMPORT CSV PLAYLIST
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.surfaceRaised,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onImportCsv() }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = colors.accent)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                "IMPORT CSV PLAYLIST",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = colors.text
                            )
                            Text(
                                "Spotify export or mbox-playlist file",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = colors.textMuted
                            )
                        }
                    }
                }

                // Row 3: IMPORT PLAYLIST LINK
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.surfaceRaised,
                    border = BorderStroke(1.dp, if (linkRowExpanded) colors.accent else colors.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    tapStartTimeMs = System.currentTimeMillis()
                                    linkRowExpanded = !linkRowExpanded
                                }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Link, contentDescription = null, tint = colors.accent)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "IMPORT PLAYLIST LINK",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = colors.text
                                )
                                Text(
                                    "YouTube · YouTube Music · Spotify",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = colors.textMuted
                                )
                            }
                        }

                        // Exactly ONE AnimatedVisibility with NO animateContentSize
                        AnimatedVisibility(
                            visible = linkRowExpanded,
                            enter = expandVertically(
                                tween(220, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))
                            ) + fadeIn(tween(160)),
                            exit = shrinkVertically(
                                tween(160, easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f))
                            ) + fadeOut(tween(120))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp)
                                    .padding(bottom = 14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = linkInput,
                                        onValueChange = { linkInput = it },
                                        placeholder = {
                                            Text(
                                                "Paste a playlist link",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 13.sp,
                                                color = colors.textMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        singleLine = true,
                                        maxLines = 1,
                                        textStyle = TextStyle(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 13.sp,
                                            color = colors.text
                                        ),
                                        trailingIcon = {
                                            if (linkInput.isNotEmpty()) {
                                                IconButton(
                                                    onClick = { linkInput = "" },
                                                    modifier = Modifier.size(24.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.Close,
                                                        contentDescription = "Clear",
                                                        tint = colors.textMuted,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        },
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Uri,
                                            imeAction = ImeAction.Go
                                        ),
                                        keyboardActions = KeyboardActions(
                                            onGo = {
                                                val status = recognizedStatus
                                                if (status is RecognizedLinkStatus.Valid) {
                                                    onImportLink(linkInput, status)
                                                }
                                            }
                                        ),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = colors.accent,
                                            unfocusedBorderColor = colors.line,
                                            focusedTextColor = colors.text,
                                            unfocusedTextColor = colors.text
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .focusRequester(focusRequester)
                                    )

                                    Spacer(modifier = Modifier.width(8.dp))

                                    // PASTE Button
                                    TextButton(
                                        onClick = {
                                            try {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                                val text = clipboard?.primaryClip?.getItemAt(0)?.text?.toString()
                                                if (!text.isNullOrBlank()) {
                                                    linkInput = text
                                                }
                                            } catch (_: Exception) {}
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp)
                                    ) {
                                        Text(
                                            "PASTE",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.accent
                                        )
                                    }

                                    // Go (->) Button (44 dp)
                                    IconButton(
                                        onClick = {
                                            val status = recognizedStatus
                                            if (status is RecognizedLinkStatus.Valid) {
                                                onImportLink(linkInput, status)
                                            }
                                        },
                                        enabled = (recognizedStatus is RecognizedLinkStatus.Valid),
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.ArrowForward,
                                            contentDescription = "Go",
                                            tint = if (recognizedStatus is RecognizedLinkStatus.Valid) colors.accent else colors.textMuted
                                        )
                                    }
                                }

                                // Status badge line with reserved height (20 dp) to prevent layout jumping
                                Spacer(modifier = Modifier.height(6.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(20.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    when (recognizedStatus) {
                                        is RecognizedLinkStatus.Valid -> {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = colors.accent
                                            ) {
                                                Text(
                                                    text = recognizedStatus.badgeText,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = colors.inkOnAccent,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        is RecognizedLinkStatus.Error -> {
                                            Text(
                                                text = recognizedStatus.message,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                color = colors.textMuted
                                            )
                                        }
                                        RecognizedLinkStatus.None -> {}
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.textSub)
            }
        }
    )
}

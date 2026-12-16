package com.mbox.stream.ui.faceplate.screens

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.util.Log
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import kotlin.math.abs
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.mediaplayer.data.model.NowPlayingState
import com.mediaplayer.data.model.toTimeString
import com.mediaplayer.ui.components.PillSeekBar
import com.mediaplayer.ui.components.VinylStage
import com.mediaplayer.util.DeviceState
import com.mbox.stream.lyrics.LrclibFetcher
import com.mbox.stream.lyrics.LrcParser
import com.mbox.stream.lyrics.LyricsResult
import com.mbox.stream.player.StreamPlayerController
import com.mbox.stream.ui.faceplate.components.FaceplateQueueSheet
import com.mbox.stream.ui.faceplate.components.SegmentedControl
import com.mbox.stream.ui.faceplate.components.SignalCard
import com.mbox.stream.ui.faceplate.components.StageDisplayMode
import com.mbox.stream.ui.faceplate.components.VisualizerPickerSheet
import com.mbox.stream.ui.faceplate.theme.FaceplateThemeColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking

@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun FaceplateNowPlayingScreen(
    nowPlayingState: NowPlayingState,
    playerController: StreamPlayerController,
    libraryViewModel: com.mbox.stream.ui.library.LibraryViewModel,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = nowPlayingState.currentTrack ?: return
    val colors = FaceplateThemeColors
    val context = LocalContext.current

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val screenWidthDp = configuration.screenWidthDp
    val screenHeightDp = configuration.screenHeightDp

    LaunchedEffect(isLandscape, screenWidthDp, screenHeightDp) {
        val orientStr = if (isLandscape) "landscape" else "portrait"
        Log.i("MBoxStream", "MBoxStream layout orientation=$orientStr screen=NowPlaying w=$screenWidthDp h=$screenHeightDp")
    }

    val currentQueueItem by playerController.queueManager.currentItem.collectAsState()
    val currentSourceTrack = currentQueueItem?.sourceTrack
    val videoId = currentSourceTrack?.id ?: track.uri.removePrefix("mbox://yt/")
    val isLiked by libraryViewModel.isLiked(videoId).collectAsState(initial = false)

    var stageMode by rememberSaveable { mutableStateOf(StageDisplayMode.RECORD) }
    var previousStageMode by rememberSaveable { mutableStateOf(StageDisplayMode.RECORD) }
    var selectedVisualizerId by rememberSaveable { mutableStateOf("circular_rings") }
    var showVisualizerPicker by remember { mutableStateOf(false) }
    var showSignalPathSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSongMenuSheet by remember { mutableStateOf(false) }
    var sharedLyricsResult by remember { mutableStateOf<LyricsResult?>(null) }

    val isReconnecting by playerController.isReconnecting.collectAsState()
    val infiniteTransition = rememberInfiniteTransition(label = "reconnectingPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    LaunchedEffect(videoId, track.title, track.artist) {
        val res = LrclibFetcher.fetchLyrics(
            context = context,
            videoId = videoId,
            title = track.title,
            artist = track.artist,
            album = track.album ?: "",
            durationMs = nowPlayingState.durationMs
        )
        sharedLyricsResult = res
    }

    fun toggleLyricsMode() {
        if (stageMode == StageDisplayMode.LYRICS) {
            stageMode = previousStageMode
        } else {
            previousStageMode = stageMode
            stageMode = StageDisplayMode.LYRICS
        }
    }

    DisposableEffect(stageMode, nowPlayingState.isPlaying) {
        val activity = context as? Activity
        if (stageMode == StageDisplayMode.LYRICS && nowPlayingState.isPlaying && activity != null) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        } else {
            onDispose {}
        }
    }

    var stageCenter by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var stageRadius by remember { mutableFloatStateOf(0f) }

    var hasRecordAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.RECORD_AUDIO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    var showAudioPermissionDialog by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasRecordAudioPermission = isGranted
        if (isGranted) {
            try {
                val intent = android.content.Intent(context, com.mbox.stream.service.StreamMediaSessionService::class.java).apply {
                    action = "RESTART_VISUALIZER"
                }
                context.startService(intent)
            } catch (_: Exception) {}
        }
    }

    val vinylSpin = playerController.vinylSpin

    val playing by rememberUpdatedState(nowPlayingState.isPlaying)
    LaunchedEffect(vinylSpin) {
        vinylSpin.resetFrameClock()
        while (isActive) {
            withFrameNanos { frameTimeNanos ->
                vinylSpin.update(playing, frameTimeNanos)
            }
        }
    }

    var fftEmitCount by remember { mutableIntStateOf(0) }
    val currentFft = playerController.visualizerManager.fftFlow.collectAsState().value

    LaunchedEffect(currentFft) {
        if (stageMode == StageDisplayMode.VISUAL) {
            fftEmitCount++
        }
    }

    LaunchedEffect(stageMode) {
        if (stageMode == StageDisplayMode.VISUAL) {
            playerController.audioFeatureEngine.startEngine()
            if (!hasRecordAudioPermission) {
                showAudioPermissionDialog = true
            }
        } else {
            playerController.audioFeatureEngine.stopEngine()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            playerController.audioFeatureEngine.stopEngine()
        }
    }

    var isDraggingSeek by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableLongStateOf(0L) }

    val updatedNowPlayingState by rememberUpdatedState(nowPlayingState)
    val updatedIsDraggingSeek by rememberUpdatedState(isDraggingSeek)
    val updatedDragPos by rememberUpdatedState(dragPositionMs)

    LaunchedEffect(stageMode, nowPlayingState.isPlaying) {
        if (stageMode == StageDisplayMode.RECORD && nowPlayingState.isPlaying) {
            while (isActive) {
                val state = updatedNowPlayingState
                val isDragging = updatedIsDraggingSeek
                val dragPos = updatedDragPos
                val pos = if (isDragging) dragPos else state.positionMs
                val dur = state.durationMs
                val prog = if (dur > 0) pos.toFloat() / dur.toFloat() else 0f
                val angle = com.mbox.stream.ui.faceplate.components.tonearmAngle(prog, true)
                delay(1000)
            }
        }
    }

    if (showAudioPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showAudioPermissionDialog = false },
            title = { Text("AUDIO ACCESS NEEDED", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 14.sp) },
            text = { Text("To animate the visualizer, Android needs audio permission.", style = MaterialTheme.typography.bodyMedium, color = colors.textSub) },
            confirmButton = {
                Button(
                    onClick = {
                        showAudioPermissionDialog = false
                        permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("GRANT ACCESS", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.inkOnAccent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAudioPermissionDialog = false }) {
                    Text("NOT NOW", fontFamily = FontFamily.Monospace, color = colors.text)
                }
            },
            containerColor = colors.surface,
            shape = RoundedCornerShape(12.dp)
        )
    }

    val deckState by playerController.deckState.collectAsState()
    val sleepTimerState by playerController.sleepTimerState.collectAsState()
    var showSleepTimerSheet by remember { mutableStateOf(false) }

    if (showSignalPathSheet) {
        FaceplateSignalPathSheet(
            nowPlayingState = nowPlayingState,
            deckState = deckState,
            onResetEq = { playerController.setEqEnabled(false) },
            onResetLevelling = { playerController.setVolumeLevellingMode("off") },
            onResetDeck = {
                playerController.setRpm(33)
                playerController.setPitchPct(0f)
            },
            onDismiss = { showSignalPathSheet = false }
        )
    }

    if (showSleepTimerSheet) {
        com.mbox.stream.ui.faceplate.components.FaceplateSleepTimerSheet(
            sleepTimerState = sleepTimerState,
            onSetMinutes = { playerController.sleepTimerManager.setTimerMinutes(it) },
            onSetEndOfSong = { playerController.sleepTimerManager.setEndOfSong() },
            onCancelTimer = { playerController.sleepTimerManager.cancel() },
            onDismiss = { showSleepTimerSheet = false }
        )
    }

    if (showVisualizerPicker) {
        VisualizerPickerSheet(
            selectedModeId = selectedVisualizerId,
            onModeSelected = { id ->
                selectedVisualizerId = id
                val coreModeId = when (id) {
                    "hexagonal_grid" -> "hex_grid"
                    "aurora_borealis" -> "circular_rings"
                    "anamorphic_flare" -> "orbiting_stardust"
                    "analog_glitch" -> "digital_bars"
                    "volumetric_particles" -> "particle_swarms"
                    "ambient_cover" -> "liquid_spline"
                    else -> id
                }
                playerController.setVisualizerMode(coreModeId)
            },
            onDismiss = { showVisualizerPicker = false }
        )
    }

    val displayPos = if (isDraggingSeek) dragPositionMs else nowPlayingState.positionMs
    val progress = if (nowPlayingState.durationMs > 0) {
        (displayPos.toFloat() / nowPlayingState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    if (isLandscape) {
        // LANDSCAPE LAYOUT
        Row(
            modifier = modifier
                .fillMaxSize()
                .background(colors.ground)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // LEFT HALF: BoxWithConstraints with floating chevron & full height stage
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clipToBounds()
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { toggleLyricsMode() })
                    },
                contentAlignment = Alignment.Center
            ) {
                val density = LocalDensity.current
                val stageDim = min(maxWidth, maxHeight)
                val stageDimPx = with(density) { stageDim.toPx() }
                val rPx = stageDimPx * 0.42f
                LaunchedEffect(stageDim) {
                    Log.i("MBoxStream", "MBoxStream stage size=${stageDimPx.toInt()} R=${rPx.toInt()} orientation=landscape")
                }

                Crossfade(targetState = stageMode, animationSpec = tween(200), label = "LandscapeStage") { mode ->
                    when (mode) {
                        StageDisplayMode.RECORD -> {
                            com.mbox.stream.ui.faceplate.components.Turntable(
                                isPlaying = nowPlayingState.isPlaying,
                                progress = progress,
                                imageUri = track.albumArtUri,
                                angle = { vinylSpin.angle },
                                accentColor = colors.accent,
                                nowPlayingState = nowPlayingState,
                                playerController = playerController,
                                onSeekTo = { playerController.seekTo(it) },
                                modifier = Modifier.size(stageDim)
                            )
                        }
                        StageDisplayMode.VISUAL -> {
                            com.mbox.stream.visualizer.lab.LabVisualizerStage(
                                selectedStyleId = selectedVisualizerId,
                                playerController = playerController,
                                accentColor = colors.accent,
                                imageUri = track.albumArtUri,
                                stageDim = stageDim,
                                vinylSpin = vinylSpin,
                                modifier = Modifier.size(stageDim)
                            )
                        }
                        StageDisplayMode.COVER -> {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier.size(stageDim)
                            ) {
                                if (!track.albumArtUri.isNullOrBlank()) {
                                    GlideImage(model = track.albumArtUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Box(modifier = Modifier.fillMaxSize().background(colors.surface), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(64.dp))
                                    }
                                }
                            }
                        }
                        StageDisplayMode.LYRICS -> {
                            val lyrics = sharedLyricsResult
                            val parsedLines = remember(lyrics?.syncedLyrics) { LrcParser.parse(lyrics?.syncedLyrics) }
                            val activeIndex = remember(parsedLines, nowPlayingState.positionMs) {
                                if (parsedLines.isNotEmpty()) parsedLines.indexOfLast { it.timeMs <= nowPlayingState.positionMs }.coerceAtLeast(0) else -1
                            }

                            val listState = rememberLazyListState()
                            LaunchedEffect(activeIndex) {
                                if (activeIndex >= 0) listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
                            }

                            Box(
                                modifier = Modifier
                                    .size(stageDim)
                                    .graphicsLayer { alpha = 0.99f }
                                    .drawWithContent {
                                        drawContent()
                                        drawRect(
                                            brush = Brush.verticalGradient(
                                                0.0f to Color.Transparent,
                                                0.15f to Color.Black,
                                                0.85f to Color.Black,
                                                1.0f to Color.Transparent
                                            ),
                                            blendMode = BlendMode.DstIn
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        if (lyrics == null) {
                                            CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(24.dp))
                                        } else if (parsedLines.isNotEmpty()) {
                                            LazyColumn(state = listState, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                itemsIndexed(parsedLines) { idx, lrcLine ->
                                                    val isCurrent = (idx == activeIndex)
                                                    Text(
                                                        text = lrcLine.text,
                                                        fontFamily = com.mbox.stream.ui.faceplate.theme.ArchivoFontFamily,
                                                        fontSize = if (isCurrent) 22.sp else 16.sp,
                                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (isCurrent) colors.accent else colors.textMuted.copy(alpha = 0.45f),
                                                        textAlign = TextAlign.Center
                                                    )
                                                }
                                            }
                                        } else if (!lyrics.plainLyrics.isNullOrBlank()) {
                                            Column(
                                                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Text(
                                                    text = lyrics.plainLyrics,
                                                    fontFamily = com.mbox.stream.ui.faceplate.theme.ArchivoFontFamily,
                                                    fontSize = 15.sp,
                                                    color = colors.text,
                                                    textAlign = TextAlign.Center,
                                                    lineHeight = 22.sp
                                                )
                                            }
                                        } else {
                                            Text("No lyrics for this song", fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = colors.textMuted, textAlign = TextAlign.Center)
                                        }
                                    }
                                    Text("LRCLIB", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.textMuted.copy(alpha = 0.40f))
                                }
                            }
                        }
                    }
                }

                IconButton(
                    onClick = onCollapse,
                    modifier = Modifier.align(Alignment.TopStart)
                ) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Collapse", tint = colors.text, modifier = Modifier.size(32.dp))
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            // RIGHT HALF: Info + Pill Seek Bar + Controls
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                // Header row: PLAYING FROM + Icons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "PLAYING FROM ${nowPlayingState.playingFromName.ifBlank { "YOUTUBE MUSIC" }.uppercase()}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.accent
                    )

                    Row {
                        IconButton(onClick = { showVisualizerPicker = true }) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = "Visualizer", tint = colors.textSub, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { showSignalPathSheet = true }) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = "Signal Path", tint = colors.textSub, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { showQueueSheet = true }) {
                            Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = "Queue", tint = colors.textSub, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                SegmentedControl(
                    selectedMode = stageMode,
                    onModeSelected = { stageMode = it },
                    onLongClickVisual = { showVisualizerPicker = true },
                    modifier = Modifier.fillMaxWidth()
                )

                // Title + Artist Block
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title.uppercase(),
                            fontFamily = com.mbox.stream.ui.faceplate.theme.ArchivoFontFamily,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.artist.uppercase(),
                            fontFamily = com.mbox.stream.ui.faceplate.theme.ArchivoFontFamily,
                            fontSize = 13.sp,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (stageMode == StageDisplayMode.LYRICS) colors.accent else colors.surface,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clickable { toggleLyricsMode() }
                    ) {
                        Text(
                            text = "LYRICS",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (stageMode == StageDisplayMode.LYRICS) colors.inkOnAccent else colors.textSub,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }

                // Wide Pill Seek Bar
                com.mbox.stream.ui.faceplate.components.FaceplateSeekBar(
                    currentPositionMs = displayPos,
                    totalDurationMs = nowPlayingState.durationMs,
                    accentColor = colors.accent,
                    onSeek = { playerController.seekTo(it) },
                    onDraggingChange = { dragging, targetMs ->
                        isDraggingSeek = dragging
                        if (dragging) {
                            dragPositionMs = targetMs
                            playerController.playScratchSound()
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (isReconnecting) {
                    Text(
                        text = "RECONNECTING…",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.accent.copy(alpha = pulseAlpha),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                val streamController = playerController as? StreamPlayerController
                val deckState by streamController?.deckState?.collectAsState() ?: remember { mutableStateOf(com.mbox.stream.player.DeckState()) }

                val deckSuffix = buildString {
                    if (deckState.rpm == 45) append(" · 45 RPM")
                    if (abs(deckState.pitchPct) > 0.05f) {
                        append(String.format(java.util.Locale.US, " · %+.1f %%", deckState.pitchPct))
                    }
                }

                // Single-Line Signal Path Pill
                val pillText = listOfNotNull(
                    nowPlayingState.signalPath?.sourceInfo ?: "OPUS · 160 kbps · 48 kHz",
                    nowPlayingState.signalPath?.decoder
                ).joinToString(" · ") + deckSuffix

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceRaised,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showSignalPathSheet = true }
                ) {
                    Text(
                        text = pillText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.accent,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 12.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Transport Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { playerController.setShuffleModeEnabled(!nowPlayingState.shuffleOn) }) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", tint = if (nowPlayingState.shuffleOn) colors.accent else colors.textMuted)
                    }
                    IconButton(onClick = { playerController.previous() }) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = colors.text, modifier = Modifier.size(32.dp))
                    }
                    Surface(
                        shape = CircleShape,
                        color = colors.accent,
                        modifier = Modifier
                            .size(64.dp)
                            .clickable { playerController.togglePlayPause() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(if (nowPlayingState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "Play/Pause", tint = colors.inkOnAccent, modifier = Modifier.size(36.dp))
                        }
                    }
                    IconButton(onClick = { playerController.next() }) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = colors.text, modifier = Modifier.size(32.dp))
                    }
                    IconButton(onClick = {
                        if (currentSourceTrack != null) libraryViewModel.toggleLike(currentSourceTrack)
                        else if (videoId.isNotBlank()) libraryViewModel.toggleLike(videoId)
                    }) {
                        Icon(if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, contentDescription = "Like", tint = if (isLiked) colors.accent else colors.textSub)
                    }
                }
            }
        }
    } else {
        // PORTRAIT LAYOUT
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(colors.ground)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Collapse", tint = colors.text, modifier = Modifier.size(32.dp))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("PLAYING FROM", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.textMuted)
                    Text(nowPlayingState.playingFromName.ifBlank { "YOUTUBE MUSIC" }.uppercase(), fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                }
                IconButton(onClick = { showSongMenuSheet = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Song Menu", tint = colors.textSub, modifier = Modifier.size(24.dp))
                }
            }

            SegmentedControl(
                selectedMode = stageMode,
                onModeSelected = { stageMode = it },
                onLongClickVisual = { showVisualizerPicker = true },
                modifier = Modifier.fillMaxWidth(0.85f).padding(bottom = 12.dp).zIndex(10f)
            )

            // Stage Area Box
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .pointerInput(Unit) { detectTapGestures(onDoubleTap = { toggleLyricsMode() }) },
                contentAlignment = Alignment.Center
            ) {
                val density = LocalDensity.current
                val maxStageWidth = maxWidth * 0.85f
                val stageDim = min(maxStageWidth, maxHeight)
                val stageRadius = stageDim * 0.42f
                val stageDimPx = with(density) { stageDim.toPx() }
                val rPx = with(density) { stageRadius.toPx() }

                LaunchedEffect(stageDim) {
                    Log.i("MBoxStream", "MBoxStream stage size=${stageDimPx.toInt()} R=${rPx.toInt()} orientation=portrait")
                }

                Crossfade(targetState = stageMode, animationSpec = tween(200), label = "StageCrossfade") { mode ->
                    when (mode) {
                        StageDisplayMode.RECORD -> {
                            com.mbox.stream.ui.faceplate.components.Turntable(
                                isPlaying = nowPlayingState.isPlaying,
                                progress = progress,
                                imageUri = track.albumArtUri,
                                angle = { vinylSpin.angle },
                                accentColor = colors.accent,
                                nowPlayingState = nowPlayingState,
                                playerController = playerController,
                                onSeekTo = { playerController.seekTo(it) },
                                modifier = Modifier.size(stageDim)
                            )
                        }
                        StageDisplayMode.VISUAL -> {
                            com.mbox.stream.visualizer.lab.LabVisualizerStage(
                                selectedStyleId = selectedVisualizerId,
                                playerController = playerController,
                                accentColor = colors.accent,
                                imageUri = track.albumArtUri,
                                stageDim = stageDim,
                                vinylSpin = vinylSpin,
                                modifier = Modifier.size(stageDim)
                            )
                        }
                        StageDisplayMode.COVER -> {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier.size(stageDim * 0.70f).shadow(18.dp)
                            ) {
                                if (!track.albumArtUri.isNullOrBlank()) {
                                    GlideImage(model = track.albumArtUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Box(modifier = Modifier.fillMaxSize().background(colors.surface), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(64.dp))
                                    }
                                }
                            }
                        }
                        StageDisplayMode.LYRICS -> {
                            val lyrics = sharedLyricsResult
                            val parsedLines = remember(lyrics?.syncedLyrics) { LrcParser.parse(lyrics?.syncedLyrics) }
                            val activeIndex = remember(parsedLines, nowPlayingState.positionMs) {
                                if (parsedLines.isNotEmpty()) parsedLines.indexOfLast { it.timeMs <= nowPlayingState.positionMs }.coerceAtLeast(0) else -1
                            }

                            val listState = rememberLazyListState()
                            LaunchedEffect(activeIndex) {
                                if (activeIndex >= 0) listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
                            }

                            Box(
                                modifier = Modifier
                                    .size(stageDim)
                                    .graphicsLayer { alpha = 0.99f }
                                    .drawWithContent {
                                        drawContent()
                                        drawRect(
                                            brush = Brush.verticalGradient(
                                                0.0f to Color.Transparent,
                                                0.15f to Color.Black,
                                                0.85f to Color.Black,
                                                1.0f to Color.Transparent
                                            ),
                                            blendMode = BlendMode.DstIn
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        if (lyrics == null) {
                                            CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(24.dp))
                                        } else if (parsedLines.isNotEmpty()) {
                                            LazyColumn(state = listState, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                itemsIndexed(parsedLines) { idx, lrcLine ->
                                                    val isCurrent = (idx == activeIndex)
                                                    Text(
                                                        text = lrcLine.text,
                                                        fontFamily = com.mbox.stream.ui.faceplate.theme.ArchivoFontFamily,
                                                        fontSize = if (isCurrent) 22.sp else 16.sp,
                                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (isCurrent) colors.accent else colors.textMuted.copy(alpha = 0.45f),
                                                        textAlign = TextAlign.Center
                                                    )
                                                }
                                            }
                                        } else {
                                            Text("No lyrics for this song", fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = colors.textMuted)
                                        }
                                    }
                                    Text("LRCLIB", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.textMuted.copy(alpha = 0.40f))
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Title & Time
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(track.title.uppercase(), fontFamily = com.mbox.stream.ui.faceplate.theme.ArchivoFontFamily, fontSize = if (track.title.length > 20) 22.sp else 28.sp, fontWeight = FontWeight.ExtraBold, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(
                    text = if (isReconnecting) "RECONNECTING…" else "${nowPlayingState.positionMs.toTimeString()} / ${nowPlayingState.durationMs.toTimeString()}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.accent.copy(alpha = if (isReconnecting) pulseAlpha else 1.0f)
                )
            }

            Text(track.artist, fontFamily = com.mbox.stream.ui.faceplate.theme.ArchivoFontFamily, fontSize = 14.sp, color = colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp))

            com.mbox.stream.ui.faceplate.components.FaceplateSeekBar(
                currentPositionMs = displayPos,
                totalDurationMs = nowPlayingState.durationMs,
                accentColor = colors.accent,
                onSeek = { playerController.seekTo(it) },
                onDraggingChange = { dragging, targetMs ->
                    isDraggingSeek = dragging
                    if (dragging) {
                        dragPositionMs = targetMs
                        playerController.playScratchSound()
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            )

            SignalCard(nowPlayingState = nowPlayingState, onOpenSignalPath = { showSignalPathSheet = true }, modifier = Modifier.padding(bottom = 12.dp))

            // Controls Row
            Row(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    if (currentSourceTrack != null) libraryViewModel.toggleLike(currentSourceTrack)
                    else if (videoId.isNotBlank()) libraryViewModel.toggleLike(videoId)
                }) {
                    Icon(if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, contentDescription = "Like", tint = if (isLiked) colors.accent else colors.textSub)
                }
                IconButton(onClick = { playerController.previous() }) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = colors.text, modifier = Modifier.size(32.dp))
                }
                Surface(shape = RoundedCornerShape(14.dp), color = colors.accent, modifier = Modifier.size(width = 72.dp, height = 64.dp).clickable { playerController.togglePlayPause() }) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(if (nowPlayingState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "Play/Pause", tint = colors.inkOnAccent, modifier = Modifier.size(36.dp))
                    }
                }
                IconButton(onClick = { playerController.next() }) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = colors.text, modifier = Modifier.size(32.dp))
                }
                IconButton(onClick = { showQueueSheet = true }) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = "Queue", tint = colors.textSub, modifier = Modifier.size(24.dp))
                }
            }

            // Small Lyrics Card below controls
            if (stageMode != StageDisplayMode.LYRICS && sharedLyricsResult != null) {
                val lyrics = sharedLyricsResult
                val parsedLines = remember(lyrics?.syncedLyrics) { LrcParser.parse(lyrics?.syncedLyrics) }
                val activeIndex = if (parsedLines.isNotEmpty()) parsedLines.indexOfLast { it.timeMs <= nowPlayingState.positionMs }.coerceAtLeast(0) else 0
                val currentLine = parsedLines.getOrNull(activeIndex)?.text ?: lyrics?.plainLyrics?.lines()?.firstOrNull() ?: ""

                if (currentLine.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.accent.copy(alpha = 0.15f),
                        border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clickable { toggleLyricsMode() }
                    ) {
                        Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("LYRICS ↗", fontFamily = FontFamily.Monospace, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                                Text(currentLine, fontFamily = com.mbox.stream.ui.faceplate.theme.ArchivoFontFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    // Sheets
    if (showQueueSheet) {
        FaceplateQueueSheet(
            queueManager = playerController.queueManager,
            playlistId = playerController.currentPlaylistId,
            playlistName = playerController.currentPlaylistName,
            playlistTracks = playerController.currentPlaylistTracks,
            onJumpToTrack = { idx -> playerController.skipToQueueItem(idx) },
            onDismiss = { showQueueSheet = false }
        )
    }

    if (showSongMenuSheet) {
        val menuTrack = currentSourceTrack ?: com.mediaplayer.data.model.SourceTrack(
            id = videoId,
            title = track.title,
            artist = track.artist,
            durationMs = nowPlayingState.durationMs,
            artworkUrl = track.albumArtUri
        )
        val downloadEntity = runBlocking { playerController.libraryRepository.getDownload(videoId) }
        val playlists by libraryViewModel.playlists.collectAsState(initial = emptyList())

        com.mbox.stream.ui.faceplate.components.FaceplateSongMenuSheet(
            track = menuTrack,
            isLiked = isLiked,
            downloadEntity = downloadEntity,
            playlists = playlists,
            onAction = { action ->
                libraryViewModel.handleSongMenuAction(
                    action = action,
                    track = menuTrack,
                    playerController = playerController,
                    onSpaceError = { },
                    onFailure = { },
                    onSuccess = { }
                )
            },
            onDismiss = { showSongMenuSheet = false }
        )
    }
}

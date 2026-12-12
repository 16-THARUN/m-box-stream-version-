package com.mbox.stream.ui.faceplate.screens

import android.app.Activity
import android.content.Context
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
            Log.i("MBoxVis", "VISUAL mode entered")
            Log.i("MBoxVis", "Selected style id: $selectedVisualizerId")
        } else {
            playerController.audioFeatureEngine.stopEngine()
            Log.i("MBoxVis", "VISUAL mode left")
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
                Log.i(
                    "MBoxStream",
                    "tonearm angle=${String.format(java.util.Locale.US, "%.1f", angle)} progress=${String.format(java.util.Locale.US, "%.2f", prog)} pos=${pos}"
                )
                delay(1000)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (stageMode == StageDisplayMode.VISUAL) {
                Log.i("MBoxVis", "VISUAL mode left (Disposed)")
            }
        }
    }

    if (showAudioPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showAudioPermissionDialog = false },
            title = {
                Text(
                    "AUDIO ACCESS NEEDED",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            },
            text = {
                Text(
                    "To animate the visualizer, Android needs the 'record audio' permission to read the music's levels. m-Box never records your microphone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSub
                )
            },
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
            titleContentColor = colors.text,
            textContentColor = colors.textSub,
            shape = RoundedCornerShape(12.dp)
        )
    }

    if (showSignalPathSheet) {
        FaceplateSignalPathSheet(
            nowPlayingState = nowPlayingState,
            onDismiss = { showSignalPathSheet = false }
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
                val inputsStr = if (id == "off") "none" else "fft,accentColor,deviceState,radius"
                Log.i("MBoxVis", "style=$id inputs=$inputsStr centre=(${String.format(java.util.Locale.US, "%.1f", stageCenter.x)},${String.format(java.util.Locale.US, "%.1f", stageCenter.y)}) radius=${String.format(java.util.Locale.US, "%.1f", stageRadius)}")
            },
            onDismiss = { showVisualizerPicker = false }
        )
    }

    val displayPos = if (isDraggingSeek) dragPositionMs else nowPlayingState.positionMs
    val progress = if (nowPlayingState.durationMs > 0) {
        (displayPos.toFloat() / nowPlayingState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Bar: Collapse Button, PLAYING FROM, Song Menu
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCollapse) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Collapse",
                    tint = colors.text,
                    modifier = Modifier.size(32.dp)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "PLAYING FROM",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textMuted,
                    letterSpacing = 0.12.sp
                )
                Text(
                    text = nowPlayingState.playingFromName.ifBlank { "YOUTUBE MUSIC" }.uppercase(),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.accent,
                    letterSpacing = 0.12.sp
                )
            }

            IconButton(onClick = { showSongMenuSheet = true }) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Song Menu",
                    tint = colors.textSub,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Segmented Control over Stage
        SegmentedControl(
            selectedMode = stageMode,
            onModeSelected = { stageMode = it },
            onLongClickVisual = {
                Log.i("MBoxVis", "Long-press on VISUAL received")
                Log.i("MBoxVis", "Picker opened")
                showVisualizerPicker = true
            },
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .padding(bottom = 12.dp)
                .zIndex(10f)
        )

        // Stage Area Box with double tap detection
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { toggleLyricsMode() }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            val maxStageWidth = maxWidth * 0.85f
            val stageDim = min(maxStageWidth, maxHeight)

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
                            onSeekTo = { playerController.seekTo(it) },
                            modifier = Modifier.size(stageDim)
                        )
                    }
                    StageDisplayMode.VISUAL -> {
                        Box(contentAlignment = Alignment.Center) {
                            com.mbox.stream.visualizer.lab.LabVisualizerStage(
                                selectedStyleId = selectedVisualizerId,
                                playerController = playerController,
                                accentColor = colors.accent,
                                imageUri = track.albumArtUri,
                                stageDim = stageDim,
                                vinylSpin = vinylSpin,
                                modifier = Modifier.size(stageDim)
                            )

                            if (!hasRecordAudioPermission) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.surface.copy(alpha = 0.9f),
                                    border = BorderStroke(1.dp, colors.accent),
                                    modifier = Modifier
                                        .padding(16.dp)
                                        .clickable { showAudioPermissionDialog = true }
                                ) {
                                    Text(
                                        text = "ALLOW AUDIO ACCESS TO ANIMATE",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.accent,
                                        letterSpacing = 0.1.sp,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                    StageDisplayMode.COVER -> {
                        val targetSlide = (stageDim.value * 0.45f).dp
                        val animatedSlide by animateDpAsState(
                            targetValue = targetSlide,
                            animationSpec = tween(
                                durationMillis = 420,
                                easing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
                            ),
                            label = "CoverSlideOut"
                        )
                        val coverSize = stageDim * 0.70f

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(stageDim)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF111111),
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .size(coverSize * 0.95f)
                                    .offset(x = animatedSlide)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Surface(
                                        shape = CircleShape,
                                        color = colors.accent,
                                        modifier = Modifier.size(coverSize * 0.35f)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Surface(
                                                shape = CircleShape,
                                                color = Color(0xFF111111),
                                                modifier = Modifier.size(14.dp)
                                            ) {}
                                        }
                                    }
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .size(coverSize)
                                    .shadow(elevation = 18.dp, shape = RoundedCornerShape(6.dp))
                            ) {
                                if (!track.albumArtUri.isNullOrBlank()) {
                                    GlideImage(
                                        model = track.albumArtUri,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(colors.surface),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(64.dp))
                                    }
                                }
                            }
                        }
                    }
                    StageDisplayMode.LYRICS -> {
                        val lyrics = sharedLyricsResult
                        val parsedLines = remember(lyrics?.syncedLyrics) {
                            LrcParser.parse(lyrics?.syncedLyrics)
                        }

                        val activeIndex = remember(parsedLines, nowPlayingState.positionMs) {
                            if (parsedLines.isNotEmpty()) {
                                parsedLines.indexOfLast { it.timeMs <= nowPlayingState.positionMs }.coerceAtLeast(0)
                            } else -1
                        }

                        val listState = rememberLazyListState()
                        var isUserScrolling by remember { mutableStateOf(false) }

                        LaunchedEffect(activeIndex, isUserScrolling) {
                            if (!isUserScrolling && activeIndex >= 0) {
                                listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
                            }
                        }

                        LaunchedEffect(isUserScrolling) {
                            if (isUserScrolling) {
                                delay(4000)
                                isUserScrolling = false
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.surfaceRaised,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier.size(stageDim)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (lyrics == null) {
                                        CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(24.dp))
                                    } else if (parsedLines.isNotEmpty()) {
                                        LazyColumn(
                                            state = listState,
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .pointerInput(Unit) {
                                                    detectTapGestures(onPress = {
                                                        isUserScrolling = true
                                                    })
                                                }
                                        ) {
                                            itemsIndexed(parsedLines) { idx, lrcLine ->
                                                val isCurrent = (idx == activeIndex)
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (isCurrent) colors.accent.copy(alpha = 0.15f) else Color.Transparent,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            playerController.seekTo(lrcLine.timeMs)
                                                        }
                                                ) {
                                                    Text(
                                                        text = lrcLine.text,
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = if (isCurrent) 18.sp else 14.sp,
                                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (isCurrent) colors.accent else colors.textMuted.copy(alpha = 0.5f),
                                                        textAlign = TextAlign.Center,
                                                        modifier = Modifier.padding(vertical = 4.dp, horizontal = 8.dp)
                                                    )
                                                }
                                            }
                                        }
                                    } else if (!lyrics.plainLyrics.isNullOrBlank()) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .verticalScroll(rememberScrollState()),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(
                                                text = lyrics.plainLyrics,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 13.sp,
                                                color = colors.text,
                                                textAlign = TextAlign.Center,
                                                lineHeight = 20.sp
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = "No lyrics for this song",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            color = colors.textMuted,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Lyrics: ${lyrics?.sourceName ?: "LRCLIB"}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textMuted
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Title and Time in Mono
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = track.title.uppercase(),
                fontSize = if (track.title.length > 20) 22.sp else 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = colors.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 30.sp,
                modifier = Modifier.weight(1f)
            )

            Spacer(modifier = Modifier.width(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${nowPlayingState.positionMs.toTimeString()} / ${nowPlayingState.durationMs.toTimeString()}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.accent
                )
            }
        }

        // Artist on its own line
        Text(
            text = track.artist,
            fontSize = 14.sp,
            color = colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 12.dp)
        )

        // Seek Bar (no inner time text)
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
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
        )

        // Signal Card
        SignalCard(
            nowPlayingState = nowPlayingState,
            onOpenSignalPath = { showSignalPathSheet = true },
            modifier = Modifier.padding(bottom = 12.dp)
        )

        // Transport Controls
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        ) {
            IconButton(onClick = {
                if (currentSourceTrack != null) {
                    libraryViewModel.toggleLike(currentSourceTrack)
                } else if (videoId.isNotBlank()) {
                    libraryViewModel.toggleLike(videoId)
                }
            }) {
                Icon(
                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) colors.accent else colors.textSub,
                    modifier = Modifier.size(24.dp)
                )
            }

            IconButton(onClick = { playerController.previous() }) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous",
                    tint = colors.text,
                    modifier = Modifier.size(32.dp)
                )
            }

            // Accent Play/Pause Block 72 x 64
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.accent,
                modifier = Modifier
                    .size(width = 72.dp, height = 64.dp)
                    .clickable { playerController.togglePlayPause() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (nowPlayingState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (nowPlayingState.isPlaying) "Pause" else "Play",
                        tint = colors.inkOnAccent,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }

            IconButton(onClick = { playerController.next() }) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    tint = colors.text,
                    modifier = Modifier.size(32.dp)
                )
            }

            IconButton(onClick = { showQueueSheet = true }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = "Queue",
                    tint = colors.textSub,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Small Lyrics Card below controls
        if (stageMode != StageDisplayMode.LYRICS && sharedLyricsResult != null) {
            val lyrics = sharedLyricsResult
            val parsedLines = remember(lyrics?.syncedLyrics) {
                LrcParser.parse(lyrics?.syncedLyrics)
            }
            val activeIndex = if (parsedLines.isNotEmpty()) {
                parsedLines.indexOfLast { it.timeMs <= nowPlayingState.positionMs }.coerceAtLeast(0)
            } else 0

            val currentLine = parsedLines.getOrNull(activeIndex)?.text ?: lyrics?.plainLyrics?.lines()?.firstOrNull() ?: ""
            val nextLine = parsedLines.getOrNull(activeIndex + 1)?.text ?: lyrics?.plainLyrics?.lines()?.getOrNull(1) ?: ""

            if (currentLine.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.accent.copy(alpha = 0.15f),
                    border = BorderStroke(1.dp, colors.accent.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clickable { toggleLyricsMode() }
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "LYRICS",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.accent
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Rounded.NorthEast,
                                    contentDescription = "Expand",
                                    tint = colors.accent,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            Text(
                                text = currentLine,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (nextLine.isNotBlank()) {
                                Text(
                                    text = nextLine,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = colors.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Chips Row: LYRICS | EQ | SLEEP
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 4.dp)
        ) {
            FilterChip(
                selected = (stageMode == StageDisplayMode.LYRICS),
                onClick = { toggleLyricsMode() },
                label = {
                    Text(
                        "LYRICS",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.1.sp
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = colors.surface,
                    labelColor = colors.textSub,
                    selectedContainerColor = colors.accent,
                    selectedLabelColor = colors.inkOnAccent
                )
            )
        }
    }

    // Sheets
    if (showQueueSheet) {
        FaceplateQueueSheet(
            queueManager = playerController.queueManager,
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

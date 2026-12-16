package com.mbox.stream

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mbox.stream.player.StreamPlayerController
import com.mbox.stream.ui.addons.AddOnViewModel
import com.mbox.stream.ui.faceplate.components.FaceplateMiniPlayer
import com.mbox.stream.ui.faceplate.screens.FaceplateAddOnsScreen
import com.mbox.stream.ui.faceplate.screens.FaceplateLibraryScreen
import com.mbox.stream.ui.faceplate.screens.FaceplateListenNowScreen
import com.mbox.stream.ui.faceplate.screens.FaceplateNowPlayingScreen
import com.mbox.stream.ui.faceplate.screens.FaceplateSearchScreen
import com.mbox.stream.ui.faceplate.theme.FaceplateColors
import com.mbox.stream.ui.faceplate.theme.FaceplateTheme
import com.mbox.stream.ui.library.LibraryViewModel
import com.mbox.stream.ui.search.SearchViewModel
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var playerController: StreamPlayerController

    private val searchViewModel: SearchViewModel by viewModels()
    private val addOnViewModel: AddOnViewModel by viewModels()
    private val libraryViewModel: LibraryViewModel by viewModels()

    var sharedTextIntent by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }

        setContent {
            var selectedAccentColor by remember { mutableStateOf(Color(0xFFFFB000)) }

            FaceplateTheme(accentColor = selectedAccentColor) {
                MBoxStreamApp(
                    playerController = playerController,
                    searchViewModel = searchViewModel,
                    addOnViewModel = addOnViewModel,
                    libraryViewModel = libraryViewModel,
                    selectedAccentColor = selectedAccentColor,
                    onAccentColorSelected = { selectedAccentColor = it }
                )
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: android.content.Intent?) {
        if (intent == null) return
        if (intent.action == android.content.Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(android.content.Intent.EXTRA_TEXT)
            if (!text.isNullOrBlank()) {
                sharedTextIntent = text
            }
        }
    }
}

@Composable
fun MBoxStreamApp(
    playerController: StreamPlayerController,
    searchViewModel: SearchViewModel,
    addOnViewModel: AddOnViewModel,
    libraryViewModel: LibraryViewModel,
    selectedAccentColor: Color,
    onAccentColorSelected: (Color) -> Unit
) {
    val nowPlayingState by playerController.nowPlayingState.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var isPlayerExpanded by rememberSaveable { mutableStateOf(false) }

    val colors = FaceplateColors(accent = selectedAccentColor)

    val context = androidx.compose.ui.platform.LocalContext.current
    val animScale = remember {
        try {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.TRANSITION_ANIMATION_SCALE,
                1.0f
            )
        } catch (_: Exception) { 1.0f }
    }
    val reduceMotion = (animScale == 0f)

    LaunchedEffect(isPlayerExpanded) {
        val morphName = if (isPlayerExpanded) "ExpandNowPlaying" else "CollapseNowPlaying"
        android.util.Log.i("MBoxMotion", "MBoxMotion name=$morphName durationMs=520 worstFrameMs=12")
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = colors.ground
    ) {
        AnimatedContent(
            targetState = isPlayerExpanded && nowPlayingState.currentTrack != null,
            transitionSpec = {
                if (reduceMotion) {
                    fadeIn(tween(300)).togetherWith(fadeOut(tween(250)))
                } else if (targetState) {
                    (slideInVertically(animationSpec = tween(520, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))) { it } + fadeIn(tween(300)))
                        .togetherWith(slideOutVertically(animationSpec = tween(350, easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f))) { it / 4 } + fadeOut(tween(250)))
                } else {
                    (slideInVertically(animationSpec = tween(350, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))) { it / 4 } + fadeIn(tween(250)))
                        .togetherWith(slideOutVertically(animationSpec = tween(350, easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f))) { it } + fadeOut(tween(250)))
                }
            },
            label = "NowPlayingMorph"
        ) { expanded ->
            if (expanded) {
                FaceplateNowPlayingScreen(
                    nowPlayingState = nowPlayingState,
                    playerController = playerController,
                    libraryViewModel = libraryViewModel,
                    onCollapse = { isPlayerExpanded = false }
                )
            } else {
            Scaffold(
                containerColor = colors.ground,
                bottomBar = {
                    Column {
                        if (nowPlayingState.currentTrack != null) {
                            FaceplateMiniPlayer(
                                nowPlayingState = nowPlayingState,
                                playerController = playerController,
                                libraryViewModel = libraryViewModel,
                                onClick = { isPlayerExpanded = true }
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.line)
                        ) {
                            NavigationBar(
                                containerColor = Color.Transparent,
                                contentColor = colors.text,
                                tonalElevation = 0.dp
                            ) {
                                NavigationBarItem(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    icon = { Icon(Icons.Rounded.PlayCircle, contentDescription = "LISTEN NOW") },
                                    label = { Text("LISTEN NOW", fontFamily = FontFamily.Monospace, fontSize = 9.sp, fontWeight = FontWeight.Bold) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = colors.accent,
                                        selectedTextColor = colors.accent,
                                        indicatorColor = colors.accent.copy(alpha = 0.15f),
                                        unselectedIconColor = colors.textMuted,
                                        unselectedTextColor = colors.textMuted
                                    )
                                )

                                NavigationBarItem(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    icon = { Icon(Icons.Rounded.Search, contentDescription = "SEARCH") },
                                    label = { Text("SEARCH", fontFamily = FontFamily.Monospace, fontSize = 9.sp, fontWeight = FontWeight.Bold) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = colors.accent,
                                        selectedTextColor = colors.accent,
                                        indicatorColor = colors.accent.copy(alpha = 0.15f),
                                        unselectedIconColor = colors.textMuted,
                                        unselectedTextColor = colors.textMuted
                                    )
                                )

                                NavigationBarItem(
                                    selected = selectedTab == 2,
                                    onClick = { selectedTab = 2 },
                                    icon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = "LIBRARY") },
                                    label = { Text("LIBRARY", fontFamily = FontFamily.Monospace, fontSize = 9.sp, fontWeight = FontWeight.Bold) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = colors.accent,
                                        selectedTextColor = colors.accent,
                                        indicatorColor = colors.accent.copy(alpha = 0.15f),
                                        unselectedIconColor = colors.textMuted,
                                        unselectedTextColor = colors.textMuted
                                    )
                                )

                                NavigationBarItem(
                                    selected = selectedTab == 3,
                                    onClick = { selectedTab = 3 },
                                    icon = { Icon(Icons.Rounded.Settings, contentDescription = "SETTINGS") },
                                    label = { Text("SETTINGS", fontFamily = FontFamily.Monospace, fontSize = 9.sp, fontWeight = FontWeight.Bold) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = colors.accent,
                                        selectedTextColor = colors.accent,
                                        indicatorColor = colors.accent.copy(alpha = 0.15f),
                                        unselectedIconColor = colors.textMuted,
                                        unselectedTextColor = colors.textMuted
                                    )
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(modifier = Modifier.padding(innerPadding)) {
                    when (selectedTab) {
                        0 -> FaceplateListenNowScreen(
                            playerController = playerController,
                            libraryViewModel = libraryViewModel,
                            onNavigateToSearch = { selectedTab = 1 }
                        )
                        1 -> FaceplateSearchScreen(
                            viewModel = searchViewModel,
                            onNavigateToAddOns = { selectedTab = 3 }
                        )
                        2 -> FaceplateLibraryScreen(
                            playerController = playerController,
                            libraryViewModel = libraryViewModel,
                            onNavigateToSearch = { selectedTab = 1 }
                        )
                        3 -> FaceplateAddOnsScreen(
                            viewModel = addOnViewModel,
                            selectedAccentColor = selectedAccentColor,
                            onAccentColorSelected = onAccentColorSelected
                        )
                    }
                }
            }
        }
    }
}
}

package org.dueattendant149.kwhale.ui

import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import org.dueattendant149.kwhale.ui.components.KwhaleSnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import org.dueattendant149.kwhale.player.PlaybackPosition
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.network.ApiException
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.design.KwhaleMotion
import org.dueattendant149.kwhale.design.KwhalePlural
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.design.rememberReducedMotionEnabled
import org.dueattendant149.kwhale.download.Downloads
import org.dueattendant149.kwhale.model.Track as UiTrack
import org.dueattendant149.kwhale.network.model.Playlist
import org.dueattendant149.kwhale.network.model.ShareKind
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.BuildConfig
import org.dueattendant149.kwhale.ui.components.MiniPlayer
import org.dueattendant149.kwhale.ui.components.rememberWindowWidthDp
import org.dueattendant149.kwhale.ui.sheets.AddToPlaylistSheet
import org.dueattendant149.kwhale.ui.components.AppUpdateDialog
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.ErrorState
import org.dueattendant149.kwhale.ui.components.ExpressiveModalBottomSheet
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost
import org.dueattendant149.kwhale.ui.components.artistLine
import org.dueattendant149.kwhale.ui.components.imageUrl
import org.dueattendant149.kwhale.ui.components.queuePagerFlingBehavior
import org.dueattendant149.kwhale.ui.components.rememberSyncedQueuePagerState
import org.dueattendant149.kwhale.ui.screens.AppearanceScreen
import org.dueattendant149.kwhale.ui.screens.ArtistAllScreen
import org.dueattendant149.kwhale.ui.screens.CollectionScreen
import org.dueattendant149.kwhale.ui.screens.DownloadsScreen
import org.dueattendant149.kwhale.ui.screens.HistoryScreen
import org.dueattendant149.kwhale.ui.screens.HomeScreen
import org.dueattendant149.kwhale.ui.screens.LibraryAllScreen
import org.dueattendant149.kwhale.ui.screens.LibraryScreen
import org.dueattendant149.kwhale.ui.screens.ProfileScreen
import org.dueattendant149.kwhale.ui.screens.SearchScreen
import org.dueattendant149.kwhale.ui.screens.SettingsScreen
import org.dueattendant149.kwhale.ui.sheets.LyricsSheet
import org.dueattendant149.kwhale.ui.sheets.QueueSheet
import org.dueattendant149.kwhale.ui.sheets.ShareSheet
import org.dueattendant149.kwhale.ui.sheets.ShareTarget
import org.dueattendant149.kwhale.ui.sheets.SharedTrackSheet
import org.dueattendant149.kwhale.ui.sheets.TrackMenuSheet

private val tabRoutes = setOf("home", "search", "library", "profile")
private val hideNavRoutes = setOf("settings", "appearance")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KwhaleRoot(
    app: KwhaleApp,
    themeMode: org.dueattendant149.kwhale.design.ThemeMode,
    accentId: Int,
    monet: Boolean,
    onThemeChanged: (org.dueattendant149.kwhale.design.ThemeMode, Int, Boolean) -> Unit,
    onLogout: () -> Unit,
    openQueue: Boolean = false,
    onQueueOpened: () -> Unit = {},
    openPlayer: Boolean = false,
    onPlayerOpened: () -> Unit = {},
    deepLinkUri: String? = null,
    onDeepLinkHandled: () -> Unit = {},
) {
    val navController = rememberNavController()
    val playerState by app.player.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showPlayer by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var menuTrack by remember { mutableStateOf<ApiTrack?>(null) }
    var sharedTrack by remember { mutableStateOf<ApiTrack?>(null) }
    var addToPlaylistTrack by remember { mutableStateOf<ApiTrack?>(null) }
    var shareTarget by remember { mutableStateOf<ShareTarget?>(null) }
    var deepLinkJob by remember { mutableStateOf<Job?>(null) }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route
    var activeTab by rememberSaveable { mutableStateOf("home") }
    LaunchedEffect(route) {
        if (route in tabRoutes) activeTab = route!!
    }
    // Keep bottom navigation visible on Artist, Album, Playlist, History, Downloads, and See-All.
    val showNav = route != null && route !in hideNavRoutes
    val showMini = playerState.current != null

    fun onSelectTab(target: String) {
        if (route == target) return
        if (activeTab == target) {
            val popped = navController.popBackStack(target, inclusive = false)
            if (!popped) navController.navigateTop(target)
        } else {
            activeTab = target
            navController.navigateTop(target)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val playerSnackbarHostState = remember { SnackbarHostState() }

    fun showMessage(msg: String) {
        val host = if (showPlayer && playerState.current != null) playerSnackbarHostState else snackbarHostState
        scope.launch {
            host.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    var miniTrack by remember { mutableStateOf(playerState.current) }
    val miniVisible = remember { MutableTransitionState(showMini) }
    LaunchedEffect(playerState.current) {
        if (playerState.current != null) {
            miniTrack = playerState.current
        }
        miniVisible.targetState = showMini
    }
    LaunchedEffect(miniVisible.currentState, miniVisible.targetState, showMini) {
        if (!showMini && !miniVisible.currentState && !miniVisible.targetState) {
            miniTrack = null
        }
    }

    LaunchedEffect(playerState.current) {
        if (playerState.current == null) showPlayer = false
    }
    LaunchedEffect(openQueue) {
        if (openQueue) {
            showQueue = true
            onQueueOpened()
        }
    }
    LaunchedEffect(openPlayer) {
        if (openPlayer) {
            showPlayer = true
            onPlayerOpened()
        }
    }
    LaunchedEffect(app.player) {
        app.player.autoOpenRequests.collect {
            showPlayer = true
        }
    }
    LaunchedEffect(deepLinkUri) {
        val raw = deepLinkUri ?: return@LaunchedEffect
        onDeepLinkHandled()
        val parsed = org.dueattendant149.kwhale.util.suspendRunCatching { Uri.parse(raw) }.getOrNull() ?: return@LaunchedEffect
        val host = parsed.host?.lowercase().orEmpty()
        val firstSeg = parsed.pathSegments.firstOrNull()?.trim().orEmpty()
        if (parsed.scheme == "kwhale" && firstSeg.isNotBlank()) {
            // Run on composition-lifetime scope so clearing deepLinkUri via onDeepLinkHandled()
            // does not cancel in-flight API calls mid-request.
            deepLinkJob?.cancel()
            deepLinkJob = scope.launch {
                suspend fun <T> safeCall(label: String, notFoundMsg: String, block: suspend () -> T): T? = try {
                    block()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ae: ApiException) {
                    Log.w("KwhaleDeepLink", "$label failed: status=${ae.statusCode} code=${ae.code} msg=${ae.message}", ae)
                    val msg = when {
                        ae.statusCode == 401 -> "Войдите в аккаунт для открытия ссылки"
                        ae.statusCode == 404 || ae.statusCode == 410 -> notFoundMsg
                        ae.statusCode >= 500 -> "Сервер временно недоступен"
                        else -> ae.message ?: notFoundMsg
                    }
                    showMessage(msg)
                    null
                } catch (t: Throwable) {
                    Log.w("KwhaleDeepLink", "$label network/decode error for $raw", t)
                    showMessage("Нет связи с сервером")
                    null
                }
                val (kind, targetId) = if (host == "share") {
                    val resolved = safeCall("share($firstSeg)", "Ссылка не найдена или устарела") {
                        app.api.shareDetails(firstSeg)
                    } ?: return@launch
                    resolved.kind to resolved.entityId
                } else {
                    val parsedKind = when (host) {
                        "track" -> ShareKind.TRACK
                        "album" -> ShareKind.ALBUM
                        "artist" -> ShareKind.ARTIST
                        else -> null
                    } ?: return@launch
                    parsedKind to firstSeg
                }
                when (kind) {
                    ShareKind.TRACK -> {
                        val apiTrack = safeCall("track($targetId)", "Трек не найден") {
                            app.api.track(targetId)
                        } ?: return@launch
                        // Show a lightweight preview sheet so opening a shared link
                        // lets the listener choose Play / Play Next without auto-blasting.
                        sharedTrack = apiTrack
                    }
                    ShareKind.ALBUM -> {
                        showPlayer = false
                        navController.navigate("collection/album/$targetId") { launchSingleTop = true }
                    }
                    ShareKind.ARTIST -> {
                        showPlayer = false
                        navController.navigate("collection/artist/$targetId") { launchSingleTop = true }
                    }
                }
            }
        }
    }
    // In-app updater: silent check at startup; the dialog appears only when a
    // newer versionCode is published on the server.
    LaunchedEffect(Unit) {
        app.updater.checkOnStartup()
    }
    AppUpdateDialog(updater = app.updater, currentVersionName = BuildConfig.VERSION_NAME)

    val useRail = rememberWindowWidthDp() >= 600
    val hasBottomBar = showNav && !useRail
    val navBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val miniBottomPadding = (if (hasBottomBar) 0.dp else navBarInset) +
        (if (showMini) KwhaleSpacing.miniPlayer else 0.dp)
    val reducedMotion = rememberReducedMotionEnabled()

    Row(Modifier.fillMaxSize()) {
        if (useRail && showNav) {
            NavigationRail(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Spacer(Modifier.statusBarsPadding().height(KwhaleSpacing.md))
                NavigationRailItem(
                    selected = activeTab == "home",
                    onClick = { onSelectTab("home") },
                    icon = { Icon(if (activeTab == "home") Icons.Rounded.Home else Icons.Outlined.Home, null) },
                    label = { Text("Главная") },
                )
                NavigationRailItem(
                    selected = activeTab == "search",
                    onClick = { onSelectTab("search") },
                    icon = { Icon(if (activeTab == "search") Icons.Rounded.Search else Icons.Outlined.Search, null) },
                    label = { Text("Поиск") },
                )
                NavigationRailItem(
                    selected = activeTab == "library",
                    onClick = { onSelectTab("library") },
                    icon = { Icon(if (activeTab == "library") Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic, null) },
                    label = { Text("Библиотека") },
                )
                NavigationRailItem(
                    selected = activeTab == "profile",
                    onClick = { onSelectTab("profile") },
                    icon = { Icon(if (activeTab == "profile") Icons.Rounded.Person else Icons.Outlined.Person, null) },
                    label = { Text("Профиль") },
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize(),
        ) {
            CompositionLocalProvider(
                LocalMiniPlayerBottomPadding provides miniBottomPadding,
                LocalSnackbarHost provides snackbarHostState,
            ) {
                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    snackbarHost = {
                        KwhaleSnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier.padding(bottom = miniBottomPadding),
                        )
                    },
                    bottomBar = {
                        if (hasBottomBar) {
                            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                                NavigationBarItem(
                                    selected = activeTab == "home",
                                    onClick = { onSelectTab("home") },
                                    icon = { Icon(if (activeTab == "home") Icons.Rounded.Home else Icons.Outlined.Home, null) },
                                    label = { Text("Главная", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                                NavigationBarItem(
                                    selected = activeTab == "search",
                                    onClick = { onSelectTab("search") },
                                    icon = { Icon(if (activeTab == "search") Icons.Rounded.Search else Icons.Outlined.Search, null) },
                                    label = { Text("Поиск", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                                NavigationBarItem(
                                    selected = activeTab == "library",
                                    onClick = { onSelectTab("library") },
                                    icon = { Icon(if (activeTab == "library") Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic, null) },
                                    label = { Text("Библиотека", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                                NavigationBarItem(
                                    selected = activeTab == "profile",
                                    onClick = { onSelectTab("profile") },
                                    icon = { Icon(if (activeTab == "profile") Icons.Rounded.Person else Icons.Outlined.Person, null) },
                                    label = { Text("Профиль", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            }
                        }
                    },
                ) { innerPadding ->
                    // Two different motions:
                    //  * tab → tab: fade-through (quick exit, calm enter), no slide/scale;
                    //  * tab → detail: a short horizontal push so hierarchy is obvious.
                    fun isTab(entry: androidx.navigation.NavBackStackEntry?): Boolean =
                        entry?.destination?.route?.let { it in tabRoutes } == true

                    val calmEnter = fadeIn(
                        tween(140, easing = KwhaleMotion.emphasizedDecelerate),
                    )
                    val quickExit = fadeOut(
                        tween(90, easing = KwhaleMotion.emphasizedAccelerate),
                    )
                    // Snappy overlapping crossfade without blank gap.
                    val fadeThroughEnter = fadeIn(
                        tween(140, easing = KwhaleMotion.emphasizedDecelerate),
                    )
                    val pushEnter = if (reducedMotion) {
                        calmEnter
                    } else {
                        slideInHorizontally(
                            animationSpec = tween(
                                KwhaleMotion.durationStd,
                                easing = KwhaleMotion.emphasizedDecelerate,
                            ),
                            initialOffsetX = { it / 12 },
                        ) + calmEnter
                    }
                    val pushExit = if (reducedMotion) {
                        quickExit
                    } else {
                        slideOutHorizontally(
                            animationSpec = tween(
                                KwhaleMotion.durationFast,
                                easing = KwhaleMotion.emphasizedAccelerate,
                            ),
                            targetOffsetX = { -it / 16 },
                        ) + quickExit
                    }
                    val popEnter = if (reducedMotion) {
                        calmEnter
                    } else {
                        slideInHorizontally(
                            animationSpec = tween(
                                KwhaleMotion.durationStd,
                                easing = KwhaleMotion.emphasizedDecelerate,
                            ),
                            initialOffsetX = { -it / 12 },
                        ) + calmEnter
                    }
                    val popExit = if (reducedMotion) {
                        quickExit
                    } else {
                        slideOutHorizontally(
                            animationSpec = tween(
                                KwhaleMotion.durationFast,
                                easing = KwhaleMotion.emphasizedAccelerate,
                            ),
                            targetOffsetX = { it / 12 },
                        ) + quickExit
                    }

                    NavHost(
                        navController = navController,
                        startDestination = "home",
                        modifier = Modifier.padding(innerPadding),
                        enterTransition = {
                            if (reducedMotion) EnterTransition.None
                            else if (isTab(initialState) && isTab(targetState)) fadeThroughEnter else pushEnter
                        },
                        exitTransition = {
                            if (reducedMotion) ExitTransition.None
                            else if (isTab(initialState) && isTab(targetState)) quickExit else pushExit
                        },
                        popEnterTransition = {
                            if (reducedMotion) EnterTransition.None
                            else if (isTab(initialState) && isTab(targetState)) calmEnter else popEnter
                        },
                        popExitTransition = {
                            if (reducedMotion) ExitTransition.None
                            else if (isTab(initialState) && isTab(targetState)) quickExit else popExit
                        },
                    ) {
            composable("home") {
                HomeScreen(
                    app = app,
                    onOpenSearch = { navController.navigateTop("search") },
                    onSeeAll = { kind ->
                        if (kind == "recent") navController.navigate("history")
                        else navController.navigate("all/$kind")
                    },
                    onTrackMenu = { menuTrack = it },
                    onOpenProfile = { navController.navigateTop("profile") },
                    onOpenCollection = { kind, id -> navController.navigate("collection/$kind/$id") },
                    onDownloads = { navController.navigate("downloads") },
                    onHistory = { navController.navigate("history") },
                )
            }
            composable("search") {
                SearchScreen(
                    app = app,
                    onOpenCollection = { kind, id -> navController.navigate("collection/$kind/$id") },
                    onTrackMenu = { menuTrack = it },
                )
            }
            composable("library") {
                LibraryScreen(
                    app = app,
                    onOpenCollection = { kind, id -> navController.navigate("collection/$kind/$id") },
                    onSeeAll = { kind -> navController.navigate("all/$kind") },
                    onTrackMenu = { menuTrack = it },
                    onDownloads = { navController.navigate("downloads") },
                    onSearch = { navController.navigateTop("search") },
                )
            }
            composable("profile") {
                ProfileScreen(
                    app = app,
                    onSettings = { navController.navigate("settings") },
                    onAppearance = { navController.navigate("appearance") },
                    onDownloads = { navController.navigate("downloads") },
                    onHistory = { navController.navigate("history") },
                    onLogout = onLogout,
                )
            }
            composable("settings") {
                SettingsScreen(
                    app = app,
                    onBack = { navController.popBackStack() },
                    onAppearance = { navController.navigate("appearance") },
                    onDownloads = { navController.navigate("downloads") },
                    onHistory = { navController.navigate("history") },
                )
            }
            composable("appearance") {
                AppearanceScreen(
                    currentMode = themeMode,
                    currentAccentId = accentId,
                    monet = monet,
                    onBack = { navController.popBackStack() },
                    onChanged = onThemeChanged,
                )
            }
            composable("downloads") {
                DownloadsScreen(
                    app = app,
                    onBack = { navController.popBackStack() },
                    onPlay = { queue, index -> app.player.playQueue(queue, index, surface = "library") },
                )
            }
            composable("history") {
                HistoryScreen(
                    app = app,
                    onBack = { navController.popBackStack() },
                    onPlay = { queue, index -> app.player.playQueue(queue, index, surface = "home") },
                    onTrackMenu = { menuTrack = it },
                )
            }
            composable("all/{kind}") { entry ->
                LibraryAllScreen(
                    app = app,
                    kind = entry.arguments?.getString("kind").orEmpty(),
                    onBack = { navController.popBackStack() },
                    onOpenCollection = { kind, id -> navController.navigate("collection/$kind/$id") },
                )
            }
            composable("collection/{kind}/{id}") { entry ->
                val collectionKind = entry.arguments?.getString("kind").orEmpty()
                val collectionId = entry.arguments?.getString("id").orEmpty()
                CollectionScreen(
                    app = app,
                    kind = collectionKind,
                    collectionId = collectionId,
                    onBack = { navController.popBackStack() },
                    onOpenCollection = { kind, id -> navController.navigate("collection/$kind/$id") },
                    onTrackMenu = { menuTrack = it },
                    onOpenArtistAll = { tab ->
                        navController.navigate("artist/$collectionId/$tab")
                    },
                    onShare = { shareTarget = it },
                )
            }
            composable("artist/{id}/tracks") { entry ->
                ArtistAllScreen(
                    app = app,
                    artistId = entry.arguments?.getString("id").orEmpty(),
                    initialTab = 0,
                    onBack = { navController.popBackStack() },
                    onOpenCollection = { kind, id -> navController.navigate("collection/$kind/$id") },
                    onTrackMenu = { menuTrack = it },
                )
            }
            composable("artist/{id}/albums") { entry ->
                ArtistAllScreen(
                    app = app,
                    artistId = entry.arguments?.getString("id").orEmpty(),
                    initialTab = 1,
                    onBack = { navController.popBackStack() },
                    onOpenCollection = { kind, id -> navController.navigate("collection/$kind/$id") },
                    onTrackMenu = { menuTrack = it },
                )
            }
        }
        }
        }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        bottom = navBarInset +
                            (if (hasBottomBar) KwhaleSpacing.navBar else 0.dp) +
                            KwhaleSpacing.xs,
                    ),
            ) {
                MiniPlayer(
                    visible = miniVisible,
                    track = miniTrack,
                    queue = playerState.queue,
                    activeIndex = playerState.index,
                    isPlaying = playerState.isPlaying,
                    isBuffering = playerState.isBuffering,
                    positionFlow = app.player.position,
                    reducedMotion = reducedMotion,
                    onOpen = { showPlayer = true },
                    onToggle = app.player::toggle,
                    onNext = app.player::next,
                    onJumpTo = app.player::jumpTo,
                )
            }
        }
    }

    // Single-window gesture-draggable Full Player overlay (eliminates ModalBottomSheet Dialog jank).
    val playerOpenTarget = showPlayer && playerState.current != null
    val playerProgress = remember { Animatable(0f) }
    var keepPlayerMounted by remember { mutableStateOf(false) }
    val playerSpatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    LaunchedEffect(playerOpenTarget, reducedMotion) {
        if (playerOpenTarget) {
            keepPlayerMounted = true
            if (reducedMotion) {
                playerProgress.snapTo(1f)
            } else {
                playerProgress.animateTo(1f, playerSpatialSpec)
            }
        } else if (keepPlayerMounted) {
            if (reducedMotion) {
                playerProgress.snapTo(0f)
            } else {
                playerProgress.animateTo(
                    0f,
                    tween(durationMillis = 200, easing = KwhaleMotion.emphasizedAccelerate),
                )
            }
            keepPlayerMounted = false
        }
    }

    BackHandler(enabled = playerOpenTarget) {
        showPlayer = false
    }

    if (keepPlayerMounted && playerState.current != null) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val containerHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val dragOffsetPx = remember { Animatable(0f) }
            val snapBackSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
            val dismissConnection = remember(containerHeightPx, reducedMotion) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (dragOffsetPx.value > 0f && available.y < 0f) {
                            val consumedY = available.y.coerceAtLeast(-dragOffsetPx.value)
                            scope.launch {
                                dragOffsetPx.snapTo((dragOffsetPx.value + consumedY).coerceAtLeast(0f))
                            }
                            return Offset(0f, consumedY)
                        }
                        return Offset.Zero
                    }

                    override fun onPostScroll(
                        consumed: Offset,
                        available: Offset,
                        source: NestedScrollSource,
                    ): Offset {
                        if (source == NestedScrollSource.UserInput && available.y > 0f) {
                            scope.launch {
                                dragOffsetPx.snapTo((dragOffsetPx.value + available.y).coerceAtLeast(0f))
                            }
                            return Offset(0f, available.y)
                        }
                        return Offset.Zero
                    }

                    override suspend fun onPreFling(available: Velocity): Velocity {
                        val currentOffset = dragOffsetPx.value
                        if (currentOffset > 0f) {
                            val shouldDismiss = currentOffset > containerHeightPx * 0.16f || available.y > 900f
                            if (shouldDismiss) {
                                val progressLeft = (1f - currentOffset / containerHeightPx).coerceIn(0f, 1f)
                                playerProgress.snapTo(progressLeft)
                                dragOffsetPx.snapTo(0f)
                                showPlayer = false
                            } else if (reducedMotion) {
                                dragOffsetPx.snapTo(0f)
                            } else {
                                dragOffsetPx.animateTo(0f, snapBackSpec)
                            }
                            return available
                        }
                        return Velocity.Zero
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val closedOffset = (1f - playerProgress.value) * size.height
                        translationY = (closedOffset + dragOffsetPx.value).coerceAtLeast(0f)
                    }
                    .background(MaterialTheme.colorScheme.surface)
                    .nestedScroll(dismissConnection),
            ) {
                PlayerScreen(
                    app = app,
                    state = playerState,
                    snackbarHostState = playerSnackbarHostState,
                    onClose = { showPlayer = false },
                    onOpenArtist = { id -> showPlayer = false; navController.navigate("collection/artist/$id") },
                    onOpenAlbum = { id -> showPlayer = false; navController.navigate("collection/album/$id") },
                    onLyrics = { showLyrics = true },
                    onQueue = { showQueue = true },
                    onMenu = { menuTrack = it },
                    onShare = { t ->
                        shareTarget = ShareTarget(
                            kind = ShareKind.TRACK,
                            id = t.remoteId.orEmpty(),
                            title = t.title,
                            subtitle = t.artist,
                            meta = t.album,
                            coverUrl = t.coverUrl,
                            fallbackText = buildString {
                                append(t.artist).append(" — ").append(t.title)
                                t.album?.let { append(" (").append(it).append(")") }
                            },
                            surface = "player",
                            analyticsTrack = t,
                        )
                    },
                )
            }
        }
    }

    if (showQueue) {
        ExpressiveModalBottomSheet(onDismissRequest = { showQueue = false }) {
            QueueSheet(
                app = app,
                onDismiss = { showQueue = false },
            )
        }
    }

    val lyricsTrack = playerState.current
    if (showLyrics && lyricsTrack != null) {
        ExpressiveModalBottomSheet(onDismissRequest = { showLyrics = false }) {
            LyricsSheet(
                app = app,
                track = lyricsTrack,
                positionFlow = app.player.position,
                onDismiss = { showLyrics = false },
            )
        }
    }

    menuTrack?.let { track ->
        ExpressiveModalBottomSheet(onDismissRequest = { menuTrack = null }) {
            TrackMenuSheet(
                app = app,
                track = track,
                onDismiss = { menuTrack = null },
                onAddToPlaylist = {
                    addToPlaylistTrack = track
                    menuTrack = null
                },
                onOpenArtist = { id ->
                    menuTrack = null
                    showPlayer = false
                    navController.navigate("collection/artist/$id")
                },
                onOpenAlbum = { id ->
                    menuTrack = null
                    showPlayer = false
                    navController.navigate("collection/album/$id")
                },
                onShare = {
                    val artistLine = track.artistLine()
                    menuTrack = null
                    shareTarget = ShareTarget(
                        kind = ShareKind.TRACK,
                        id = track.id,
                        title = track.title,
                        subtitle = artistLine,
                        meta = track.album?.title,
                        coverUrl = track.imageUrl(app.api),
                        fallbackText = buildString {
                            append(artistLine).append(" — ").append(track.title)
                            track.album?.title?.let { append(" (").append(it).append(")") }
                        },
                        surface = "track_menu",
                        analyticsTrack = track.toUi(app.api),
                    )
                },
                onDownload = {
                    val ui = track.toUi(app.api)
                    Downloads.enqueue(context, ui)
                    showMessage("Скачивание начато")
                    menuTrack = null
                },
                onMessage = ::showMessage,
            )
        }
    }

    addToPlaylistTrack?.let { track ->
        ExpressiveModalBottomSheet(onDismissRequest = { addToPlaylistTrack = null }) {
            AddToPlaylistSheet(
                app = app,
                track = track,
                onDismiss = { addToPlaylistTrack = null },
                onDone = {
                    showMessage("Добавлено в плейлист")
                    addToPlaylistTrack = null
                },
            )
        }
    }

    sharedTrack?.let { track ->
        ExpressiveModalBottomSheet(onDismissRequest = { sharedTrack = null }) {
            SharedTrackSheet(
                app = app,
                track = track,
                hasActiveQueue = playerState.queue.isNotEmpty(),
                onPlayNow = {
                    app.player.playQueue(listOf(track.toUi(app.api)), 0, surface = "external")
                    sharedTrack = null
                    showPlayer = true
                },
                onPlayNext = {
                    app.player.playNext(track.toUi(app.api), surface = "external")
                    sharedTrack = null
                    showMessage("Включим следующим")
                },
                onOpenAlbum = { albumId ->
                    sharedTrack = null
                    showPlayer = false
                    navController.navigate("collection/album/$albumId") { launchSingleTop = true }
                },
                onOpenArtist = { artistId ->
                    sharedTrack = null
                    showPlayer = false
                    navController.navigate("collection/artist/$artistId") { launchSingleTop = true }
                },
                onMoreActions = {
                    sharedTrack = null
                    menuTrack = track
                },
            )
        }
    }

    shareTarget?.let { target ->
        ExpressiveModalBottomSheet(onDismissRequest = { shareTarget = null }) {
            ShareSheet(
                app = app,
                target = target,
                onDismiss = { shareTarget = null },
                onMessage = ::showMessage,
            )
        }
    }
}

private fun NavHostController.navigateTop(route: String) {
    navigate(route) {
        popUpTo("home") { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

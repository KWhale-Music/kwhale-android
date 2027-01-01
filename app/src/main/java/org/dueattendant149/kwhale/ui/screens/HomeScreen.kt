package org.dueattendant149.kwhale.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.ContentCache
import org.dueattendant149.kwhale.data.HomeSnapshot
import org.dueattendant149.kwhale.data.toUi
import org.dueattendant149.kwhale.design.isLightColor
import org.dueattendant149.kwhale.design.KwhaleLoadingIndicator
import org.dueattendant149.kwhale.design.KwhalePlural
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.design.ProceduralCoverArt
import org.dueattendant149.kwhale.network.model.Banner
import org.dueattendant149.kwhale.network.model.HomeSection
import org.dueattendant149.kwhale.network.model.Mix
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.ui.components.BannerCard
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.ErrorState
import org.dueattendant149.kwhale.ui.components.ExpressiveTonalPill
import org.dueattendant149.kwhale.ui.components.KwhalePullToRefreshBox
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost
import org.dueattendant149.kwhale.ui.components.SectionHeader
import org.dueattendant149.kwhale.ui.components.TrackRow
import org.dueattendant149.kwhale.ui.components.TrackTile
import org.dueattendant149.kwhale.ui.components.artistLine
import org.dueattendant149.kwhale.ui.components.coverSeed
import org.dueattendant149.kwhale.ui.components.groupedItemShape
import org.dueattendant149.kwhale.ui.components.imageUrl
import org.dueattendant149.kwhale.ui.components.itemsIndexedUnique
import org.dueattendant149.kwhale.ui.components.itemsUnique
import org.dueattendant149.kwhale.ui.components.readableNetworkError

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    app: KwhaleApp,
    onOpenSearch: () -> Unit,
    onSeeAll: (String) -> Unit = {},
    onTrackMenu: (ApiTrack) -> Unit,
    onOpenProfile: () -> Unit = {},
    onOpenCollection: (String, String) -> Unit = { _, _ -> },
    onDownloads: () -> Unit = {},
    onHistory: () -> Unit = {},
) {
    val cached = remember { app.cache.read(ContentCache.HOME, HomeSnapshot.serializer()) }
    var home by remember { mutableStateOf(cached?.home) }
    var mixes by remember { mutableStateOf(cached?.mixes.orEmpty()) }
    var loading by remember { mutableStateOf(cached == null) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var prompt by remember { mutableStateOf("") }
    var promptLoading by remember { mutableStateOf(false) }
    var promptError by remember { mutableStateOf<String?>(null) }
    var loadingMixId by remember { mutableStateOf<String?>(null) }

    val likedOverrides by app.reactions.likedOverrides.collectAsStateWithLifecycle()
    val downloadStatuses by app.downloadObserver.statusesByRemoteId.collectAsStateWithLifecycle()
    val playerState by app.player.state.collectAsStateWithLifecycle()
    val serverConfig by app.serverConfigFlow.collectAsStateWithLifecycle()
    val aiMixEnabled = serverConfig?.features?.aiMix ?: true
    val currentRemoteId = playerState.current?.remoteId
    val snackbar = LocalSnackbarHost.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val isDark = !MaterialTheme.colorScheme.surface.isLightColor()
    val dailyCoverKey = remember {
        java.util.Calendar.getInstance().let {
            "${it.get(java.util.Calendar.YEAR)}-${it.get(java.util.Calendar.DAY_OF_YEAR)}"
        }
    }

    LaunchedEffect(reload) {
        if (reload == 0 && home != null && app.cache.isFresh(ContentCache.HOME, 180_000)) {
            loading = false
            refreshing = false
            return@LaunchedEffect
        }
        loading = home == null
        error = null
        org.dueattendant149.kwhale.util.suspendRunCatching {
            coroutineScope {
                val homeDeferred = async { app.api.home() }
                val mixesDeferred = async {
                    org.dueattendant149.kwhale.util.suspendRunCatching { app.api.mixes(kind = "personal", limit = 20).items }
                        .getOrDefault(emptyList())
                }
                val nextHome = homeDeferred.await()
                val nextMixes = mixesDeferred.await()
                home = nextHome
                mixes = nextMixes
                app.cache.write(
                    ContentCache.HOME,
                    HomeSnapshot.serializer(),
                    HomeSnapshot(nextHome, nextMixes),
                )
            }
        }.onFailure { err ->
            val msg = readableNetworkError(err)
            error = msg
            if (home != null) {
                snackbar?.showSnackbar("Не удалось обновить: $msg")
            }
        }
        loading = false
        refreshing = false
    }

    if (loading && home == null) {
        HomeSkeleton()
        return
    }
    if (home == null) {
        ErrorState(
            message = error ?: "Ошибка сети",
            onRetry = { reload++ },
            secondaryAction = "Скачанные треки",
            onSecondaryAction = onDownloads,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    val sections = home?.sections.orEmpty()
    val heroMixes = mixes.filter { it.kind == "personal" || it.kind == "discovery" }
    val moodMixes = mixes.filter { it.kind == "mood" }
    val moreMixes = mixes.filter { it.kind == "genre" || it.kind == "artist" }

    val seenMixImpressions = app.seenMixImpressions
    LaunchedEffect(mixes) {
        mixes.forEachIndexed { idx, mix ->
            if (seenMixImpressions.add(mix.id)) {
                app.events.impression(
                    track = null,
                    surface = "home",
                    mixId = mix.id,
                    position = idx,
                )
            }
        }
    }

    fun playMix(mix: Mix) {
        if (loadingMixId != null) return
        loadingMixId = mix.id
        app.events.mixClick(mix.id)
        scope.launch {
            runCatching { app.api.mixTracks(mix.id, limit = 50) }
                .onSuccess { page ->
                    val tracks = page.items.map { it.track.toUi(app.api) }
                    if (tracks.isNotEmpty()) {
                        app.player.playQueue(tracks, 0, surface = "mix", mixId = mix.id)
                    } else {
                        snackbar?.showSnackbar("В миксе пока нет доступных треков")
                    }
                }
                .onFailure {
                    snackbar?.showSnackbar("Не удалось загрузить микс")
                }
            loadingMixId = null
        }
    }

    fun handleBanner(banner: Banner) {
        val action = banner.action?.trim().orEmpty()
        when {
            action.startsWith("album:") -> onOpenCollection("album", action.removePrefix("album:"))
            action.startsWith("playlist:") -> onOpenCollection("playlist", action.removePrefix("playlist:"))
            action.startsWith("artist:") -> onOpenCollection("artist", action.removePrefix("artist:"))
            action.startsWith("mix:") -> {
                val mixId = action.removePrefix("mix:")
                mixes.firstOrNull { it.id == mixId }?.let(::playMix)
                    ?: run {
                        app.events.mixClick(mixId)
                        scope.launch {
                            runCatching { app.api.mixTracks(mixId, limit = 50) }
                                .onSuccess { page ->
                                    val tracks = page.items.map { it.track.toUi(app.api) }
                                    if (tracks.isNotEmpty()) {
                                        app.player.playQueue(tracks, 0, surface = "mix", mixId = mixId)
                                    }
                                }
                        }
                    }
            }
            action == "search" -> onOpenSearch()
            action.isNotBlank() -> onOpenSearch()
        }
    }

    fun submitPrompt() {
        val text = prompt.trim()
        if (text.isEmpty() || promptLoading) return
        focusManager.clearFocus()
        promptLoading = true
        promptError = null
        scope.launch {
            runCatching {
                app.api.promptMix(
                    prompt = text,
                    size = 30,
                )
            }
                .onSuccess { page ->
                    val tracks = page.items.map { it.track.toUi(app.api) }
                    if (tracks.isEmpty()) {
                        promptError = "Ничего не нашлось — попробуйте другой запрос"
                    } else {
                        app.player.playQueue(
                            tracks,
                            0,
                            surface = "mix",
                            mixId = "prompt:" + text.trim().take(64),
                        )
                    }
                }
                .onFailure { promptError = readableNetworkError(it) }
            promptLoading = false
        }
    }

    val miniPlayerBottom = LocalMiniPlayerBottomPadding.current
    KwhalePullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            if (!refreshing) {
                refreshing = true
                reload++
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = 28.dp + miniPlayerBottom,
            ),
        ) {
            // Greeting + quick History / Downloads buttons
            item(contentType = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
                            in 5..11 -> "Доброе утро"
                            in 12..16 -> "Добрый день"
                            in 17..22 -> "Добрый вечер"
                            else -> "Доброй ночи"
                        },
                        style = MaterialTheme.typography.headlineMediumEmphasized.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(
                        onClick = onHistory,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.History,
                                contentDescription = "История",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        onClick = onDownloads,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Download,
                                contentDescription = "Загрузки",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            // Flagship AI Mood-Mix Hero Card (no starter chips, enlarged multi-line prompt input)
            if (aiMixEnabled) item(contentType = "ai_prompt") {
                val heroShape = RoundedCornerShape(26.dp)
                val heroBrush = Brush.linearGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.88f),
                    ),
                )
                Surface(
                    shape = heroShape,
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(heroBrush)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(38.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "ИИ-плейлист",
                                    style = MaterialTheme.typography.titleMediumEmphasized,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Опиши настроение, жанр или повод",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.80f),
                                    maxLines = 2,
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 78.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(modifier = Modifier.weight(1f).padding(top = 2.dp)) {
                                    if (prompt.isEmpty()) {
                                        Text(
                                            text = "спокойный джаз на вечер, без рэпа",
                                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    BasicTextField(
                                        value = prompt,
                                        onValueChange = {
                                            prompt = it
                                            if (promptError != null) promptError = null
                                        },
                                        singleLine = false,
                                        minLines = 2,
                                        maxLines = 4,
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                                            fontSize = 15.sp,
                                            lineHeight = 21.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        ),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                        keyboardActions = KeyboardActions(onGo = { submitPrompt() }),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                if (prompt.isNotEmpty() && !promptLoading) {
                                    IconButton(
                                        onClick = { prompt = ""; promptError = null },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.Clear,
                                            contentDescription = "Очистить",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }

                        promptError?.let { message ->
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }

                        Button(
                            onClick = { submitPrompt() },
                            enabled = prompt.isNotBlank() && !promptLoading,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            if (promptLoading) {
                                KwhaleLoadingIndicator(
                                    size = 22.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Собрать",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            // Mixes Variant A: portrait art cards with procedural art + floating white Play CTA
            if (heroMixes.isNotEmpty()) {
                item(contentType = "header") { SectionHeader("Миксы для тебя") }
                item(contentType = "carousel") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexedUnique(heroMixes, key = { _, mix -> mix.id }) { _, mix ->
                            val isLoading = loadingMixId == mix.id
                            val shape = RoundedCornerShape(22.dp)
                            Surface(
                                onClick = { playMix(mix) },
                                enabled = loadingMixId == null,
                                shape = shape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .width(164.dp)
                                    .height(190.dp),
                            ) {
                                Box(Modifier.fillMaxSize()) {
                                    ProceduralCoverArt(
                                        seed = "${mix.id}:${mix.title}:$dailyCoverKey",
                                        dark = true,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    colorStops = arrayOf(
                                                        0.0f to Color.Transparent,
                                                        0.38f to Color.Black.copy(alpha = 0.12f),
                                                        1.0f to Color.Black.copy(alpha = 0.82f),
                                                    ),
                                                ),
                                            ),
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = Color.White,
                                        contentColor = Color(0xFF141414),
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(12.dp)
                                            .size(36.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (isLoading) {
                                                KwhaleLoadingIndicator(
                                                    size = 18.dp,
                                                    color = Color(0xFF141414),
                                                )
                                            } else {
                                                Icon(
                                                    Icons.Rounded.PlayArrow,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(21.dp),
                                                )
                                            }
                                        }
                                    }
                                    Column(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 14.dp),
                                    ) {
                                        Text(
                                            text = mix.title,
                                            style = MaterialTheme.typography.titleMediumEmphasized,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = mix.subtitle ?: KwhalePlural.tracks(mix.trackCount),
                                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                                            color = Color.White.copy(alpha = 0.88f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Moods: 2-column grid with themed circular icon badges
            if (moodMixes.isNotEmpty()) {
                item(contentType = "header") { SectionHeader("Настроение") }
                item(contentType = "mood_grid") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        moodMixes.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { mix ->
                                    val isLoading = loadingMixId == mix.id
                                    val badge = moodBadgeStyle(mix, isDark)
                                    Surface(
                                        onClick = { playMix(mix) },
                                        enabled = loadingMixId == null,
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Surface(
                                                shape = CircleShape,
                                                color = badge.bg,
                                                contentColor = badge.fg,
                                                modifier = Modifier.size(38.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    if (isLoading) {
                                                        KwhaleLoadingIndicator(
                                                            size = 18.dp,
                                                            color = badge.fg,
                                                        )
                                                    } else {
                                                        Icon(
                                                            imageVector = badge.icon,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(18.dp),
                                                        )
                                                    }
                                                }
                                            }
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    text = mix.title,
                                                    style = MaterialTheme.typography.titleSmallEmphasized,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = KwhalePlural.tracks(mix.trackCount),
                                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            if (moreMixes.isNotEmpty()) {
                item(contentType = "carousel") {
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsUnique(moreMixes, key = { it.id }) { mix ->
                            ExpressiveTonalPill(
                                label = mix.title,
                                selected = loadingMixId == mix.id,
                                enabled = loadingMixId == null,
                                onClick = { playMix(mix) },
                            )
                        }
                    }
                }
            }

            val homeDuplicates = setOf(
                "playlists",
                "albums",
                "liked",
                "for_you",
                "discovery",
                "moods",
            )
            sections.filterNot { it.id in homeDuplicates }.forEach { section ->
                when (section.id) {
                    // Recent Variant A: compact 2x2 Quick Picks grid
                    "recent" -> {
                        val recentTracks = section.items.mapNotNull { it.track }.take(4)
                        if (recentTracks.isNotEmpty()) {
                            item(contentType = "header") {
                                SectionHeader("Недавно играли", action = "Все", onAction = { onSeeAll("recent") })
                            }
                            item(contentType = "recent_grid") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    recentTracks.chunked(2).forEachIndexed { rowIdx, pair ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            pair.forEachIndexed { colIdx, track ->
                                                val realIndex = rowIdx * 2 + colIdx
                                                val isPlayingNow = track.id == currentRemoteId
                                                val tileBg = if (isPlayingNow) {
                                                    MaterialTheme.colorScheme.primaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceContainerLow
                                                }
                                                val tileTitleColor = if (isPlayingNow) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                }
                                                val tileSubColor = if (isPlayingNow) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                                val shape = RoundedCornerShape(16.dp)
                                                Row(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(shape)
                                                        .background(tileBg)
                                                        .combinedClickable(
                                                            onClick = {
                                                                app.player.playQueue(
                                                                    section.items.mapNotNull { it.track }.map { it.toUi(app.api) },
                                                                    realIndex,
                                                                    surface = "home",
                                                                )
                                                            },
                                                            onLongClick = { onTrackMenu(track) },
                                                        )
                                                        .padding(horizontal = 8.dp, vertical = 7.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                                ) {
                                                    CoverArt(
                                                        imageUrl = track.imageUrl(app.api, size = "sm"),
                                                        modifier = Modifier.size(42.dp),
                                                        shape = RoundedCornerShape(10.dp),
                                                        iconSize = 18,
                                                        decodeSizeDp = 64.dp,
                                                        seed = track.coverSeed(),
                                                    )
                                                    Column(Modifier.weight(1f)) {
                                                        Text(
                                                            text = track.title,
                                                            style = MaterialTheme.typography.labelLarge.copy(
                                                                fontSize = 13.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                            ),
                                                            color = tileTitleColor,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        Text(
                                                            text = track.artistLine(),
                                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                                            color = tileSubColor,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                            if (pair.size == 1) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        when (section.kind) {
                            "banner" -> {
                                item(contentType = "card") {
                                    Spacer(Modifier.height(12.dp))
                                    section.items.firstOrNull()?.banner?.let { banner ->
                                        BannerCard(
                                            banner = banner,
                                            api = app.api,
                                            onOpen = { handleBanner(banner) },
                                        )
                                        Spacer(Modifier.height(8.dp))
                                    }
                                }
                            }
                            "shelf" -> {
                                item(contentType = "header") {
                                    SectionHeader(section.title ?: "Треки")
                                    TrackCarousel(
                                        section = section,
                                        app = app,
                                        currentRemoteId = currentRemoteId,
                                        onPlay = { tracks, index ->
                                            app.player.playQueue(tracks.map { it.toUi(app.api) }, index, surface = "home")
                                        },
                                        onMenu = onTrackMenu,
                                    )
                                }
                            }
                            "list" -> {
                                item(contentType = "header") { SectionHeader(section.title ?: "Треки") }
                                TrackItems(
                                    section = section,
                                    app = app,
                                    likedOverrides = likedOverrides,
                                    downloadStatuses = downloadStatuses,
                                    currentRemoteId = currentRemoteId,
                                    onPlay = { tracks, index ->
                                        app.player.playQueue(tracks.map { it.toUi(app.api) }, index, surface = "home")
                                    },
                                    onToggleLike = { track ->
                                        app.reactions.toggleLike(track, app.api, "home") { msg ->
                                            scope.launch { snackbar?.showSnackbar(msg) }
                                        }
                                    },
                                    onMenu = onTrackMenu,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class MoodBadgeStyle(
    val icon: ImageVector,
    val bg: Color,
    val fg: Color,
)

private fun moodBadgeStyle(mix: Mix, dark: Boolean): MoodBadgeStyle {
    val key = "${mix.id} ${mix.title}".lowercase()
    return when {
        "вечеринк" in key || "party" in key -> MoodBadgeStyle(
            icon = Icons.Rounded.Celebration,
            bg = if (dark) Color(0xFF561634) else Color(0xFFFFD6E6),
            fg = if (dark) Color(0xFFFFB0D0) else Color(0xFF7D0F44),
        )
        "утр" in key || "morning" in key || "бодр" in key -> MoodBadgeStyle(
            icon = Icons.Rounded.WbSunny,
            bg = if (dark) Color(0xFF4F3412) else Color(0xFFFFE6C7),
            fg = if (dark) Color(0xFFFFD8A6) else Color(0xFF5E3000),
        )
        "фокус" in key || "focus" in key || "работ" in key || "учеб" in key -> MoodBadgeStyle(
            icon = Icons.Rounded.TrackChanges,
            bg = if (dark) Color(0xFF153852) else Color(0xFFD6ECFF),
            fg = if (dark) Color(0xFFAAD8FF) else Color(0xFF003865),
        )
        "вечер" in key || "evening" in key -> MoodBadgeStyle(
            icon = Icons.Rounded.WbTwilight,
            bg = if (dark) Color(0xFF4A2B16) else Color(0xFFFFDEC2),
            fg = if (dark) Color(0xFFFFCFA8) else Color(0xFF5D2E08),
        )
        "ноч" in key || "night" in key || "sleep" in key || "спокой" in key || "chill" in key -> MoodBadgeStyle(
            icon = Icons.Rounded.NightsStay,
            bg = if (dark) Color(0xFF282152) else Color(0xFFE0DCFF),
            fg = if (dark) Color(0xFFCFC6FF) else Color(0xFF291C66),
        )
        "drive" in key || "дорог" in key -> MoodBadgeStyle(
            icon = Icons.Rounded.DirectionsCar,
            bg = if (dark) Color(0xFF103F3C) else Color(0xFFC8F3EE),
            fg = if (dark) Color(0xFF9BECE3) else Color(0xFF004F4A),
        )
        "драйв" in key || "энерг" in key || "тренир" in key || "gym" in key || "workout" in key -> MoodBadgeStyle(
            icon = Icons.Rounded.Bolt,
            bg = if (dark) Color(0xFF541C35) else Color(0xFFFFD8E4),
            fg = if (dark) Color(0xFFFFB1CE) else Color(0xFF640E32),
        )
        else -> MoodBadgeStyle(
            icon = Icons.Rounded.MusicNote,
            bg = if (dark) Color(0xFF2B3446) else Color(0xFFE3E9F6),
            fg = if (dark) Color(0xFFC7D5F2) else Color(0xFF223354),
        )
    }
}

@Composable
private fun TrackCarousel(
    section: HomeSection,
    app: KwhaleApp,
    currentRemoteId: String?,
    onPlay: (List<ApiTrack>, Int) -> Unit,
    onMenu: (ApiTrack) -> Unit,
) {
    val tracks = section.items.mapNotNull { it.track }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexedUnique(tracks, key = { _, track -> track.id }) { index, track ->
            TrackTile(
                track = track,
                api = app.api,
                isCurrent = track.id == currentRemoteId,
                onClick = { onPlay(tracks, index) },
                onMenu = { onMenu(track) },
            )
        }
    }
}

private fun LazyListScope.TrackItems(
    section: HomeSection,
    app: KwhaleApp,
    likedOverrides: Map<String, Boolean>,
    downloadStatuses: Map<String, org.dueattendant149.kwhale.download.TrackDownloadStatus>,
    currentRemoteId: String?,
    onPlay: (List<ApiTrack>, Int) -> Unit,
    onToggleLike: (ApiTrack) -> Unit,
    onMenu: (ApiTrack) -> Unit,
) {
    val tracks = section.items.mapNotNull { it.track }
    itemsIndexedUnique(tracks, key = { index, track -> "${track.id}-$index" }) { index, track ->
        TrackRow(
            track = track,
            api = app.api,
            liked = app.reactions.isLiked(track.id, track.isLiked, likedOverrides),
            isCurrent = track.id == currentRemoteId,
            groupedShape = groupedItemShape(index, tracks.size),
            downloadStatus = downloadStatuses[track.id],
            onClick = { onPlay(tracks, index) },
            onToggleLike = { onToggleLike(track) },
            onOverflow = { onMenu(track) },
            modifier = Modifier.animateItem(),
        )
    }
}

@Composable
private fun HomeSkeleton() {
    org.dueattendant149.kwhale.design.KwhaleCenteredLoading()
}

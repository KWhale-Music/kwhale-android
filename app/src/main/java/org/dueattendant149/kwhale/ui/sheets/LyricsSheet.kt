package org.dueattendant149.kwhale.ui.sheets

import org.dueattendant149.kwhale.util.suspendRunCatching

import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import org.dueattendant149.kwhale.ui.components.KwhaleSnackbarHost
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import org.dueattendant149.kwhale.player.PlaybackPosition
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.model.Track
import org.dueattendant149.kwhale.network.model.LyricsLine
import org.dueattendant149.kwhale.ui.components.EmptyState
import org.dueattendant149.kwhale.ui.components.ErrorState

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LyricsSheet(
    app: KwhaleApp,
    track: Track,
    positionFlow: StateFlow<PlaybackPosition>,
    onDismiss: () -> Unit,
) {
    val position by positionFlow.collectAsStateWithLifecycle()
    val positionMs = position.positionMs
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var lines by remember(track.id) { mutableStateOf<List<LyricsLine>>(emptyList()) }
    var plain by remember(track.id) { mutableStateOf<String?>(null) }
    var loading by remember(track.id) { mutableStateOf(true) }
    var error by remember(track.id) { mutableStateOf(false) }
    var followPlayback by remember(track.id) { mutableStateOf(true) }
    val listState = rememberLazyListState()

    fun loadLyrics() {
        val remoteId = track.remoteId
        if (remoteId == null) {
            loading = false
            error = false
            return
        }
        loading = true
        error = false
        scope.launch {
            suspendRunCatching { app.api.lyrics(remoteId) }
                .onSuccess { lyrics ->
                    lines = lyrics.synced.filter { it.text.isNotBlank() }
                    plain = lyrics.plain
                    error = false
                    loading = false
                }
                .onFailure {
                    error = true
                    loading = false
                }
        }
    }

    LaunchedEffect(track.id) {
        loadLyrics()
    }

    val activeIndex = remember(lines, positionMs) {
        if (lines.isEmpty()) -1 else lines.indexOfLast { it.startMs <= positionMs }
    }

    val isDragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(isDragged) {
        if (isDragged) {
            followPlayback = false
        }
    }

    LaunchedEffect(activeIndex, followPlayback) {
        if (followPlayback && activeIndex in lines.indices) {
            // Karaoke comfort band: only re-centre when the active line drifts
            // out of the middle half of the viewport. Re-centring on every line
            // change was the «дёргаются» bug.
            val viewport = listState.layoutInfo.viewportSize.height
            val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex }
            val topBand = viewport / 4
            val bottomBand = viewport * 3 / 4
            val outOfBand = item == null ||
                item.offset < topBand || item.offset + item.size > bottomBand
            if (outOfBand && viewport > 0) {
                runCatching {
                    listState.animateScrollToItem(activeIndex, scrollOffset = -(viewport / 3))
                }
            }
        }
    }

    val fullText = remember(lines, plain) {
        when {
            lines.isNotEmpty() -> lines.joinToString("\n") { it.text }
            !plain.isNullOrBlank() -> plain.orEmpty()
            else -> ""
        }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Nearly full-screen panel: the old 560dp cap made the sheet look
                // half-open and cut the last lines at the rounded corners.
                .fillMaxHeight(0.86f)
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KwhaleSpacing.gutter, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Текст песни",
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                    )
                    Text(
                        text = "${track.title} · ${track.artist}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (fullText.isNotEmpty()) {
                    FilledTonalIconButton(onClick = {
                        clipboard.setText(AnnotatedString(fullText))
                        scope.launch { snackbarHostState.showSnackbar("Текст скопирован") }
                    }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Копировать текст")
                    }
                    Spacer(Modifier.width(6.dp))
                    FilledTonalIconButton(onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "${track.artist} — ${track.title}\n\n$fullText")
                        }
                        context.startActivity(Intent.createChooser(intent, "Поделиться текстом"))
                    }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Поделиться текстом")
                    }
                }
            }

            when {
                loading -> {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        org.dueattendant149.kwhale.design.KwhaleLoadingIndicator()
                    }
                }
                error -> {
                    ErrorState(
                        message = "Не удалось загрузить текст",
                        onRetry = { loadLyrics() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                lines.isNotEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    ) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(vertical = 80.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = KwhaleSpacing.gutter),
                        ) {
                            itemsIndexed(
                                items = lines,
                                key = { index, line -> "${line.startMs}:$index" },
                                contentType = { _, _ -> "lyric_line" },
                            ) { index, line ->
                                val active = index == activeIndex
                                // Same type style for every line — changing the font
                                // size on activation re-laid out the whole list and
                                // made the text jump («дёргаются»). Colour + a small
                                // spring scale carry the highlight instead.
                                val lineColor by animateColorAsState(
                                    targetValue = if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    animationSpec = tween(220),
                                    label = "lyricColor",
                                )
                                val lineScale by animateFloatAsState(
                                    targetValue = if (active) 1.06f else 1f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessLow,
                                    ),
                                    label = "lyricScale",
                                )
                                Text(
                                    text = line.text,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = lineColor,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer {
                                            scaleX = lineScale
                                            scaleY = lineScale
                                        }
                                        .clickable {
                                            followPlayback = true
                                            app.player.seekTo(line.startMs)
                                        }
                                        .padding(vertical = 8.dp),
                                )
                            }
                        }

                        if (!followPlayback && activeIndex in lines.indices) {
                            FilledTonalButton(
                                onClick = {
                                    followPlayback = true
                                    scope.launch {
                                        val viewport = listState.layoutInfo.viewportSize.height
                                        val centerOffset = if (viewport > 0) -(viewport / 3) else 0
                                        runCatching {
                                            listState.animateScrollToItem(activeIndex, scrollOffset = centerOffset)
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 12.dp),
                            ) {
                                Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("К текущей строке")
                            }
                        }
                    }
                }
                !plain.isNullOrBlank() -> {
                    Text(
                        text = plain.orEmpty(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(KwhaleSpacing.gutter)
                            .verticalScroll(rememberScrollState()),
                    )
                }
                else -> {
                    EmptyState(
                        title = "Текст пока недоступен",
                        message = "Для этого трека синхронизированный или обычный текст ещё не добавлен",
                        icon = Icons.Rounded.Lyrics,
                    )
                }
            }
        }

        KwhaleSnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

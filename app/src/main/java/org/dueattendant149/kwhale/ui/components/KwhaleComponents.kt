package org.dueattendant149.kwhale.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import org.dueattendant149.kwhale.ui.player.EqualizerIndicator
import org.dueattendant149.kwhale.ui.player.FastStackBlurTransformation
import org.dueattendant149.kwhale.design.KwhaleCoverPalette
import org.dueattendant149.kwhale.design.KwhaleMotion
import org.dueattendant149.kwhale.design.KwhalePlural
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.design.rememberReducedMotionEnabled
import org.dueattendant149.kwhale.network.KwhaleApi
import org.dueattendant149.kwhale.network.model.Album
import org.dueattendant149.kwhale.network.model.Artist
import org.dueattendant149.kwhale.network.model.Banner
import org.dueattendant149.kwhale.network.model.Playlist
import org.dueattendant149.kwhale.network.model.Track as ApiTrack

val LocalSnackbarHost = staticCompositionLocalOf<SnackbarHostState?> { null }

fun formatDuration(ms: Long): String {
    val total = (ms / 1000L).toInt().coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

fun ApiTrack.artistLine(): String =
    artists.joinToString(", ") { it.name }.ifBlank { "Неизвестный артист" }

/** First real artist of a track (skip source-less "unknown-" rows). */
fun ApiTrack.primaryArtistId(): String? =
    artists.firstOrNull { !it.id.startsWith("unknown-") && it.name.isNotBlank() }?.id

/** First real artist of an album. */
fun Album.primaryArtistId(): String? =
    artists.firstOrNull { !it.id.startsWith("unknown-") && it.name.isNotBlank() }?.id

/**
 * Release-type label for album cards: «Сингл» / «EP» / «Сборник» / «Концерт».
 * Plain albums get no label — they are the default, and the label exists to
 * make singles and EPs stand out (the «не отличить сингл от альбома» feedback).
 */
fun albumTypeLabel(album: Album): String? = when (album.type?.lowercase()) {
    "single" -> "Сингл"
    "ep" -> "EP"
    "compilation" -> "Сборник"
    "live" -> "Концерт"
    "album" -> null
    else -> when {
        album.trackCount in 1..2 -> "Сингл"
        album.trackCount in 3..6 -> "EP"
        else -> null
    }
}

/** Singles/EPs belong on their own shelf, away from full albums. */
fun isSingleLike(album: Album): Boolean {
    return when (album.type?.lowercase()) {
        "single", "ep" -> true
        "album", "compilation", "live" -> false
        else -> album.trackCount in 1..6
    }
}

/**
 * Cover URL helpers.
 *
 * The API answers `placeholder` for rows without artwork; requesting it made the
 * client download a generated grey square and paint it over the real fallback.
 * Returning null instead lets [CoverArt] draw the gradient + initial plate.
 */
private const val PLACEHOLDER_IMAGE_ID = "placeholder"

private fun imageIdOrNull(id: String?): String? =
    id?.takeIf { it.isNotBlank() && it != PLACEHOLDER_IMAGE_ID }

fun ApiTrack.imageUrl(api: KwhaleApi, size: String = "md"): String? =
    // Fall back to the album artwork: the API frequently sends `placeholder`
    // for the track while the album row carries a real image (e.g. SoundCloud
    // uploads where only the album art was scraped).
    (imageIdOrNull(cover?.id) ?: imageIdOrNull(album?.cover?.id))
        ?.let { api.imageUrl(it, size) }

fun Album.imageUrl(api: KwhaleApi, size: String = "md"): String? =
    imageIdOrNull(cover?.id)?.let { api.imageUrl(it, size) }

fun Playlist.imageUrl(api: KwhaleApi, size: String = "md"): String? =
    imageIdOrNull(cover?.id)?.let { api.imageUrl(it, size) }

fun Artist.imageUrl(api: KwhaleApi, size: String = "md"): String? =
    imageIdOrNull(avatar?.id)?.let { api.imageUrl(it, size) }

/** Stable gradient seed for a cover-less entity. */
fun ApiTrack.coverSeed(): String = title.ifBlank { artistLine() }

fun Album.coverSeed(): String = title

fun Playlist.coverSeed(): String = title

fun Artist.coverSeed(): String = name

/** Checks Android developer/accessibility setting to disable non-essential infinite animations. */
@Composable
fun rememberWindowWidthDp(): Int {
    val containerWidthPx = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width
    val density = androidx.compose.ui.platform.LocalDensity.current
    return if (containerWidthPx > 0) {
        with(density) { containerWidthPx.toDp().value.toInt() }
    } else {
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    }
}

@Composable
private fun isDarkTheme(): Boolean = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/**
 * Subtle press feedback shared by rows and cards.
 *
 * The ripple alone is easy to miss on a dense list; a 3% scale makes the
 * touch target feel physical without the "bouncy toy" effect.
 */
@Composable
fun Modifier.pressScale(interactionSource: MutableInteractionSource): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "pressScale",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Cover thumbnail with a designed fallback.
 *
 * Three states, all deliberate:
 *  1. artwork available -> fades in over the plate (no white flash);
 *  2. no artwork        -> brand gradient + first letter of [seed];
 *  3. loading           -> plate only, so the grid never jumps.
 */
/** M3 Expressive grouped card corner geometry (`20dp` outer, `4dp` inner). */
fun groupedItemShape(index: Int, count: Int): RoundedCornerShape = when {
    count <= 1 -> RoundedCornerShape(20.dp)
    index <= 0 -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
    index >= count - 1 -> RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
    else -> RoundedCornerShape(4.dp)
}

@Composable
fun CoverArt(
    imageUrl: String?,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
    iconSize: Int = 20,
    seed: String = "",
    showInitial: Boolean = true,
    titleText: String? = null,
    contentDescription: String? = null,
    decodeSizeDp: Dp? = null,
) {
    val dark = isDarkTheme()
    val onGradient = remember(seed, dark) { KwhaleCoverPalette.onGradient(seed, dark) }

    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier.clearAndSetSemantics {}
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(semanticsModifier),
        contentAlignment = Alignment.Center,
    ) {
        @Composable
        fun FallbackCover() {
            org.dueattendant149.kwhale.design.ProceduralCoverArt(
                seed = seed,
                dark = dark,
                modifier = Modifier.matchParentSize(),
            )
            if (showInitial && !titleText.isNullOrBlank()) {
                Text(
                    text = titleText,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    color = onGradient,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (imageUrl.isNullOrBlank()) {
            FallbackCover()
        } else {
            val context = androidx.compose.ui.platform.LocalContext.current
            val density = LocalDensity.current
            val targetDp = decodeSizeDp ?: when {
                iconSize <= 22 -> 72.dp
                iconSize <= 32 -> 160.dp
                else -> 360.dp
            }
            val decodePx = remember(targetDp, density) { with(density) { targetDp.roundToPx().coerceAtLeast(48) } }
            val effectiveUrl = remember(imageUrl, iconSize) {
                if (iconSize <= 48 && imageUrl.contains("/images/") && imageUrl.contains("size=lg")) {
                    imageUrl.replace("size=lg", "size=sm")
                } else {
                    imageUrl
                }
            }
            val smPlaceholderKey = remember(effectiveUrl) {
                if (effectiveUrl.contains("/images/") && effectiveUrl.contains("size=lg")) {
                    effectiveUrl.replace("size=lg", "size=sm")
                } else {
                    null
                }
            }
            val request = remember(effectiveUrl, smPlaceholderKey, decodePx) {
                ImageRequest.Builder(context)
                    .data(effectiveUrl)
                    .size(decodePx)
                    .precision(Precision.INEXACT)
                    .allowRgb565(true)
                    .apply {
                        if (smPlaceholderKey != null) {
                            placeholderMemoryCacheKey(smPlaceholderKey)
                        }
                    }
                    .crossfade(false)
                    .build()
            }
            var imageFailed by remember(effectiveUrl) { androidx.compose.runtime.mutableStateOf(false) }
            var retryAttempt by remember(effectiveUrl) { androidx.compose.runtime.mutableIntStateOf(0) }
            LaunchedEffect(imageFailed, retryAttempt, effectiveUrl) {
                if (imageFailed && retryAttempt < 2) {
                    val waitMs = if (retryAttempt == 0) 4_000L else 12_000L
                    kotlinx.coroutines.delay(waitMs)
                    retryAttempt += 1
                    imageFailed = false
                }
            }
            val retryRequest = remember(request, retryAttempt) {
                if (retryAttempt == 0) {
                    request
                } else {
                    request.newBuilder()
                        .setParameter("retry", retryAttempt, memoryCacheKey = null)
                        .build()
                }
            }
            if (imageFailed) {
                FallbackCover()
            } else {
                FallbackCover()
                AsyncImage(
                    model = retryRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onError = { imageFailed = true },
                    onSuccess = { imageFailed = false },
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
    }
}

/**
 * Shimmer plate used while a list loads.
 *
 * Replaces bare `CircularProgressIndicator` screens: the layout keeps its final
 * shape so content does not jump into place when data arrives.
 */
@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
) {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    if (rememberReducedMotionEnabled()) {
        Box(modifier.clip(shape).background(base))
        return
    }
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerProgress",
    )
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest

    Box(
        modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(base, highlight, base),
                    start = Offset(progress * 720f - 360f, 0f),
                    end = Offset(progress * 720f, 260f),
                ),
            ),
    )
}

/** Skeleton for a [TrackRow] list. */
@Composable
fun TrackRowSkeleton(modifier: Modifier = Modifier, withNumber: Boolean = false) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = KwhaleSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (withNumber) {
            ShimmerBox(Modifier.width(26.dp).height(12.dp), MaterialTheme.shapes.extraSmall)
            Spacer(Modifier.width(KwhaleSpacing.xs))
        }
        ShimmerBox(Modifier.size(KwhaleSpacing.cover), RoundedCornerShape(12.dp))
        Spacer(Modifier.width(KwhaleSpacing.sm))
        Column(Modifier.weight(1f)) {
            ShimmerBox(Modifier.fillMaxWidth(0.62f).height(14.dp), MaterialTheme.shapes.extraSmall)
            Spacer(Modifier.height(6.dp))
            ShimmerBox(Modifier.fillMaxWidth(0.38f).height(11.dp), MaterialTheme.shapes.extraSmall)
        }
    }
}

/** Skeleton for horizontal card carousels. */
@Composable
fun CardCarouselSkeleton(modifier: Modifier = Modifier, cardWidth: Int = 140, count: Int = 3) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(KwhaleSpacing.sm),
    ) {
        repeat(count) {
            Column(Modifier.width(cardWidth.dp)) {
                ShimmerBox(Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(16.dp))
                Spacer(Modifier.height(KwhaleSpacing.xs))
                ShimmerBox(Modifier.fillMaxWidth(0.8f).height(12.dp), MaterialTheme.shapes.extraSmall)
                Spacer(Modifier.height(5.dp))
                ShimmerBox(Modifier.fillMaxWidth(0.55f).height(10.dp), MaterialTheme.shapes.extraSmall)
            }
        }
    }
}

/**
 * Pull-to-refresh wrapper using Material 3 Expressive [PullToRefreshDefaults.LoadingIndicator].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KwhalePullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = state,
        modifier = modifier,
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                state = state,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
        content = content,
    )
}

/**
 * Straight thick rounded-cap Material 3 Expressive linear progress bar (no wavy lines).
 */
@Composable
fun KwhaleLinearProgress(
    modifier: Modifier = Modifier,
    progress: (() -> Float)? = null,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    if (progress != null) {
        LinearProgressIndicator(
            progress = { progress().coerceIn(0f, 1f) },
            modifier = modifier
                .fillMaxWidth()
                .height(6.dp),
            color = color,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round,
            drawStopIndicator = {},
            gapSize = 0.dp,
        )
    } else {
        LinearProgressIndicator(
            modifier = modifier
                .fillMaxWidth()
                .height(6.dp),
            color = color,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    topPadding: androidx.compose.ui.unit.Dp = KwhaleSpacing.xl,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = topPadding, bottom = KwhaleSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmallEmphasized.copy(
                letterSpacing = (-0.3).sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (action != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(
                    action,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * One track line.
 *
 * Duration moved from its own column into the subtitle so the row keeps two
 * 48 dp touch targets (like / overflow) without squeezing the title on a 360 dp
 * screen. The like button animates on press instead of snapping.
 */
@Composable
fun TrackRow(
    track: ApiTrack,
    api: KwhaleApi,
    liked: Boolean,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onOverflow: () -> Unit,
    modifier: Modifier = Modifier,
    number: Int? = null,
    showCover: Boolean = true,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    showLikeButton: Boolean = true,
    groupedShape: Shape? = null,
    onArtistClick: (() -> Unit)? = null,
    downloadStatus: org.dueattendant149.kwhale.download.TrackDownloadStatus? = null,
) {
    val titleColor = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    val interaction = remember { MutableInteractionSource() }
    val rowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = interaction,
                    indication = LocalIndication.current,
                    onClick = onClick,
                )
                .semantics(mergeDescendants = true) {}
                .padding(
                    start = if (groupedShape != null) 12.dp else 0.dp,
                    end = if (groupedShape != null) 4.dp else 0.dp,
                    top = 8.dp,
                    bottom = 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (number != null) {
                Box(modifier = Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                    if (isCurrent && isPlaying) {
                        EqualizerIndicator(color = MaterialTheme.colorScheme.primary, bars = 2)
                    } else {
                        Text(
                            text = number.toString(),
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = if (isCurrent) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
            }
            if (showCover) {
                CoverArt(
                    imageUrl = track.imageUrl(api, size = "sm"),
                    modifier = Modifier.size(KwhaleSpacing.cover),
                    shape = RoundedCornerShape(12.dp),
                    iconSize = 20,
                    decodeSizeDp = 72.dp,
                    seed = track.coverSeed(),
                )
                Spacer(Modifier.width(KwhaleSpacing.sm))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                        ),
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (track.explicit) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shape = MaterialTheme.shapes.extraSmall,
                        ) {
                            Text(
                                text = "E",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                    .semantics { contentDescription = "Ненормативная лексика" },
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = track.artistLine(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (onArtistClick != null) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (onArtistClick != null) {
                            Modifier
                                .weight(1f, fill = false)
                                .clip(MaterialTheme.shapes.extraSmall)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = LocalIndication.current,
                                    onClickLabel = "Открыть исполнителя",
                                    onClick = onArtistClick,
                                )
                        } else {
                            Modifier.weight(1f, fill = false)
                        },
                    )
                    if (track.durationMs > 0) {
                        Text(
                            text = " · ${formatDuration(track.durationMs)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = if (downloadStatus is org.dueattendant149.kwhale.download.TrackDownloadStatus.Downloaded) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
                    when (downloadStatus) {
                        is org.dueattendant149.kwhale.download.TrackDownloadStatus.Downloaded -> {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = "Скачано",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        org.dueattendant149.kwhale.download.TrackDownloadStatus.Queued -> {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = "В очереди загрузки",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        is org.dueattendant149.kwhale.download.TrackDownloadStatus.Downloading -> {
                            Spacer(Modifier.width(6.dp))
                            CircularProgressIndicator(
                                progress = { (downloadStatus.progressPercent / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "${downloadStatus.progressPercent}%",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                        org.dueattendant149.kwhale.download.TrackDownloadStatus.Failed -> {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Ошибка загрузки",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        else -> Unit
                    }
                }
            }
            if (isCurrent && isPlaying && number == null) {
                EqualizerIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
            if (showLikeButton) {
                LikeIconButton(liked = liked, onClick = onToggleLike)
            }
            IconButton(onClick = onOverflow) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = "Ещё",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (groupedShape != null) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 1.dp),
            shape = groupedShape,
            color = if (isCurrent) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ) {
            rowContent()
        }
    } else {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium),
        ) {
            rowContent()
        }
    }
}

/** Heart with a spring press animation, shared by rows, menu and player. */
@Composable
fun LikeIconButton(
    liked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Int = 22,
) {
    val reducedMotion = rememberReducedMotionEnabled()
    // Liking applies a force: the heart pops up and settles with the shared
    // spring. Un-liking and re-rendering stay still; reduced motion disables
    // the pop entirely (direct feedback, no bounce).
    val pop = remember { Animatable(1f) }
    var firstRun by remember { mutableStateOf(true) }
    LaunchedEffect(liked) {
        if (firstRun) {
            firstRun = false
            return@LaunchedEffect
        }
        if (reducedMotion || !liked) return@LaunchedEffect
        pop.animateTo(1.28f, KwhaleMotion.springy())
        pop.animateTo(1f, KwhaleMotion.springy())
    }
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            imageVector = if (liked) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = if (liked) "Убрать из любимых" else "В любимые",
            tint = if (liked) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(size.dp)
                .graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackTile(
    track: ApiTrack,
    api: KwhaleApi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    onMenu: (() -> Unit)? = null,
    onArtistClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .width(132.dp)
            .combinedClickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
                onLongClick = onMenu,
            )
            .semantics(mergeDescendants = true) {
                if (onMenu != null) {
                    customActions = listOf(
                        CustomAccessibilityAction("Меню трека") {
                            onMenu()
                            true
                        },
                    )
                }
            },
    ) {
        CoverArt(
            imageUrl = track.imageUrl(api),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            shape = RoundedCornerShape(16.dp),
            iconSize = 28,
            seed = track.coverSeed(),
        )
        Spacer(Modifier.height(KwhaleSpacing.xs))
        Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall,
            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = track.artistLine(),
            style = MaterialTheme.typography.bodySmall,
            color = if (onArtistClick != null) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (onArtistClick != null) {
                Modifier
                    .clip(MaterialTheme.shapes.extraSmall)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = LocalIndication.current,
                        onClickLabel = "Открыть исполнителя",
                        onClick = onArtistClick,
                    )
            } else Modifier,
        )
    }
}

@Composable
fun AlbumCard(
    album: Album,
    api: KwhaleApi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Int = 140,
    fillWidth: Boolean = false,
    onArtistClick: (() -> Unit)? = null,
) {
    AlbumCard(
        title = album.title,
        artist = album.artists.joinToString(", ") { it.name }.ifBlank { "Альбом" },
        coverUrl = album.imageUrl(api),
        seed = album.coverSeed(),
        onClick = onClick,
        modifier = modifier,
        width = width,
        fillWidth = fillWidth,
        badge = albumTypeLabel(album),
        onArtistClick = onArtistClick,
    )
}

@Composable
fun AlbumCard(
    title: String,
    artist: String,
    coverUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Int = 140,
    fillWidth: Boolean = false,
    seed: String = "",
    coverTitle: String? = null,
    badge: String? = null,
    onArtistClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val sizeModifier = if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(width.dp)
    Column(
        modifier = modifier
            .then(sizeModifier)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
            ),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            CoverArt(
                imageUrl = coverUrl,
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(16.dp),
                iconSize = 28,
                decodeSizeDp = 160.dp,
                seed = seed.ifBlank { title },
                titleText = coverTitle,
            )
            if (badge != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(KwhaleSpacing.xs))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = artist,
            style = MaterialTheme.typography.bodySmall,
            color = if (onArtistClick != null) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (onArtistClick != null) {
                Modifier
                    .clip(MaterialTheme.shapes.extraSmall)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = LocalIndication.current,
                        onClickLabel = "Открыть исполнителя",
                        onClick = onArtistClick,
                    )
            } else Modifier,
        )
    }
}

@Composable
fun PlaylistCard(
    playlist: Playlist,
    api: KwhaleApi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Int = 140,
    fillWidth: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val sizeModifier = if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(width.dp)
    Column(
        modifier = modifier
            .then(sizeModifier)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
            ),
    ) {
        CoverArt(
            imageUrl = playlist.imageUrl(api),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            shape = RoundedCornerShape(16.dp),
            iconSize = 28,
            decodeSizeDp = 160.dp,
            seed = playlist.coverSeed(),
            titleText = playlist.title,
        )
        Spacer(Modifier.height(KwhaleSpacing.xs))
        Text(
            text = playlist.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = KwhalePlural.tracks(playlist.trackCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
fun ArtistCard(
    artist: Artist,
    api: KwhaleApi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Int = 96,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .width(size.dp)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CoverArt(
            imageUrl = artist.imageUrl(api),
            modifier = Modifier.size(size.dp),
            shape = CircleShape,
            iconSize = 28,
            seed = artist.coverSeed(),
        )
        Spacer(Modifier.height(KwhaleSpacing.xs))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun BannerCard(
    banner: Banner,
    api: KwhaleApi,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit = {},
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(24.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp),
        ) {
            CoverArt(
                imageUrl = imageIdOrNull(banner.image?.id)?.let { api.imageUrl(it, "lg") },
                modifier = Modifier.matchParentSize(),
                shape = RoundedCornerShape(0.dp),
                iconSize = 40,
                seed = banner.title,
                showInitial = false,
            )
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(KwhaleSpacing.md),
            ) {
                Text(
                    text = banner.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                banner.subtitle?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun BlurredCoverBackground(
    imageUrl: String?,
    modifier: Modifier = Modifier,
    seed: String = "",
) {
    val dark = isDarkTheme()
    if (imageUrl.isNullOrBlank()) {
        Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
        return
    }
    Box(modifier.fillMaxSize()) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val smallUrl = remember(imageUrl) {
            if (imageUrl.contains("/images/") && imageUrl.contains("size=lg")) {
                imageUrl.replace("size=lg", "size=sm")
            } else {
                imageUrl
            }
        }
        val request = remember(smallUrl) {
            ImageRequest.Builder(context)
                .data(smallUrl)
                .size(64)
                .precision(Precision.INEXACT)
                .transformations(FastStackBlurTransformation(radius = 6, passes = 2))
                .crossfade(false)
                .build()
        }
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    if (dark) MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                    else MaterialTheme.colorScheme.surface.copy(alpha = 0.80f),
                ),
        )
    }
}

@Composable
fun EmptyState(
    title: String,
    message: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Rounded.MusicNote,
    secondaryAction: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(KwhaleSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(40.dp),
                )
            }
        }
        Spacer(Modifier.height(KwhaleSpacing.lg))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null && onAction != null) {
            Spacer(Modifier.height(KwhaleSpacing.lg))
            Button(shape = CircleShape, onClick = onAction) {
                Text(action)
            }
        }
        if (secondaryAction != null && onSecondaryAction != null) {
            Spacer(Modifier.height(KwhaleSpacing.xs))
            FilledTonalButton(shape = CircleShape, onClick = onSecondaryAction) {
                Text(secondaryAction)
            }
        }
    }
}

@Composable
fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryAction: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    EmptyState(
        title = "Не удалось загрузить",
        message = message,
        action = "Повторить",
        onAction = onRetry,
        modifier = modifier,
        icon = Icons.Rounded.WifiOff,
        secondaryAction = secondaryAction,
        onSecondaryAction = onSecondaryAction,
    )
}

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    org.dueattendant149.kwhale.design.KwhaleCenteredLoading(modifier = modifier)
}

data class ExpressiveSegment<T>(
    val key: T,
    val label: String,
    val icon: ImageVector? = null,
)

/**
 * Material 3 Expressive connected button group switcher.
 *
 * Replaces legacy full-width 50/50 TabRow bars and outlined FilterChips:
 * outer edges are full-pill, inactive inner corners step down cleanly to 8.dp
 * (and 4.dp on press), while the active segment springs to a full 22.dp pill
 * on a tonal secondaryContainer surface.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> ExpressiveConnectedGroup(
    options: List<ExpressiveSegment<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    equalWidth: Boolean = true,
) {
    if (options.isEmpty()) return
    val reducedMotion = rememberReducedMotionEnabled()
    val spatialSpec = if (reducedMotion) {
        androidx.compose.animation.core.snap()
    } else {
        MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.Dp>()
    }
    val effectsSpec = if (reducedMotion) {
        androidx.compose.animation.core.snap()
    } else {
        MaterialTheme.motionScheme.fastEffectsSpec<Color>()
    }
    val outerRadius = if (compact) 18.dp else 22.dp
    val innerRestRadius = if (compact) 6.dp else 8.dp
    val innerPressedRadius = 4.dp
    val height = if (compact) 40.dp else 48.dp

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, option ->
            val isSelected = option.key == selected
            val interaction = remember(option.key) { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val isFirst = index == 0
            val isLast = index == options.lastIndex

            val baseStart = if (isFirst) outerRadius else innerRestRadius
            val baseEnd = if (isLast) outerRadius else innerRestRadius
            val targetStart by animateDpAsState(
                targetValue = when {
                    isSelected -> outerRadius
                    pressed && !isFirst -> innerPressedRadius
                    else -> baseStart
                },
                animationSpec = spatialSpec,
                label = "exprStartRadius",
            )
            val targetEnd by animateDpAsState(
                targetValue = when {
                    isSelected -> outerRadius
                    pressed && !isLast -> innerPressedRadius
                    else -> baseEnd
                },
                animationSpec = spatialSpec,
                label = "exprEndRadius",
            )
            val containerColor by animateColorAsState(
                targetValue = when {
                    isSelected -> MaterialTheme.colorScheme.secondaryContainer
                    pressed -> MaterialTheme.colorScheme.surfaceContainerHighest
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                },
                animationSpec = effectsSpec,
                label = "exprContainerColor",
            )
            val contentColor by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = effectsSpec,
                label = "exprContentColor",
            )

            val shape = RoundedCornerShape(
                topStart = targetStart,
                bottomStart = targetStart,
                topEnd = targetEnd,
                bottomEnd = targetEnd,
            )
            val itemModifier = if (equalWidth) Modifier.weight(1f) else Modifier

            Surface(
                shape = shape,
                color = containerColor,
                contentColor = contentColor,
                modifier = itemModifier
                    .minimumInteractiveComponentSize()
                    .height(height)
                    .clip(shape)
                    .semantics {
                        role = Role.RadioButton
                        this.selected = isSelected
                    }
                    .clickable(
                        interactionSource = interaction,
                        indication = LocalIndication.current,
                        onClick = { onSelect(option.key) },
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = if (compact) 12.dp else 16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (option.icon != null) {
                        Icon(
                            imageVector = option.icon,
                            contentDescription = null,
                            modifier = Modifier.size(if (compact) 16.dp else 18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = option.label,
                        style = if (compact) {
                            MaterialTheme.typography.labelMedium
                        } else {
                            MaterialTheme.typography.labelLarge
                        },
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
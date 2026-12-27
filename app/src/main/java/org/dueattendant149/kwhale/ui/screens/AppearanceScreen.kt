package org.dueattendant149.kwhale.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.dueattendant149.kwhale.ui.components.KwhaleMediumTopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.dueattendant149.kwhale.design.KwhaleAccent
import org.dueattendant149.kwhale.design.KwhaleAccents
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.design.KwhaleTheme
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.design.ThemeMode
import org.dueattendant149.kwhale.design.mix
import org.dueattendant149.kwhale.ui.components.ExpressiveToggleRow

/**
 * Appearance screen.
 *
 * Two things changed from the old layout:
 *  - 129 accents used to be dumped as a 6×9 wall of unlabelled circles. They are
 *    now grouped, laid out in a horizontally scrollable strip per family, and
 *    preceded by a live preview so the choice is visible before it is made.
 *  - the selected mode chip used to be tinted with a fixed brown. It now follows
 *    the active theme's container colours, which is what the user is choosing.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun AppearanceScreen(
    currentMode: ThemeMode,
    currentAccentId: Int,
    monet: Boolean,
    onBack: () -> Unit,
    onChanged: (ThemeMode, Int, Boolean) -> Unit,
) {
    var selectedMode by remember(currentMode) { mutableStateOf(currentMode) }
    var selectedAccent by remember(currentAccentId) { mutableIntStateOf(currentAccentId) }
    var dynamicColor by remember(monet) { mutableStateOf(monet) }

    val modes = listOf(
        ThemeMode.SYSTEM to "Системная",
        ThemeMode.DARK to "Тёмная",
        ThemeMode.LIGHT to "Светлая",
        ThemeMode.AMOLED to "AMOLED",
    )

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Column(
        Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
    ) {
        KwhaleMediumTopAppBar(
            title = "Оформление",
            onBack = onBack,
            scrollBehavior = scrollBehavior,
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .align(Alignment.CenterHorizontally)
                .widthIn(max = 960.dp)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                start = KwhaleSpacing.gutter,
                end = KwhaleSpacing.gutter,
                bottom = KwhaleSpacing.xxl + LocalMiniPlayerBottomPadding.current,
            ),
        ) {
            item(contentType = "text") {
                Text(
                    text = "Режим",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = KwhaleSpacing.xs, bottom = KwhaleSpacing.xs),
                )
            }
            item(contentType = "block") {
                Column(
                    modifier = Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(KwhaleSpacing.xs),
                ) {
                    modes.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(KwhaleSpacing.xs),
                        ) {
                            pair.forEach { (mode, label) ->
                                ModeChip(
                                    label = label,
                                    selected = selectedMode == mode,
                                    onClick = {
                                        selectedMode = mode
                                        onChanged(mode, selectedAccent, dynamicColor)
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            item(contentType = "block") {
                ExpressiveToggleRow(
                    title = "Динамический цвет",
                    subtitle = "Цвета из системных обоев (Android 12+)",
                    checked = dynamicColor,
                    onCheckedChange = {
                        dynamicColor = it
                        onChanged(selectedMode, selectedAccent, it)
                    },
                    modifier = Modifier.padding(top = KwhaleSpacing.md),
                )
            }

            // ── live preview ─────────────────────────────────────────────────
            item(contentType = "text") {
                Text(
                    text = "Предпросмотр",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = KwhaleSpacing.lg, bottom = KwhaleSpacing.xs),
                )
            }
            item(contentType = "block") {
                AppearancePreview(
                    mode = selectedMode,
                    accent = KwhaleAccents.byId(selectedAccent),
                    monet = dynamicColor,
                )
            }

            if (dynamicColor) {
                item(contentType = "text") {
                    Text(
                        text = "Включён динамический цвет — выбор акцента отключит его автоматически",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = KwhaleSpacing.sm),
                    )
                }
            }

            // ── accents, grouped ─────────────────────────────────────────────
            AccentFamilies.forEach { family ->
                item(contentType = "text") {
                    Text(
                        text = family.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = KwhaleSpacing.lg, bottom = KwhaleSpacing.xs),
                    )
                }
                item(contentType = "carousel") {
                    LazyRow(
                        modifier = Modifier
                            .selectableGroup()
                            .alpha(if (dynamicColor) 0.72f else 1f),
                        horizontalArrangement = Arrangement.spacedBy(KwhaleSpacing.sm),
                        contentPadding = PaddingValues(vertical = KwhaleSpacing.xxs),
                    ) {
                        items(family.accents, key = { it.id }) { accent ->
                            AccentSwatch(
                                accent = accent,
                                selected = !dynamicColor && accent.id == selectedAccent,
                                onClick = {
                                    selectedAccent = accent.id
                                    dynamicColor = false
                                    onChanged(selectedMode, selectedAccent, false)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Mode chip with spring-animated selection.
 *
 * A plain FilterChip could not express "this is the active surface colour"
 * without borrowing the primary colour, which clashed with the accent list.
 */
@Composable
private fun ModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = spring(),
        label = "modeContainer",
    )
    val contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        modifier = modifier
            .clip(CircleShape)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        shape = CircleShape,
        color = container,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 44.dp)
                .padding(horizontal = KwhaleSpacing.md, vertical = KwhaleSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

/** Round accent swatch with animated tonal ring. */
@Composable
private fun AccentSwatch(accent: KwhaleAccent, selected: Boolean, onClick: () -> Unit) {
    val outerSize by animateDpAsState(
        targetValue = if (selected) 52.dp else 46.dp,
        animationSpec = spring(),
        label = "swatchSize",
    )
    val ringColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        animationSpec = spring(),
        label = "swatchRingColor",
    )

    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .semantics { contentDescription = accent.name }
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(outerSize)
                .clip(CircleShape)
                .background(ringColor)
                .padding(5.dp)
                .clip(CircleShape)
                .background(accent.color),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    tint = if (accent.color.luminance() > 0.55f) Color.Black else Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Miniature of the real player: rendered under the user's selected theme
 * (brightness + accent or dynamic wallpaper palette) so the preview stays truthful.
 */
@Composable
private fun AppearancePreview(
    mode: ThemeMode,
    accent: KwhaleAccent,
    monet: Boolean,
) {
    KwhaleTheme(mode = mode, accent = accent, monet = monet) {
        val scheme = MaterialTheme.colorScheme
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = scheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(KwhaleSpacing.md)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(scheme.primary, scheme.primary.mix(Color.Black, 0.45f)),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = scheme.onPrimary,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Spacer(Modifier.width(KwhaleSpacing.sm))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Ночной эфир",
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                        )
                        Text(
                            "Мира Ким",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(KwhaleSpacing.xs))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(scheme.surfaceContainerHighest),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(0.42f)
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(scheme.primary),
                            )
                        }
                    }
                    Spacer(Modifier.width(KwhaleSpacing.sm))
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(scheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Pause,
                            contentDescription = null,
                            tint = scheme.onPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.height(KwhaleSpacing.sm))
                Row(horizontalArrangement = Arrangement.spacedBy(KwhaleSpacing.xs)) {
                    listOf("Слушать", "В очередь").forEachIndexed { index, label ->
                        Surface(
                            shape = CircleShape,
                            color = if (index == 0) scheme.primary else scheme.secondaryContainer,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (index == 0) scheme.onPrimary else scheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ── accent families ────────────────────────────────────────────────────────
// Hand-grouped so 129 swatches read as a palette instead of noise. Order
// inside a family follows the catalogue, so ids stay stable.

internal data class AccentFamily(val title: String, val accents: List<KwhaleAccent>)

internal val AccentFamilies: List<AccentFamily> = run {
    val all = KwhaleAccents.all
    fun pick(vararg ids: Int): List<KwhaleAccent> =
        ids.toList().mapNotNull { id -> all.firstOrNull { it.id == id } }

    listOf(
        AccentFamily(
            "Базовые",
            pick(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16),
        ),
        AccentFamily(
            "iOS",
            pick(17, 18, 19),
        ),
        AccentFamily(
            "Тёплые",
            all.filter { it.id in 20..45 && it.color.isWarm() },
        ),
        AccentFamily(
            "Холодные",
            all.filter { it.id in 20..45 && !it.color.isWarm() },
        ),
        AccentFamily(
            "Природа",
            all.filter { it.id in 46..75 },
        ),
        AccentFamily(
            "Сообщество",
            all.filter { it.id in 76..105 },
        ),
        AccentFamily(
            "Системные",
            all.filter { it.id >= 106 },
        ),
    ).filter { it.accents.isNotEmpty() }
}

private fun Color.isWarm(): Boolean {
    val maxC = maxOf(red, green, blue)
    val minC = minOf(red, green, blue)
    val delta = maxC - minC
    val hue = when {
        delta <= 0.0001f -> 0f
        maxC == red -> 60f * (((green - blue) / delta) % 6f)
        maxC == green -> 60f * (((blue - red) / delta) + 2f)
        else -> 60f * (((red - green) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    return hue < 90f || hue > 300f
}

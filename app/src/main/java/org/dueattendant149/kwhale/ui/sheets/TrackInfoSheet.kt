package org.dueattendant149.kwhale.ui.sheets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.network.model.Track as ApiTrack
import org.dueattendant149.kwhale.network.model.TrackInfo as ApiTrackInfo
import org.dueattendant149.kwhale.ui.components.ErrorState
import org.dueattendant149.kwhale.ui.components.ExpressiveSectionTitle

/**
 * «О треке»: metadata, measured audio quality (track_quality) and sources
 * arranged in grouped M3 Expressive tonal cards.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TrackInfoSheet(
    app: KwhaleApp,
    track: ApiTrack,
    onDismiss: () -> Unit,
) {
    var info by remember(track.id) { mutableStateOf<ApiTrackInfo?>(null) }
    var failed by remember(track.id) { mutableStateOf(false) }

    LaunchedEffect(track.id, failed) {
        if (failed) return@LaunchedEffect
        runCatching { app.api.trackInfo(track.id) }
            .onSuccess { info = it; failed = false }
            .onFailure { failed = true }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = KwhaleSpacing.gutter)
            .padding(bottom = 28.dp),
    ) {
        Text(
            text = "О треке",
            style = MaterialTheme.typography.headlineSmallEmphasized,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        when {
            failed -> ErrorState(
                message = "Не удалось загрузить сведения о треке",
                onRetry = {
                    failed = false
                    info = null
                },
                modifier = Modifier.fillMaxWidth(),
            )
            info == null -> org.dueattendant149.kwhale.design.KwhaleLoadingIndicator(
                modifier = Modifier.padding(vertical = 24.dp),
            )
            else -> {
                val data = info ?: return@Column
                val meta = data.track
                val generalRows = buildList {
                    add("Название" to meta.title)
                    add("Исполнитель" to meta.artists.joinToString(", ") { it.name }.ifBlank { "—" })
                    meta.album?.let { add("Альбом" to it.title) }
                    meta.year?.let { add("Год" to it.toString()) }
                    meta.genre?.let { add("Жанр" to it.name) }
                    data.isrc?.let { add("ISRC" to it) }
                    add("Длительность" to formatDuration(data.quality?.measuredDurationMs ?: meta.durationMs))
                }
                ExpressiveSectionTitle("Общее", modifier = Modifier.padding(top = 4.dp))
                InfoGroupCard(generalRows)

                val quality = data.quality
                val audioRows = if (quality != null) {
                    buildList {
                        val format = buildString {
                            append(quality.codec?.uppercase() ?: "—")
                            if (quality.lossless) append(" · lossless")
                        }
                        add("Формат" to format)
                        quality.bitrateKbps?.let { add("Битрейт" to "$it кбит/с") }
                        quality.sampleRate?.let { add("Частота" to "${it / 1000} кГц") }
                        quality.bitDepth?.let { add("Разрядность" to "$it бит") }
                        quality.channels?.let {
                            add(
                                "Каналы" to when (it) {
                                    1 -> "моно"
                                    2 -> "стерео"
                                    else -> "$it"
                                },
                            )
                        }
                        quality.bytes?.takeIf { it > 0 }?.let { add("Размер" to formatBytes(it)) }
                        quality.error?.let { add("Проблема" to it) }
                    }
                } else {
                    listOf("Качество" to "файл ещё не сканировался")
                }
                ExpressiveSectionTitle("Аудио")
                InfoGroupCard(audioRows)

                val libRows = buildList {
                    add(
                        "В библиотеке" to when (meta.downloadStatus) {
                            "ready" -> "да, играет с сервера"
                            "downloading" -> "скачивается"
                            "failed" -> "ошибка загрузки"
                            else -> "нет, играет из источника"
                        },
                    )
                    if (data.sources.isNotEmpty()) {
                        add(
                            "Источники" to data.sources.joinToString(", ") { source ->
                                source.connector + if (source.available) "" else " (недоступен)"
                            },
                        )
                    }
                }
                ExpressiveSectionTitle("Библиотека")
                InfoGroupCard(libRows)
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun InfoGroupCard(rows: List<Pair<String, String>>) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            rows.forEach { (label, value) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 5.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(124.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val total = (ms / 1000L).toInt().coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.1f ГБ".format(bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> "%.1f МБ".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%.0f КБ".format(bytes / 1024.0)
    else -> "$bytes Б"
}

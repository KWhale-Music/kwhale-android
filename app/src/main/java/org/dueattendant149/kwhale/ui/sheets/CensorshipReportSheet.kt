package org.dueattendant149.kwhale.ui.sheets

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Explicit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.dueattendant149.kwhale.design.KwhaleSpacing
import org.dueattendant149.kwhale.design.rememberReducedMotionEnabled
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.ExpressiveModalBottomSheet
import org.dueattendant149.kwhale.ui.components.ExpressiveTonalTextField
import org.dueattendant149.kwhale.ui.components.groupedItemShape

private data class CensorshipReason(
    val key: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
)

private val censorshipReasons = listOf(
    CensorshipReason(
        key = "censored",
        title = "Цензура",
        subtitle = "Запиканы слова или вырезаны фрагменты",
        icon = Icons.Rounded.Explicit,
    ),
    CensorshipReason(
        key = "wrong_version",
        title = "Не та версия",
        subtitle = "Slowed, sped up, ремикс или другой трек",
        icon = Icons.Rounded.SwapHoriz,
    ),
    CensorshipReason(
        key = "bad_quality",
        title = "Неверные метаданные",
        subtitle = "Неправильное название, артист, обложка или звук",
        icon = Icons.Rounded.GraphicEq,
    ),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CensorshipReportSheet(
    title: String,
    artist: String,
    coverUrl: String?,
    seed: String,
    alreadyReported: Boolean,
    busy: Boolean = false,
    initialReason: String = "censored",
    initialComment: String = "",
    onSubmit: (reason: String, comment: String) -> Unit,
    onCancelReport: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val validInitialReason = if (censorshipReasons.any { it.key == initialReason }) initialReason else "censored"
    var selectedReason by remember(title, artist, alreadyReported, validInitialReason) { mutableStateOf(validInitialReason) }
    var comment by remember(title, artist, alreadyReported, initialComment) { mutableStateOf(initialComment) }
    val reducedMotion = rememberReducedMotionEnabled()

    ExpressiveModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = KwhaleSpacing.gutter)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = if (alreadyReported) "Заявка на пересмотр" else "Отправить на цензуру",
                style = MaterialTheme.typography.headlineSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoverArt(
                        imageUrl = coverUrl,
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        iconSize = 20,
                        decodeSizeDp = 72.dp,
                        seed = seed,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = "Причина",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
            )
            censorshipReasons.forEachIndexed { index, reason ->
                val selected = selectedReason == reason.key
                val bg by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "censorshipReasonBg",
                )
                val fg = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 1.dp),
                    shape = groupedItemShape(index, censorshipReasons.size),
                    color = bg,
                    onClick = { selectedReason = reason.key },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = reason.icon,
                                    contentDescription = null,
                                    tint = if (selected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = reason.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = fg,
                            )
                            Text(
                                text = reason.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) {
                                    fg.copy(alpha = 0.8f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        if (selected) {
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Выбрано",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            ExpressiveTonalTextField(
                value = comment,
                onValueChange = { comment = it },
                placeholder = "Комментарий (необязательно)",
                singleLine = false,
                minLines = 2,
                maxLines = 3,
                enabled = !busy,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            )

            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { onSubmit(selectedReason, comment) },
                enabled = !busy,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(if (alreadyReported) "Сохранить" else "Отправить")
                }
            }

            if (alreadyReported && onCancelReport != null) {
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = onCancelReport,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Отменить заявку", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

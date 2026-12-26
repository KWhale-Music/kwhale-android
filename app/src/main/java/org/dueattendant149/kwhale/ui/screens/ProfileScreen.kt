package org.dueattendant149.kwhale.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.dueattendant149.kwhale.BuildConfig
import org.dueattendant149.kwhale.KwhaleApp
import org.dueattendant149.kwhale.data.ContentCache
import org.dueattendant149.kwhale.data.ProfileSnapshot
import org.dueattendant149.kwhale.data.uploadAudioTrackFromUri
import org.dueattendant149.kwhale.design.KwhalePlural
import org.dueattendant149.kwhale.design.LocalMiniPlayerBottomPadding
import org.dueattendant149.kwhale.network.model.EnrichmentProposal
import org.dueattendant149.kwhale.ui.components.AccountEditDialog
import org.dueattendant149.kwhale.ui.components.CoverArt
import org.dueattendant149.kwhale.ui.components.LocalSnackbarHost
import org.dueattendant149.kwhale.ui.components.ShimmerBox
import java.io.File

@Composable
fun ProfileScreen(
    app: KwhaleApp,
    onSettings: () -> Unit,
    onAppearance: () -> Unit,
    onDownloads: () -> Unit,
    onHistory: () -> Unit,
    onLogout: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHost = LocalSnackbarHost.current
    val cached = remember { app.cache.read(ContentCache.PROFILE, ProfileSnapshot.serializer()) }
    var name by remember {
        mutableStateOf(cached?.name ?: app.api.session()?.user?.displayName ?: "Профиль")
    }
    var email by remember { mutableStateOf(cached?.email ?: app.api.session()?.user?.email ?: "") }
    var avatar by remember { mutableStateOf(cached?.avatar) }
    val miniPlayerBottom = LocalMiniPlayerBottomPadding.current
    val downloadedTracks by app.downloadObserver.downloadedTracks.collectAsStateWithLifecycle()
    val downloadCount = downloadedTracks.count { it.file().exists() }
    var trackCount by remember { mutableStateOf(cached?.trackCount ?: 0) }
    var playlistCount by remember { mutableStateOf(cached?.playlistCount ?: 0) }
    var enrichments by remember { mutableStateOf(cached?.enrichments.orEmpty()) }
    var loading by remember { mutableStateOf(cached == null) }
    var uploading by remember { mutableStateOf(false) }
    var showEditProfile by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableStateOf(0) }

    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null || uploading) return@rememberLauncherForActivityResult
        uploading = true
        scope.launch {
            org.dueattendant149.kwhale.util.suspendRunCatching {
                uploadAudioTrackFromUri(context, app, uri)
            }.onSuccess {
                trackCount += 1
                reloadKey += 1
                snackbarHost?.showSnackbar("Трек загружен в библиотеку")
            }.onFailure { err ->
                snackbarHost?.showSnackbar("Ошибка загрузки: ${err.message ?: "неизвестная ошибка"}")
            }
            uploading = false
        }
    }

    LaunchedEffect(reloadKey) {
        if (reloadKey == 0 && cached != null && app.cache.isFresh(ContentCache.PROFILE, 60_000)) {
            loading = false
            return@LaunchedEffect
        }
        org.dueattendant149.kwhale.util.suspendRunCatching { app.api.me() }.onSuccess { me ->
            name = me.displayName
            email = me.email.orEmpty()
            avatar = me.avatar
                ?.takeIf { it.id.isNotBlank() && it.id != "placeholder" }
                ?.let { app.api.imageUrl(it.id) }
        }
        trackCount = org.dueattendant149.kwhale.util.suspendRunCatching { app.api.libraryTracks(limit = 1).total }.getOrNull() ?: trackCount
        playlistCount = org.dueattendant149.kwhale.util.suspendRunCatching { app.api.libraryPlaylists(limit = 1).total }.getOrNull() ?: playlistCount
        enrichments = org.dueattendant149.kwhale.util.suspendRunCatching { app.api.enrichments().items }.getOrDefault(enrichments)
        app.cache.write(
            ContentCache.PROFILE,
            ProfileSnapshot.serializer(),
            ProfileSnapshot(
                name = name,
                email = email,
                avatar = avatar,
                trackCount = trackCount,
                playlistCount = playlistCount,
                downloadCount = downloadCount,
                enrichments = enrichments,
            ),
        )
        loading = false
    }

    if (loading) {
        ProfileSkeleton()
        return
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 960.dp)
                .fillMaxWidth()
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                top = 24.dp,
                bottom = 28.dp + miniPlayerBottom,
            ),
        ) {
        item(contentType = "block") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(88.dp)) {
                    CoverArt(
                        imageUrl = avatar,
                        modifier = Modifier.fillMaxSize(),
                        shape = CircleShape,
                        iconSize = 34,
                        seed = name,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = name,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                if (email.isNotBlank()) {
                    Text(
                        text = email,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        item(contentType = "block") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                Stat(KwhalePlural.formatted(trackCount), "в библиотеке")
                Stat(
                    KwhalePlural.formatted(playlistCount),
                    KwhalePlural.playlists(playlistCount).substringAfter(' '),
                )
                Stat(KwhalePlural.formatted(downloadCount), "скачано")
            }
        }
        if (enrichments.isNotEmpty()) {
            item(contentType = "text") {
                Text(
                    "Предложения по метаданным",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            items(enrichments, key = { it.id }) { prop ->
                EnrichmentCard(
                    proposal = prop,
                    onConfirm = {
                        scope.launch {
                            org.dueattendant149.kwhale.util.suspendRunCatching { app.api.confirmEnrichment(prop.id) }
                                .onSuccess {
                                    enrichments = enrichments.filterNot { it.id == prop.id }
                                    app.cache.invalidateProfile()
                                    app.cache.invalidateLibrary()
                                    snackbarHost?.showSnackbar("Метаданные подтверждены")
                                }
                                .onFailure {
                                    snackbarHost?.showSnackbar("Не удалось подтвердить изменения")
                                }
                        }
                    },
                    onReject = {
                        scope.launch {
                            org.dueattendant149.kwhale.util.suspendRunCatching { app.api.rejectEnrichment(prop.id) }
                                .onSuccess {
                                    enrichments = enrichments.filterNot { it.id == prop.id }
                                    app.cache.invalidateProfile()
                                }
                                .onFailure {
                                    snackbarHost?.showSnackbar("Не удалось отклонить предложение")
                                }
                        }
                    },
                )
            }
        }
        item(contentType = "divider") { HorizontalDivider(Modifier.padding(horizontal = 20.dp)) }
        item(contentType = "row") {
            ProfileRow("Изменить профиль и пароль", Icons.Rounded.Edit, { showEditProfile = true })
        }
        item(contentType = "row") {
            ProfileRow("История", Icons.Rounded.History, onHistory)
        }
        item(contentType = "row") {
            ProfileRow("Скачано", Icons.Rounded.CloudDownload, onDownloads)
        }
        item(contentType = "row") {
            Column {
                ProfileRow(
                    title = if (uploading) "Загружаем трек…" else "Загрузить трек",
                    icon = Icons.Rounded.Upload,
                    onClick = {
                        if (!uploading) uploadLauncher.launch(arrayOf("audio/*"))
                    },
                    enabled = !uploading,
                    loading = uploading,
                )
                if (uploading) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 2.dp),
                    )
                }
            }
        }
        item(contentType = "divider") { HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
        item(contentType = "row") {
            ProfileRow("Оформление", Icons.Rounded.Palette, onAppearance)
        }
        item(contentType = "row") {
            ProfileRow("Настройки", Icons.Rounded.Settings, onSettings)
        }
        item(contentType = "row") {
            ProfileRow(
                title = "Проверить обновления",
                icon = Icons.Rounded.SystemUpdate,
                onClick = { app.updater.checkManual() },
            )
        }
        item(contentType = "divider") {
            ProfileRow("О приложении", Icons.Rounded.Info, onClick = { showAbout = true })
        }
        item(contentType = "divider") { HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
        item(contentType = "row") {
            ProfileRow(
                title = "Выйти",
                icon = Icons.AutoMirrored.Rounded.Logout,
                onClick = { confirmLogout = true },
                destructive = true,
            )
        }
        }
    }

    if (showEditProfile) {
        AccountEditDialog(
            app = app,
            initialName = name,
            initialEmail = email,
            onDismiss = { showEditProfile = false },
            onProfileSaved = { updated ->
                name = updated.displayName
                email = updated.email.orEmpty()
                showEditProfile = false
                reloadKey += 1
                scope.launch { snackbarHost?.showSnackbar("Профиль обновлён") }
            },
            onPasswordSaved = {
                showEditProfile = false
                scope.launch { snackbarHost?.showSnackbar("Пароль обновлён") }
            },
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("KWhale") },
            text = {
                Text(
                    "Версия ${BuildConfig.VERSION_NAME} (сборка ${BuildConfig.VERSION_CODE})\n" +
                        "Сервер: ${app.settings.apiBaseUrl}",
                )
            },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) { Text("Закрыть") }
            },
        )
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Выйти из аккаунта?") },
            text = { Text("Вы сможете снова войти по email или выбрать другой сервер.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLogout = false
                        onLogout()
                    },
                ) {
                    Text("Выйти", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("Отмена") }
            },
        )
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ProfileRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    destructive: Boolean = false,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    ListItem(
        headlineContent = {
            Text(
                title,
                color = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                    destructive -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
        },
        leadingContent = {
            Icon(
                icon,
                contentDescription = null,
                tint = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                    destructive -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
        trailingContent = if (loading) {
            {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            }
        } else {
            null
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 4.dp),
    )
}

@Composable
private fun EnrichmentCard(
    proposal: EnrichmentProposal,
    onConfirm: () -> Unit,
    onReject: () -> Unit,
) {
    val p = proposal.proposed
    val changes = buildList {
        p.isrc?.let { add("ISRC: $it") }
        p.album?.let { add("Альбом: $it") }
        p.year?.let { add("Год: $it") }
        p.genre?.let { add("Жанр: $it") }
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "${proposal.title ?: "Трек"} · ${proposal.artists.joinToString()}",
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(4.dp))
            changes.forEach {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row {
                Button(onClick = onConfirm) { Text("Подтвердить") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = onReject) { Text("Отклонить") }
            }
        }
    }
}

@Composable
private fun ProfileSkeleton() {
    org.dueattendant149.kwhale.design.KwhaleCenteredLoading()
}

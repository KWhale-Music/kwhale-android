package org.dueattendant149.kwhale.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.dueattendant149.kwhale.network.model.AppRelease
import org.dueattendant149.kwhale.util.suspendRunCatching
import java.io.File
import java.security.MessageDigest

/**
 * In-app updater: check → prompt (caller) → download → system installer.
 *
 * Check runs in the background at startup and on demand from the profile
 * screen. Download streams to cacheDir/updates (FileProvider-visible) and the
 * install intent goes through the platform package installer — the only way a
 * sideloaded app can update itself. Network access is injected via two
 * lambdas, so the state machine is unit-testable without a server.
 */
class AppUpdater(
    private val fetchLatest: suspend () -> AppRelease?,
    private val downloadApk: suspend (target: File, onProgress: (Long, Long) -> Unit) -> File,
    private val scope: CoroutineScope,
    private val currentVersionCode: () -> Int,
) {

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class Available(val release: AppRelease) : State
        data object UpToDate : State
        data class Downloading(val bytesRead: Long, val total: Long) : State
        data class ReadyToInstall(val file: File) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private var lastCheckAt = 0L

    /** Silent unless something is available; safe to call on every start. */
    fun checkOnStartup() {
        val now = System.currentTimeMillis()
        if (now - lastCheckAt < 60_000) return // debounce: don't re-check on quick returns
        lastCheckAt = now
        scope.launch {
            if (_state.value is State.Available || _state.value is State.Downloading) return@launch
            val release = suspendRunCatching { fetchLatest() }.getOrNull() ?: return@launch
            if (release.versionCode > currentVersionCode()) {
                _state.value = State.Available(release)
            }
        }
    }

    /** Explicit user action: always reports the outcome. */
    fun checkManual() {
        scope.launch {
            _state.value = State.Checking
            val release = suspendRunCatching { fetchLatest() }.getOrElse {
                _state.value = State.Failed(it.message ?: "Не удалось проверить обновления")
                return@launch
            }
            _state.value = if (release == null || release.versionCode <= currentVersionCode()) {
                State.UpToDate
            } else {
                State.Available(release)
            }
        }
    }

    fun download(release: AppRelease, context: Context) {
        scope.launch {
            _state.value = State.Downloading(0, release.sizeBytes)
            suspendRunCatching {
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                val target = File(dir, "kwhale-${release.versionName}.apk")
                withContext(Dispatchers.IO) {
                    val downloaded = downloadApk(target) { read, total ->
                        _state.value = State.Downloading(read, total)
                    }
                    verifyDownloadedApk(downloaded, release)
                    downloaded
                }
            }.onSuccess { file ->
                _state.value = State.ReadyToInstall(file)
            }.onFailure {
                _state.value = State.Failed(it.message ?: "Не удалось скачать обновление")
            }
        }
    }

    fun dismiss() {
        if (_state.value !is State.Downloading) _state.value = State.Idle
    }

    companion object {
        /** Verifies downloaded APK size and optional SHA-256 digest before install. */
        internal fun verifyDownloadedApk(file: File, release: AppRelease) {
            if (!file.isFile || file.length() <= 0L) {
                file.delete()
                throw IllegalStateException("Загруженный APK пуст или повреждён")
            }
            if (release.sizeBytes > 0L && file.length() != release.sizeBytes) {
                file.delete()
                throw IllegalStateException(
                    "Неполная загрузка APK (${file.length()} из ${release.sizeBytes} байт)",
                )
            }
            val expectedSha = release.sha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            if (expectedSha != null) {
                val actualSha = sha256Hex(file)
                if (actualSha != expectedSha) {
                    file.delete()
                    throw IllegalStateException("Контрольная сумма APK не совпадает")
                }
            }
        }

        internal fun sha256Hex(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        /** Returns true when [currentVersion] is strictly older than server-required [minVersion]. */
        fun isBelowMinClientVersion(currentVersion: String, minVersion: String): Boolean {
            fun parse(v: String): List<Int> = v
                .substringBefore('-')
                .substringBefore('+')
                .split('.')
                .map { part -> part.trim().toIntOrNull() ?: 0 }
            val cur = parse(currentVersion)
            val min = parse(minVersion)
            val len = maxOf(cur.size, min.size)
            for (i in 0 until len) {
                val a = cur.getOrElse(i) { 0 }
                val b = min.getOrElse(i) { 0 }
                if (a != b) return a < b
            }
            return false
        }

        /** Hand the APK to the system installer via FileProvider. */
        fun install(activity: Activity, file: File) {
            val uri: Uri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                file,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        }

        fun canInstallPackages(context: Context): Boolean =
            context.packageManager.canRequestPackageInstalls()

        fun openInstallPermissionSettings(context: Context) {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

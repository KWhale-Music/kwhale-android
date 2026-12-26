package org.dueattendant149.kwhale

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.dueattendant149.kwhale.design.ThemeMode
import org.dueattendant149.kwhale.design.KwhaleAccents
import org.dueattendant149.kwhale.design.KwhaleTheme
import org.dueattendant149.kwhale.ui.KwhaleRoot
import org.dueattendant149.kwhale.widget.WidgetStatePublisher

class MainActivity : ComponentActivity() {

    private lateinit var app: KwhaleApp
    private var openQueue by mutableStateOf(false)
    private var openPlayer by mutableStateOf(false)
    private var pendingDeepLink by mutableStateOf<String?>(null)

    private fun extractDeepLink(src: Intent?): String? {
        val extra = src?.getStringExtra(EXTRA_DEEP_LINK_URI)
        if (!extra.isNullOrBlank()) return extra
        if (src?.action == Intent.ACTION_VIEW && src.data != null) {
            return src.data.toString()
        }
        return null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        app = application as KwhaleApp
        openQueue = intent.getBooleanExtra(EXTRA_OPEN_QUEUE, false)
        openPlayer = intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)
        pendingDeepLink = extractDeepLink(intent)
        val session = app.api.session()
        if (session == null) {
            startActivity(
                Intent(this, AuthActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    pendingDeepLink?.let { putExtra(EXTRA_DEEP_LINK_URI, it) }
                },
            )
            finish()
            return
        }
        app.syncCacheUserScopeFromSession(session)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermission()

        setContent {
            var themeMode by remember { mutableStateOf(app.settings.themeMode) }
            var accentId by remember { mutableIntStateOf(app.settings.accentId) }
            var monet by remember { mutableStateOf(app.settings.monet) }

            KwhaleTheme(
                mode = themeMode,
                accent = KwhaleAccents.byId(accentId),
                monet = monet,
            ) {
                val view = LocalView.current
                val systemDark = isSystemInDarkTheme()
                SideEffect {
                    val window = (view.context as Activity).window
                    val lightBars = themeMode == ThemeMode.LIGHT ||
                        (themeMode == ThemeMode.SYSTEM && !systemDark)
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = lightBars
                        isAppearanceLightNavigationBars = lightBars
                    }
                }
                KwhaleRoot(
                    app = app,
                    themeMode = themeMode,
                    accentId = accentId,
                    monet = monet,
                    onThemeChanged = { mode, id, dynamic ->
                        themeMode = mode
                        accentId = id
                        monet = dynamic
                        app.settings.themeMode = mode
                        app.settings.accentId = id
                        app.settings.monet = dynamic
                    },
                    onLogout = ::performLogout,
                    openQueue = openQueue,
                    onQueueOpened = { openQueue = false },
                    openPlayer = openPlayer,
                    onPlayerOpened = { openPlayer = false },
                    deepLinkUri = pendingDeepLink,
                    onDeepLinkHandled = { pendingDeepLink = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openQueue = intent.getBooleanExtra(EXTRA_OPEN_QUEUE, false)
        openPlayer = intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)
        extractDeepLink(intent)?.let { pendingDeepLink = it }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    private fun performLogout() {
        lifecycleScope.launch {
            runCatching { app.player.stop() }
            runCatching { app.api.logout() }
            app.settings.loggedIn = false
            app.library.clear()
            app.cache.clearAll()
            app.seenMixImpressions.clear()
            app.syncCacheUserScope()
            app.widgetSnapshot.clear()
            try {
                WidgetStatePublisher.publishEmpty(this@MainActivity)
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                android.util.Log.w("KWhaleWidget", "Failed to reset widget on logout", e)
            }
            startActivity(
                Intent(this@MainActivity, AuthActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                },
            )
            finish()
        }
    }

    companion object {
        const val EXTRA_OPEN_QUEUE = "org.dueattendant149.kwhale.OPEN_QUEUE"
        const val EXTRA_OPEN_PLAYER = "org.dueattendant149.kwhale.OPEN_PLAYER"
        const val EXTRA_DEEP_LINK_URI = "org.dueattendant149.kwhale.DEEP_LINK_URI"
    }
}

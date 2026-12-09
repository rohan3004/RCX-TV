package com.rcx.tv

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import com.rcx.tv.theme.RcxTheme

class MainActivity : ComponentActivity() {

    // Android 7–12: the in-app language choice (Settings → App language). 13+ uses the system per-app language.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(newBase)
        com.rcx.tv.i18n.AppLocale.overrideConfiguration(newBase)?.let { applyOverrideConfiguration(it) }
    }

    /** "Open with RCX-TV" on a backup file: restore it (merged into the current favourites). */
    private fun handleBackupIntent(intent: android.content.Intent?) {
        val uri = intent?.takeIf { it.action == android.content.Intent.ACTION_VIEW }?.data ?: return
        intent.data = null
        lifecycleScope.launch {
            com.rcx.tv.data.FavoritesBackup.readUri(this@MainActivity, uri)
                .onSuccess { backup ->
                    val r = com.rcx.tv.data.FavoritesBackup.restore(this@MainActivity, backup, this@MainActivity)
                    android.widget.Toast.makeText(this@MainActivity,
                        com.rcx.tv.ui.settings.restoredMessage(this@MainActivity, r), android.widget.Toast.LENGTH_LONG).show()
                }
                .onFailure {
                    android.widget.Toast.makeText(this@MainActivity, getString(R.string.backup_restore_not_backup), android.widget.Toast.LENGTH_LONG).show()
                }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleBackupIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleBackupIntent(intent)
        // Restarts the standby watcher after an app update or if the system stopped it.
        // Off the main thread: the DataStore read and the component-state change are disk work that must not
        // sit in front of the first frame.
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            AutoStart.sync(applicationContext, com.rcx.tv.data.SettingsManager.get(applicationContext).openOnStartFlow.first())
        }

        // Edge-to-edge + hidden system bars so the app's navy background fills the ENTIRE screen (incl.
        // any area the keyboard leaves) instead of the OS painting black at the edges. Removing this
        // made the black area at the bottom larger, so it's kept on.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        // TV: no system bars at all.
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        // No runtime storage-permission request: the app uses only app-scoped storage, so the prompt
        // was unnecessary and awkward to dismiss with a TV remote.
        val settings = com.rcx.tv.data.SettingsManager.get(applicationContext)
        setContent {
            val themeMode by settings.themeModeFlow.collectAsStateWithLifecycle(initialValue = null)
            val accent by settings.accentFlow.collectAsStateWithLifecycle(initialValue = null)
            RcxTheme(themeMode = themeMode, accent = accent) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.background)
                ) {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                        MainNavigation()
                        // LAN sync: "Pair with <device>? Code 1234" when another device asks, on any screen.
                        com.rcx.tv.ui.settings.PairRequestHost()
                        // App-opening loader: covers the first composition while settings load, then fades out.
                        // Shown for at least 500 ms so it never flashes.
                        var loaderVisible by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
                        androidx.compose.runtime.LaunchedEffect(Unit) {
                            val t0 = android.os.SystemClock.elapsedRealtime()
                            com.rcx.tv.data.suspendRunCatching { settings.themeModeFlow.first() }
                            kotlinx.coroutines.delay((500L - (android.os.SystemClock.elapsedRealtime() - t0)).coerceAtLeast(0L))
                            loaderVisible = false
                        }
                        com.rcx.tv.ui.loader.AppLoader(visible = loaderVisible)
                    }
                }
            }
        }
    }
}

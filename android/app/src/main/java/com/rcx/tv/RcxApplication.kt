package com.rcx.tv

import com.rcx.tv.data.SetupMode
import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class RcxApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        // Self-hosted crash reports first, so a crash anywhere below is still recorded.
        com.rcx.tv.crash.CrashReports.install(this)
        collectAndUploadReports()
        // Android 7–12: the in-app language also applies to strings read via the application context.
        com.rcx.tv.i18n.AppLocale.applyToApp(this)
        // Keep the Jio access token fresh in the background (see TokenRefreshScheduler).
        com.rcx.tv.data.TokenRefreshScheduler.schedule(this)
        // Device-to-device sync over the home Wi-Fi; runs only while the app is in the foreground.
        com.rcx.tv.sync.LanSync.init(this)
        // Pre-open connections to Jio's video servers so the first channel starts sooner.
        com.rcx.tv.data.Net.warmUp()
    }

    /**
     * Off the startup path: store ANRs / native crashes since the last run (API 30+), then, when this
     * device signs in through an RCX-TV server, upload any reports the server hasn't got yet.
     */
    private fun collectAndUploadReports() {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            kotlinx.coroutines.delay(5_000)
            val reports = com.rcx.tv.crash.CrashReports
            reports.collectExitReasons(this@RcxApplication)
            runCatching {
                val settings = com.rcx.tv.data.SettingsManager(this@RcxApplication)
                val mode = settings.setupModeFlow.first()
                if (SetupMode.isServerBacked(mode)) {
                    val urls = com.rcx.tv.data.ServerClient.candidateUrls(mode, settings.serverUrlFlow.first())
                    reports.uploadPending(this@RcxApplication, urls, settings.serverTokenFlow.first())
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        com.rcx.tv.i18n.AppLocale.applyToApp(this) // a system config change resets the app resources' locale
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    // Fixed cap: a percent of largeHeap (~100 MB at 20%) starved the player on weak boxes.
                    .maxSizeBytes(40 * 1024 * 1024)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .maxSizeBytes(64L * 1024 * 1024) // 64 MB disk cache (channel logos rarely change)
                    .directory(cacheDir.resolve("image_cache"))
                    .build()
            }
            .crossfade(false)          // no fade → less GPU compositing on weak TV GPUs
            .allowRgb565(true)         // 16-bit bitmaps for opaque logos → ~half the memory + faster decode
            .allowHardware(true)       // GPU-backed bitmaps (skips a CPU copy)
            .respectCacheHeaders(false) // trust the cache; never re-validate logos over the network
            // Same pooled HTTP/2 client as the player, so logo and stream connections are shared.
            .okHttpClient { com.rcx.tv.data.Net.client }
            .build()
    }
}

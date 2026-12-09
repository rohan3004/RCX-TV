package com.rcx.tv

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.StrictMode
import com.rcx.tv.data.SetupMode
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class RcxApplication : Application(), ImageLoaderFactory {

    private val deferredStarted = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        // Self-hosted crash reports first, so a crash anywhere below is still recorded.
        com.rcx.tv.crash.CrashReports.install(this)
        installStrictModeInDebug()
        // Android 7–12: the in-app language also applies to strings read via the application context.
        com.rcx.tv.i18n.AppLocale.applyToApp(this)
        // Device-to-device sync over the home Wi-Fi; runs only while the app is in the foreground.
        // Stays here: it only builds in-memory state (the UI reads LanSync's flows from the first screen on).
        com.rcx.tv.sync.LanSync.init(this)
        scheduleDeferredStartup()
    }

    /**
     * Everything that is not needed to draw the first frame runs after it, off the main thread:
     * secret migration, settings prefetch, background token alarm, connection warm-up, crash upload.
     * Starts at the first resumed activity's first frame, or after 10 s if the process was started without
     * one (boot receiver, token alarm), whichever comes first. Runs once.
     */
    private fun scheduleDeferredStartup() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                unregisterActivityLifecycleCallbacks(this)
                activity.window.decorView.post { startDeferred() }
            }
            override fun onActivityCreated(a: Activity, s: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, o: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        Handler(Looper.getMainLooper()).postDelayed({ startDeferred() }, 10_000)
    }

    private fun startDeferred() {
        if (!deferredStarted.compareAndSet(false, true)) return
        // Process-lifetime scope by design: one-shot startup work, runs once (guarded above), nothing to
        // cancel it for. It dies with the process.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
            val settings = com.rcx.tv.data.SettingsManager.get(this@RcxApplication)
            // Re-encrypt secrets an older version stored as plaintext, and read the first settings snapshot
            // so the DataStore file is warm when the UI asks for it.
            com.rcx.tv.data.suspendRunCatching { settings.migrateSecrets() }
            com.rcx.tv.data.suspendRunCatching { settings.openOnStartFlow.first() }
            runCatching { com.rcx.tv.data.TokenRefreshScheduler.schedule(this@RcxApplication) }
            // Pre-open connections to Jio's video servers so the first channel starts sooner (own thread).
            com.rcx.tv.data.Net.warmUp()
            collectAndUploadReports(settings)
        }
    }

    /** Debug builds only: log (never crash on) disk/network work on the main thread and leaked closeables. */
    private fun installStrictModeInDebug() {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects().detectLeakedSqlLiteObjects().detectActivityLeaks()
                .penaltyLog().build()
        )
    }

    /**
     * Store ANRs / native crashes since the last run (API 30+), then, when this device signs in through an
     * RCX-TV server, upload any reports the server hasn't got yet.
     */
    private suspend fun collectAndUploadReports(settings: com.rcx.tv.data.SettingsManager) {
        kotlinx.coroutines.delay(5_000)
        val reports = com.rcx.tv.crash.CrashReports
        reports.collectExitReasons(this)
        com.rcx.tv.data.suspendRunCatching {
            val mode = settings.setupModeFlow.first()
            if (SetupMode.isServerBacked(mode)) {
                val urls = com.rcx.tv.data.ServerClient.candidateUrls(mode, settings.serverUrlFlow.first())
                reports.uploadPending(this, urls, settings.serverTokenFlow.first())
            }
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        com.rcx.tv.i18n.AppLocale.applyToApp(this) // a system config change resets the app resources' locale
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Image cache is the cheapest thing to give back on a 1 GB box; it refills from the disk cache.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            runCatching { coil.Coil.imageLoader(this).memoryCache?.clear() }
        }
        if (com.rcx.tv.player.MemoryTrim.isCritical(level)) {
            // Pre-resolved neighbour URLs are cheap to fetch again; the player drops its back buffer
            // (TrimmableLoadControl reads this flag for the next 60 s).
            com.rcx.tv.player.MemoryTrim.onTrim(level)
            com.rcx.tv.data.JioApiClient.clearPrefetchedStreamUrls()
        }
    }

    override fun newImageLoader(): ImageLoader {
        val lowRam = com.rcx.tv.player.LoadTuning.isLowRam(this)
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    // Fixed cap by RAM class: a percent of largeHeap (~100 MB at 20%) starved the player on weak boxes.
                    .maxSizeBytes(com.rcx.tv.player.LoadTuning.imageMemoryCacheBytes(lowRam))
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .maxSizeBytes(com.rcx.tv.player.LoadTuning.imageDiskCacheBytes(lowRam)) // channel logos rarely change
                    .directory(cacheDir.resolve("image_cache"))
                    .build()
            }
            .crossfade(false)          // no fade → less GPU compositing on weak TV GPUs
            .allowRgb565(true)         // 16-bit bitmaps for opaque logos → ~half the memory + faster decode
            .allowHardware(true)       // GPU-backed bitmaps (skips a CPU copy)
            .respectCacheHeaders(false) // trust the cache; never re-validate logos over the network
            // Same pooled HTTP/2 client as the player, so logo and stream connections are shared. The
            // lambda runs on first use, so the client is not built at startup.
            .okHttpClient { com.rcx.tv.data.Net.client }
            .build()
    }
}

package com.rcx.tv.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.view.KeyEvent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates the Baseline Profile for the journey a TV user takes: cold launch -> Home -> Live Channels
 * -> scroll the list -> open the player. This AOT-compiles launch, first frame, the navigation rail,
 * list scrolling and the player screen set-up, the biggest cold-start and jank win on the weak
 * Amlogic/MediaTek CPUs these boxes use.
 *
 * The app is driven with D-pad keys (a TV has no touch), the way the owner uses it. Every step after the
 * first frame is best effort: if the screen differs on a device, generation still succeeds with the
 * part of the journey that ran.
 *
 * Prerequisite on the device: the app has been set up once (setup / sign-in done, channel list loaded),
 * otherwise the journey stops at the setup screen. An API 33+ device or emulator is required; the app's
 * minSdk stays 24 and the profile still helps older devices at runtime.
 *
 * Regenerate (device connected, `adb devices` shows it), from the `android/` folder:
 *
 *     ./gradlew :app:generateReleaseBaselineProfile
 *
 * The plugin writes `app/src/release/generated/baselineProfiles/baseline-prof.txt` (and the startup
 * profile). Commit those files; every release build then embeds them via ProfileInstaller.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(
        packageName = "com.rcx.tv",
        includeInStartupProfile = true,
    ) {
        // 1. Cold start to the first frame (Home).
        pressHome()
        startActivityAndWait()
        device.waitForIdle()
        // Let the Home shelves and hero image compose before navigating.
        device.wait(Until.hasObject(By.pkg("com.rcx.tv")), 5_000)
        Thread.sleep(2_000)

        // 2. Home -> Live Channels: Left moves focus to the rail, the label is on the Live tab.
        runCatching {
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            val live = device.wait(Until.findObject(By.text("Live Channels")), 3_000)
            if (live != null) {
                live.click()
            } else {
                // Rail order: Home, Live Channels, ... Down once from Home, then OK.
                key(KeyEvent.KEYCODE_DPAD_DOWN)
                key(KeyEvent.KEYCODE_DPAD_CENTER)
            }
            device.waitForIdle()
            Thread.sleep(1_500)
        }

        // 3. Scroll the channel list: into the list, then down a few screens and back up.
        runCatching {
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            repeat(25) { key(KeyEvent.KEYCODE_DPAD_DOWN, settle = false) }
            device.waitForIdle()
            repeat(10) { key(KeyEvent.KEYCODE_DPAD_UP, settle = false) }
            device.waitForIdle()
        }

        // 4. Open the player on the focused channel and let it start (zap once for the zap path).
        runCatching {
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            Thread.sleep(6_000)
            key(KeyEvent.KEYCODE_CHANNEL_UP)
            Thread.sleep(3_000)
        }
    }

    private fun androidx.benchmark.macro.MacrobenchmarkScope.key(code: Int, settle: Boolean = true) {
        device.pressKeyCode(code)
        if (settle) device.waitForIdle()
    }
}

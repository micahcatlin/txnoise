package io.github.micahcatlin.txnoise.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

const val PACKAGE_NAME = "io.github.micahcatlin.txnoise"

private const val TIMEOUT_MS = 10_000L

/** Grants the notification permission so its dialog doesn't cover the console. */
fun MacrobenchmarkScope.grantNotificationPermission() {
    device.executeShellCommand("pm grant $packageName android.permission.POST_NOTIFICATIONS")
}

/** Waits for the console to bind to the audio service and draw its controls. */
fun MacrobenchmarkScope.waitForConsole() {
    checkNotNull(device.wait(Until.findObject(By.res("transport_play")), TIMEOUT_MS)) {
        "Console did not appear"
    }
}

/** Scrolls the console (small phones) until the control with [tag] is on screen. */
fun MacrobenchmarkScope.control(tag: String): UiObject2 {
    val selector = By.res(tag)
    device.findObject(selector)?.let { return it }
    device.findObject(By.scrollable(true))?.scrollUntil(Direction.DOWN, Until.findObject(selector))
    return checkNotNull(device.wait(Until.findObject(selector), TIMEOUT_MS)) { "No control tagged $tag" }
}

private fun MacrobenchmarkScope.waitForText(selector: BySelector, description: String) {
    checkNotNull(device.wait(Until.findObject(selector), TIMEOUT_MS)) { "Timed out waiting for $description" }
}

/** The OLED's merged accessibility text, e.g. "PRESET: PINK" and "STATE: RUNNING". */
private fun oled(text: String) = By.descContains(text)

/**
 * The everyday journey: start playback, switch presets, move faders, turn on Modulation and
 * stop. Checks what the app shows at each step, so a release build that R8 broke fails here.
 */
fun MacrobenchmarkScope.useConsole() {
    control("transport_play").click()
    waitForText(oled("RUNNING"), "playback to start")

    for (preset in listOf("pink", "brown", "blue", "grey", "white")) {
        control("preset_$preset").click()
        waitForText(oled(preset.uppercase()), "preset $preset")
    }

    // Drag two faders; the preset becomes Custom.
    for (index in listOf(0, 6)) {
        val fader = control("fader_$index")
        val bounds = fader.visibleBounds
        device.drag(bounds.centerX(), bounds.centerY(), bounds.centerX(), bounds.top + bounds.height() / 5, 20)
    }
    waitForText(oled("CUSTOM"), "Custom preset after fader moves")

    control("mod_toggle").click()
    device.waitForIdle()
    control("mod_toggle").click()

    control("transport_stop").click()
    waitForText(oled("STANDBY"), "playback to stop")
}

/** Cold-starts the app again and checks the Custom fader settings were restored from DataStore. */
fun MacrobenchmarkScope.relaunchAndCheckRestored() {
    killProcess()
    startActivityAndWait()
    waitForConsole()
    waitForText(oled("CUSTOM"), "Custom fader settings to be restored after relaunch")
}

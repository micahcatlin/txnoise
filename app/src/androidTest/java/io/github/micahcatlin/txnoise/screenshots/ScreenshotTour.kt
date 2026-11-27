package io.github.micahcatlin.txnoise.screenshots

import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import io.github.micahcatlin.txnoise.MainActivity
import io.github.micahcatlin.txnoise.service.AudioService
import io.github.micahcatlin.txnoise.service.NotificationHelper
import io.github.micahcatlin.txnoise.ui.DeterministicUi
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.regex.Pattern

/**
 * Walks the app through its main modes and saves a full-screen screenshot of each.
 * The Gradle screenshot tasks compare these with golden images; see
 * design/screenshot_testing.md.
 *
 * Expects a freshly installed app (as on a Gradle Managed Device), so the notification
 * permission has not been granted yet.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTour {

    @get:Rule
    val compose = createEmptyComposeRule()

    /** Saves what was on screen when the tour fails, as failure.png beside the screenshots. */
    @get:Rule
    val failureScreenshot = object : org.junit.rules.TestWatcher() {
        override fun failed(e: Throwable?, description: org.junit.runner.Description?) {
            if (::outputDir.isInitialized) runCatching { capture("failure", composeIdle = false) }
        }
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private lateinit var outputDir: File

    private val allowButton = By.res(Pattern.compile(".*:id/permission_allow_button"))
    private val anrWaitButton = By.res("android", "aerr_wait")

    @Before
    fun setUp() {
        val additionalOutput = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        // AGP's per-device output folders aren't reliable, so each device writes into a folder
        // named after its emulator AVD; the collect task maps that back to the device name.
        val avdName = shell("getprop ro.boot.qemu.avd_name").trim().ifEmpty { Build.MODEL.replace(' ', '_') }
        outputDir = File(additionalOutput ?: context.getExternalFilesDir("screenshots")!!.path, avdName).apply { mkdirs() }

        // Start from default settings even if the app was used before on this device.
        File(context.filesDir, "datastore").deleteRecursively()

        // A freshly booted emulator with software rendering can be slow enough that System UI
        // shows an "isn't responding" dialog. Let it settle before configuring it.
        waitForSystemToSettle()

        // Fixed system UI so only app pixels can change between runs.
        listOf(
            "settings put global window_animation_scale 0",
            "settings put global transition_animation_scale 0",
            "settings put global animator_duration_scale 0",
            "settings put system font_scale 1.0",
            "cmd uimode night no",
            "settings put global sysui_demo_allowed 1",
        ).forEach { shell(it) }
        enterDemoMode()
        waitForSystemToSettle()

        File(outputDir, "device.txt").writeText(
            buildString {
                appendLine("avd=$avdName")
                appendLine("model=${Build.MODEL}")
                appendLine("fingerprint=${Build.FINGERPRINT}")
                val metrics = context.resources.displayMetrics
                appendLine("screen=${metrics.widthPixels}x${metrics.heightPixels}@${metrics.densityDpi}dpi")
            }
        )
    }

    @After
    fun tearDown() {
        shell(demo("exit"))
    }

    @Test
    fun tour() {
        var scenario = launchApp()

        // 01: first launch shows the notification permission dialog over the console. Compose
        // test APIs can't see the app while the dialog has focus, so wait on UiAutomator and
        // give the console time to bind to the audio service and draw behind the dialog.
        assertNotNull("Permission dialog did not appear", waitForPermissionDialog())
        waitUntilConsoleDrawnBehindDialog()
        capture("01_permission_dialog", composeIdle = false)
        device.findObject(allowButton).click()
        device.wait(Until.gone(allowButton), 5_000)

        capture("02_stopped")

        click("transport_play")
        capture("03_playing")
        click("transport_stop")

        listOf("white", "pink", "brown", "blue", "grey").forEachIndexed { i, preset ->
            click("preset_$preset")
            capture("%02d_preset_%s".format(4 + i, preset))
        }

        setFader(0, 9f)
        setFader(6, -9f)
        capture("09_custom")

        scenario = relaunch(scenario)
        capture("10_custom_after_relaunch")

        // 11: Modulation on while playing, with the 150 Hz and 6 kHz bands left out. Screenshot
        // mode draws the spectrum at a fixed point in the Modulation cycle.
        click("mod_band_1")
        click("mod_band_5")
        setSlider("mod_depth", 6f)
        setSlider("mod_period", 10f)
        click("mod_toggle")
        click("transport_play")
        capture("11_modulation")

        // 12: stopped, then relaunched: all Modulation settings restored.
        click("transport_stop")
        scenario = relaunch(scenario)
        capture("12_modulation_after_relaunch")
        scenario.close()
    }

    /**
     * Lets debounced saves finish (the app saves slider changes after a 200 ms debounce, which
     * runs on the Compose test clock, so advance it and then give DataStore real time to
     * write), stops the audio service so nothing survives in memory,
     * and launches the app again, which must restore everything from DataStore.
     */
    private fun relaunch(scenario: ActivityScenario<MainActivity>): ActivityScenario<MainActivity> {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        Thread.sleep(1_000)
        scenario.onActivity {
            it.startService(Intent(it, AudioService::class.java).setAction(NotificationHelper.ACTION_STOP))
        }
        scenario.close()
        Thread.sleep(1_500)
        return launchApp().also { waitForConsole() }
    }

    /** Clicks a control, scrolling the console first if it is off screen. */
    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun setSlider(tag: String, value: Float) {
        compose.onNodeWithTag(tag).performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
    }

    /**
     * On first launch the dialog can appear before the console's first frame. Poll the screen
     * until the (dimmed) console panel is visible below the dialog: that area is near-black
     * until the console draws.
     */
    private fun waitUntilConsoleDrawnBehindDialog() {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            // The Compose test clock drives frames, so keep advancing it while we wait.
            runCatching { compose.mainClock.advanceTimeBy(100) }
            val shot = instrumentation.uiAutomation.takeScreenshot()
            if (shot != null) {
                // Brightest pixel along the middle of a row near the bottom: the console's grey
                // panel shows up somewhere along it, whatever controls sit at the exact center.
                val y = (shot.height * 0.80).toInt()
                val luminance = (shot.width * 3 / 10 until shot.width * 7 / 10 step 4).maxOf { x ->
                    val pixel = shot.getPixel(x, y)
                    (android.graphics.Color.red(pixel) + android.graphics.Color.green(pixel) + android.graphics.Color.blue(pixel)) / 3
                }
                shot.recycle()
                if (luminance > 30) {
                    Thread.sleep(500)
                    return
                }
            }
            Thread.sleep(200)
        }
        throw AssertionError("Console never appeared behind the permission dialog")
    }

    /**
     * Puts the status bar into demo mode and waits until it shows. System UI notices the
     * "demo allowed" setting asynchronously and ignores demo commands until it has, so resend
     * them until the status bar clock reads 12:00.
     */
    private fun enterDemoMode() {
        val clock = By.res("com.android.systemui", "clock")
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            dismissAnrDialog()
            listOf(
                demo("enter"),
                demo("clock", "-e hhmm 1200"),
                demo("battery", "-e level 100 -e plugged false -e powersave false"),
                demo("network", "-e wifi hide"),
                demo("network", "-e mobile hide"),
                demo("notifications", "-e visible false"),
            ).forEach { shell(it) }
            Thread.sleep(1_000)
            if (device.findObject(clock)?.text == "12:00") return
        }
        throw AssertionError("Status bar never entered demo mode")
    }

    /** Waits for the permission dialog, dismissing any "isn't responding" dialog on top of it. */
    private fun waitForPermissionDialog(): androidx.test.uiautomator.UiObject2? {
        val deadline = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < deadline) {
            dismissAnrDialog()
            device.wait(Until.findObject(allowButton), 2_000)?.let { return it }
        }
        return null
    }

    /**
     * Taps "Wait" on system "isn't responding" dialogs until none has appeared for 5 seconds
     * (or 90 seconds pass).
     */
    private fun waitForSystemToSettle() {
        val deadline = System.currentTimeMillis() + 90_000
        var quietSince = System.currentTimeMillis()
        while (System.currentTimeMillis() < deadline) {
            if (dismissAnrDialog()) quietSince = System.currentTimeMillis()
            if (System.currentTimeMillis() - quietSince >= 5_000) return
            Thread.sleep(500)
        }
    }

    /** Returns true if an "isn't responding" dialog was showing and was dismissed. */
    private fun dismissAnrDialog(): Boolean {
        val wait = device.findObject(anrWaitButton) ?: return false
        wait.click()
        device.wait(Until.gone(anrWaitButton), 3_000)
        return true
    }

    private fun launchApp(): ActivityScenario<MainActivity> =
        ActivityScenario.launch(
            Intent(context, MainActivity::class.java).putExtra(DeterministicUi.EXTRA, true)
        )

    private fun waitForConsole() {
        // Right after launch Compose may not have a window yet, or a system "isn't responding"
        // dialog may hold focus; both make the lookup throw, so keep polling.
        compose.waitUntil(30_000) {
            dismissAnrDialog()
            runCatching {
                compose.onAllNodesWithTag("transport_play").fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
    }

    private fun setFader(index: Int, gainDb: Float) {
        compose.onNodeWithTag("fader_$index").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(gainDb) }
    }

    private fun capture(name: String, composeIdle: Boolean = true) {
        if (composeIdle) compose.waitForIdle()
        device.waitForIdle()
        // Let press feedback, ripples and system UI transitions settle.
        Thread.sleep(800)
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot()) { "Screenshot failed for $name" }
        FileOutputStream(File(outputDir, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun demo(command: String, args: String = "") =
        "am broadcast -a com.android.systemui.demo -e command $command $args".trim()

    private fun shell(command: String): String =
        instrumentation.uiAutomation.executeShellCommand(command).use { pfd ->
            // Reading all output also waits for the command to finish.
            java.io.FileInputStream(pfd.fileDescriptor).use { String(it.readBytes()) }
        }
}

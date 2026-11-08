package com.example.noisemask.screenshots

import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.example.noisemask.MainActivity
import com.example.noisemask.service.AudioService
import com.example.noisemask.service.NotificationHelper
import com.example.noisemask.ui.DeterministicUi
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

        compose.onNodeWithTag("transport_play").performClick()
        capture("03_playing")
        compose.onNodeWithTag("transport_stop").performClick()

        listOf("white", "pink", "brown", "blue", "grey").forEachIndexed { i, preset ->
            compose.onNodeWithTag("preset_$preset").performClick()
            capture("%02d_preset_%s".format(4 + i, preset))
        }

        setFader(0, 9f)
        setFader(6, -9f)
        capture("09_custom")

        // The app saves fader changes after a 200 ms debounce, which runs on the Compose test
        // clock: advance it so the save starts, then give DataStore real time to write. Then
        // fully stop the audio service so the relaunch has to restore everything from DataStore.
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        Thread.sleep(1_000)
        scenario.onActivity {
            it.startService(Intent(it, AudioService::class.java).setAction(NotificationHelper.ACTION_STOP))
        }
        scenario.close()
        Thread.sleep(1_500)

        scenario = launchApp()
        waitForConsole()
        capture("10_custom_after_relaunch")
        scenario.close()
    }

    /**
     * On first launch the dialog can appear before the console's first frame. Poll the screen
     * until the (dimmed) console panel is visible below the dialog: the area there is
     * near-black until the console draws.
     */
    private fun waitUntilConsoleDrawnBehindDialog() {
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            // The Compose test clock drives frames, so keep advancing it while we wait.
            runCatching { compose.mainClock.advanceTimeBy(100) }
            val shot = instrumentation.uiAutomation.takeScreenshot()
            if (shot != null) {
                val pixel = shot.getPixel(shot.width / 2, (shot.height * 0.80).toInt())
                shot.recycle()
                val luminance = (android.graphics.Color.red(pixel) + android.graphics.Color.green(pixel) + android.graphics.Color.blue(pixel)) / 3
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
        compose.waitUntil(15_000) {
            compose.onAllNodesWithTag("transport_play").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun setFader(index: Int, gainDb: Float) {
        compose.onNodeWithTag("fader_$index").performSemanticsAction(SemanticsActions.SetProgress) { it(gainDb) }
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

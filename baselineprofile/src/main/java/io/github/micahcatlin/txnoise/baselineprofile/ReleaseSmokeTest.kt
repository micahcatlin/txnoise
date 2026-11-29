package io.github.micahcatlin.txnoise.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the everyday journey once on the minified, R8-optimized `benchmarkRelease` build, so
 * a keep rule missing from proguard-rules.pro shows up as a failure here rather than in Play
 * crash reports. Runs with ./gradlew :baselineprofile:pixel6Api36BenchmarkReleaseAndroidTest.
 */
@RunWith(AndroidJUnit4::class)
class ReleaseSmokeTest {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun everydayJourneyWorksInMinifiedBuild() = rule.measureRepeated(
        packageName = PACKAGE_NAME,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = CompilationMode.DEFAULT,
        startupMode = StartupMode.COLD,
        iterations = 1,
        setupBlock = {
            grantNotificationPermission()
            pressHome()
        },
    ) {
        startActivityAndWait()
        waitForConsole()
        useConsole()
        relaunchAndCheckRestored()
    }
}

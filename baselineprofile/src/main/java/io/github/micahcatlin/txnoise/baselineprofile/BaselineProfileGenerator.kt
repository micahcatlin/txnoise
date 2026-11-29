package io.github.micahcatlin.txnoise.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records the code the app runs at startup and in everyday use as its Baseline Profile, so
 * Android compiles it ahead of time on install.
 *
 * Regenerate after significant code changes:
 *   ./gradlew :app:generateReleaseBaselineProfile
 * which runs this on the pixel6Api36 managed device and writes
 * app/src/release/generated/baselineProfiles/baseline-prof.txt.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = PACKAGE_NAME, includeInStartupProfile = true) {
        grantNotificationPermission()
        pressHome()
        startActivityAndWait()
        waitForConsole()
        useConsole()

        relaunchAndCheckRestored()
    }
}

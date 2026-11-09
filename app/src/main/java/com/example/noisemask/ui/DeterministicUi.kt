package com.example.noisemask.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Screenshot mode: when true, UI elements that normally depend on wall-clock time draw
 * fixed content instead, so the same app state always renders the same pixels.
 * Audio playback itself is unaffected.
 *
 * See design/screenshot_testing.md, section 8.2.
 */
val LocalDeterministicUi = staticCompositionLocalOf { false }

object DeterministicUi {
    /** Intent extra that enables screenshot mode. Honored only in debuggable builds. */
    const val EXTRA = "com.example.noisemask.DETERMINISTIC_UI"

    /** Elapsed time shown on the OLED while playing in screenshot mode. */
    const val FROZEN_ELAPSED_SECONDS = 42

    fun isRequested(intent: Intent?, appInfo: ApplicationInfo): Boolean {
        val debuggable = (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return debuggable && intent?.getBooleanExtra(EXTRA, false) == true
    }
}

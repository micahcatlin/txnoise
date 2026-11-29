package io.github.micahcatlin.txnoise

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import java.io.File
import androidx.test.core.app.ApplicationProvider
import io.github.micahcatlin.txnoise.service.AudioService
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1080dp-h2400dp")
class AppIntegrationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var audioService: AudioService

    @Before
    fun setup() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        
        // Clear DataStore before test
        File(application.filesDir, "datastore").deleteRecursively()
        
        // Manually create the service and get its binder for Robolectric to use
        audioService = Robolectric.buildService(AudioService::class.java).create().get()
        val binder = audioService.onBind(Intent(application, AudioService::class.java))
        
        // Instruct Robolectric to return our bound service when MainActivity calls bindService
        shadowOf(application).setComponentNameAndServiceForBindService(
            ComponentName(application, AudioService::class.java),
            binder
        )

        // Now that the service is configured in shadows, launch the activity
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun teardown() {
        scenario.close()
    }

    @Test
    fun testPowerToggleUpdatesOledDisplay() {
        // Disable autoAdvance to prevent infinite loops from LaunchedEffect (e.g. OledDisplayView's elapsedSeconds ticker)
        composeTestRule.mainClock.autoAdvance = false

        // Wait for the UI to be fully drawn
        composeTestRule.waitUntil(10_000) {
            composeTestRule.mainClock.advanceTimeByFrame()
            composeTestRule.onAllNodesWithText("PLAY").fetchSemanticsNodes().isNotEmpty()
        }

        // Initially, we expect the UI to show the PLAY and STOP labels and standby state
        composeTestRule.onNodeWithText("PLAY").assertIsDisplayed()
        composeTestRule.onNodeWithText("STOP").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("STATE: STANDBY", substring = true).assertIsDisplayed()

        // Toggle the play button
        composeTestRule.onNodeWithText("PLAY").performClick()
        
        // Wait for Compose state flows to settle
        composeTestRule.waitUntil(5_000) {
            composeTestRule.mainClock.advanceTimeByFrame()
            composeTestRule.onAllNodesWithContentDescription("STATE: RUNNING", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        // After click, the UI should display running state
        composeTestRule.onNodeWithContentDescription("STATE: RUNNING", substring = true).assertIsDisplayed()
        
        // Toggle stop button to turn off
        composeTestRule.onNodeWithText("STOP").performClick()
        
        composeTestRule.waitUntil(5_000) {
            composeTestRule.mainClock.advanceTimeByFrame()
            composeTestRule.onAllNodesWithContentDescription("STATE: STANDBY", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        
        // Verify it returned to the initial state
        composeTestRule.onNodeWithContentDescription("STATE: STANDBY", substring = true).assertIsDisplayed()
    }
}

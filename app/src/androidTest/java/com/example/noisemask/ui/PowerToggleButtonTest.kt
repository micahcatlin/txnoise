package com.example.noisemask.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PowerToggleButtonTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testPowerToggleButton_notPlayingState() {
        composeTestRule.setContent {
            PowerToggleButton(isPlaying = false, onToggle = {})
        }

        composeTestRule.onNodeWithText("START AUDIO").assertIsDisplayed()
    }

    @Test
    fun testPowerToggleButton_playingState() {
        composeTestRule.setContent {
            PowerToggleButton(isPlaying = true, onToggle = {})
        }

        composeTestRule.onNodeWithText("STOP AUDIO").assertIsDisplayed()
    }

    @Test
    fun testPowerToggleButton_interaction() {
        var wasToggled = false
        composeTestRule.setContent {
            PowerToggleButton(isPlaying = false, onToggle = { wasToggled = true })
        }

        // This might fail if the text is not the clickable element!
        composeTestRule.onNodeWithText("START AUDIO").performClick()

        assertTrue(wasToggled)
    }
}

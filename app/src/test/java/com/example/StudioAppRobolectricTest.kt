package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StudioAppRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `home screen displays studio title and primary import actions`() {
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("PES 2013 FACE & HAIR STUDIO").onFirst().assertIsDisplayed()
        composeRule.onNodeWithTag("home_import_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_calibration_button").assertIsDisplayed()
    }

    @Test
    fun `navigating to file manager via studio drawer displays search field`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open_studio_drawer").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_file_manager").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("file_search_input").assertIsDisplayed()
    }
}

package ai.freefall.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FreefallUiSmokeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun setupHomeHistoryAndModelSettingsAreNavigable() {
        composeRule.onNodeWithText("Meet Freefall").assertIsDisplayed()
        composeRule.onNodeWithText("Skip setup").performClick()

        composeRule.onNodeWithText("What can I help with?").assertIsDisplayed()
        composeRule.onNodeWithText("Drive").performClick()

        composeRule.onNodeWithText(
            "Android Accessibility is not enabled",
            substring = true,
        ).assertIsDisplayed()

        composeRule.onNodeWithText("History").performClick()
        composeRule.onNodeWithText("No tasks yet").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("General").assertIsDisplayed()
        composeRule.onNodeWithText("Models").performClick()
        composeRule.onNodeWithText("Planner Backend").assertIsDisplayed()
    }
}

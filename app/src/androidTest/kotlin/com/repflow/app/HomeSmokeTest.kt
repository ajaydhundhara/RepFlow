package com.repflow.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsNotEnabled
import org.junit.Rule
import org.junit.Test

class HomeSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun emptyHomeShowsAddExerciseWithoutOnboarding() {
        compose.onNodeWithText("RepFlow").assertIsDisplayed()
        compose.onNodeWithText("Your workout").assertIsDisplayed()
        compose.onNodeWithText("Add exercise").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasTestTag("exerciseName")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Exercise editor").assertIsDisplayed()
        compose.onNodeWithTag("saveExercise").assertIsNotEnabled()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Your workout").assertIsDisplayed()
    }
}

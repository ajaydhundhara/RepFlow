package com.repflow.app

import android.content.pm.ActivityInfo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.repflow.app.data.preferences.Appearance
import com.repflow.app.data.repository.*
import com.repflow.workout.model.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.util.UUID

class RoutineUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val container get() = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as RepFlowApplication).container
    @Before fun emptyRoutine() {
        runBlocking(Dispatchers.IO) { container.database.clearAllTables(); container.routines.load(); container.preferences.setAppearance(Appearance.SYSTEM) }
        compose.activityRule.scenario.recreate()
        waitReady()
    }
    @After fun cleanup() {
        runBlocking(Dispatchers.IO) { container.database.clearAllTables(); container.routines.load(); container.preferences.setAppearance(Appearance.SYSTEM) }
    }
    private fun waitTag(tag: String) = compose.waitUntil(8_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size == 1 }
    private fun waitReady() = compose.waitUntil(8_000) { compose.onAllNodes(hasText("Add exercise") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    private fun shell(command: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).use { descriptor ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
        }
    }
    private fun capture(name: String) {
        compose.activityRule.scenario.onActivity { it.window.insetsController?.hide(android.view.WindowInsets.Type.ime()) }
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(600, 5_000)
        shell("screencap -p /sdcard/Download/repflow-m2-$name.png")
    }
    private fun fill(tag: String, value: String) { compose.onNodeWithTag(tag).performScrollTo().performTextReplacement(value) }
    private fun add(exercise: ExercisePlan) {
        compose.onNodeWithText("Add exercise").performScrollTo().performClick()
        waitTag("exerciseName")
        fill("exerciseName", exercise.name)
        fill("setCount", exercise.sets.size.toString())
        compose.onNodeWithText("Apply set count").performScrollTo().performClick()
        fill("generalReps", exercise.sets.first().reps.toString())
        if (exercise.sets.map { it.reps }.distinct().size > 1) {
            compose.onNodeWithTag("sameReps").performScrollTo().performClick()
            exercise.sets.forEachIndexed { i, set -> fill("rep$i", set.reps.toString()) }
        }
        fill("hold", exercise.holdSeconds.toString()); fill("gap", exercise.repGapSeconds.toString())
        compose.onNodeWithText("Rest settings").performScrollTo().performClick()
        fill("setRest", exercise.setRestSeconds.toString()); fill("exerciseRest", exercise.restAfterSeconds.toString())
        compose.onNodeWithTag("saveExercise").assertIsEnabled().performClick()
        waitReady()
    }
    @Test fun U02_fixtureEnteredThroughUiSurvivesCloseAndReopenWith109Seconds() {
        capture("empty-light")
        val expected = fixture()
        expected.exercises.forEach(::add)
        compose.onNodeWithTag("routineTotals").assertTextEquals("10 guided reps | About 2 min")
        compose.onNodeWithText("Duration details").performClick()
        compose.onNodeWithTag("exactDuration").assertTextContains("109 configured timed seconds.", substring = true)
        compose.onNodeWithText("Start workout").assertIsEnabled()
        capture("configured-light")
        val before = runBlocking { container.routines.load() }
        assertEquals(expected.exercises.map { it.copy(id = before.plan.exercises[expected.exercises.indexOf(it)].id, sets = it.sets.mapIndexed { i, s -> s.copy(id = before.plan.exercises[expected.exercises.indexOf(it)].sets[i].id) }) }, before.plan.exercises)
        compose.activityRule.scenario.recreate(); waitReady()
        assertEquals(before, runBlocking { container.routines.load() })
        compose.onNodeWithTag("routineTotals").assertTextEquals("10 guided reps | About 2 min")
    }
    @Test fun U03_U04_duplicateMenuReorderAndDeletePreserveIndependentSettings() {
        add(fixture().exercises.first())
        compose.onNodeWithContentDescription("Actions for Squat hold").performScrollTo().performClick()
        compose.onNodeWithText("Duplicate").performClick()
        compose.waitUntil(8_000) { runBlocking { container.routines.load().plan.exercises.size == 2 } }
        val two = runBlocking { container.routines.load().plan.exercises }
        assertNotEquals(two[0].id, two[1].id)
        compose.onNodeWithTag("exercise-${two[1].id}").performScrollTo().onChildren().filter(hasContentDescription("Actions for Squat hold")).onFirst().performClick()
        compose.onNodeWithText("Move up").performClick()
        compose.waitUntil(8_000) { runBlocking { container.routines.load().plan.exercises.first().id == two[1].id } }
        compose.onNodeWithTag("exercise-${two[1].id}").performScrollTo().onChildren().filter(hasContentDescription("Actions for Squat hold")).onFirst().performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(2, runBlocking { container.routines.load().plan.exercises.size })
    }
    @Test fun U04_dragReordersAndPersistsOnDrop() {
        fixture().exercises.forEach(::add)
        val original = runBlocking { container.routines.load().plan.exercises }
        compose.onNodeWithTag("routineList").performScrollToIndex(1)
        val first = compose.onNodeWithTag("drag-${original[0].id}", useUnmergedTree = true)
        val secondCard = compose.onNodeWithTag("exercise-${original[1].id}")
        val target = secondCard.fetchSemanticsNode().boundsInRoot.center
        val source = first.fetchSemanticsNode().boundsInRoot.center
        first.performTouchInput {
            down(center); advanceEventTime(700)
            moveTo(center + Offset(0f, target.y - source.y), 700)
            up()
        }
        compose.waitUntil(8_000) { runBlocking { container.routines.load().plan.exercises.first().id == original[1].id } }
        compose.activityRule.scenario.recreate(); waitReady()
        assertEquals(original.reversed().map { it.id }, runBlocking { container.routines.load().plan.exercises.map { it.id } })
    }
    @Test fun U05_U06_customSetConfirmationInvalidFieldsAndUnsavedBack() {
        compose.onNodeWithText("Add exercise").performClick(); waitTag("exerciseName")
        fill("exerciseName", "Custom")
        compose.onNodeWithTag("sameReps").performScrollTo().performClick()
        fill("rep1", "8"); fill("rep2", "6")
        fill("setCount", "1"); compose.onNodeWithText("Apply set count").performScrollTo().performClick()
        compose.onNodeWithText("Remove customized sets?").assertIsDisplayed()
        compose.onNodeWithText("Keep sets").performClick()
        compose.onNodeWithTag("rep2").performScrollTo().assertTextContains("6")
        fill("hold", "1.5"); compose.onNodeWithTag("saveExercise").assertIsNotEnabled()
        compose.onNodeWithText("Back").performScrollTo().performClick()
        compose.onNodeWithText("Keep editing").performClick()
        compose.activityRule.scenario.recreate(); waitTag("exerciseName")
        compose.onNodeWithTag("hold").performScrollTo().assertTextContains("1.5")
        compose.onNodeWithText("Back").performScrollTo().performClick()
        compose.onNodeWithText("Discard").performClick(); waitReady()
        assertTrue(runBlocking { container.routines.load().plan.exercises.isEmpty() })
    }
    @Test fun settingsSavePreparationAppearanceAndLandscapeEditor() {
        compose.onNodeWithText("Settings").performClick(); waitTag("prepare")
        fill("prepare", "7"); compose.onNodeWithText("Save preparation").performScrollTo().performClick()
        compose.waitUntil(8_000) { compose.onAllNodesWithText("Preparation saved").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Dark").performScrollTo().performClick()
        compose.onNodeWithText("Back").performScrollTo().performClick(); waitReady()
        assertEquals(7, runBlocking { container.routines.load().plan.prepareSeconds })
        compose.onNodeWithText("Add exercise").performClick(); waitTag("exerciseName")
        fill("exerciseName", "Long exercise name that must wrap safely on a small display")
        compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        waitTag("exerciseName")
        compose.onNodeWithTag("saveExercise").assertIsDisplayed()
        compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    @Test fun U12_largeFontsDarkThemeAndLandscapeKeepEditorActionsReachable() {
        try {
            shell("settings put system font_scale 2.0")
            compose.waitUntil(8_000) { compose.activity.resources.configuration.fontScale == 2f }
            runBlocking { container.preferences.setAppearance(Appearance.DARK) }
            compose.onNodeWithText("Add exercise").performScrollTo().performClick(); waitTag("exerciseName")
            fill("exerciseName", "Long exercise name with unequal reps for accessibility")
            compose.onNodeWithTag("sameReps").performScrollTo().performClick()
            fill("rep1", "8"); fill("rep2", "6")
            compose.onNodeWithTag("saveExercise").assertIsDisplayed().assertIsEnabled()
            capture("editor-dark-large-font")
            compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE }
            compose.onNodeWithTag("saveExercise").assertIsDisplayed().assertIsEnabled()
            capture("editor-dark-large-font-landscape")
            compose.onNodeWithTag("saveExercise").performClick()
            compose.waitUntil(8_000) { runBlocking { container.routines.load().plan.exercises.size == 1 } }
            compose.onNodeWithTag("routineList").performScrollToNode(hasText("Start workout"))
            compose.onNodeWithText("Start workout").assertIsDisplayed()
            capture("configured-dark-large-font-landscape")
        } finally {
            shell("settings put system font_scale 1.0")
            compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
    }
}

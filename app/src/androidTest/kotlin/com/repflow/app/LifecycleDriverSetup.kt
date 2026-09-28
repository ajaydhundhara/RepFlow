package com.repflow.app

import androidx.test.platform.app.InstrumentationRegistry
import com.repflow.app.data.preferences.UserPreferences
import com.repflow.app.data.repository.EditorMetadata
import com.repflow.workout.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/** External driver setup only. It finishes BEFORE the production app launches or is terminated. */
class LifecycleDriverSetup {
    @Test fun seedDesignatedDebugDevice() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Opt-in external lifecycle driver setup", args.getString("m4Seed") == "replace-debug-test-data")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "com.repflow.app.debug")
        val container = (context.applicationContext as RepFlowApplication).container
        val phase = args.getString("m4Phase") ?: "HOLD"
        container.database.clearAllTables()
        val routine = container.routines.load()
        container.routines.preparation(if (phase == "PREPARE_EXERCISE") 30 else 0, routine.revision)
        val hold = if (phase in listOf("HOLD", "PAUSED")) 30L else 1L
        val sets = if (phase == "SET_REST") 2 else 1
        val reps = if (phase == "REP_GAP") 2 else 1
        repeat(if (phase == "EXERCISE_REST") 2 else 1) {
            val exercise = ExercisePlan(UUID.randomUUID(), "M4 lifecycle test", List(sets) { SetPlan(UUID.randomUUID(), reps) }, hold, 30, 30, 30)
            container.routines.saveExercise(exercise, EditorMetadata(true, reps), container.routines.load().revision)
        }
        container.preferences.setPlayback(UserPreferences(voiceEnabled = false))
    }
}

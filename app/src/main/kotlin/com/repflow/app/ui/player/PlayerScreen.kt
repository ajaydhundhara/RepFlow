package com.repflow.app.ui.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.repflow.app.platform.workout.*
import com.repflow.workout.model.*

class PlayerViewModel(val controller: WorkoutController) : ViewModel() { val state = controller.state }
fun phaseLabel(state: WorkoutState): String = when (state.phase) {
    Phase.ANNOUNCE_EXERCISE -> "Introducing exercise"
    Phase.ANNOUNCE_SET -> "Introducing set"
    Phase.PREPARE_EXERCISE -> "Get ready"
    Phase.RESUME_COUNTDOWN -> "Ready to resume"
    Phase.HOLD -> "Hold"
    Phase.REP_GAP -> "Rest between reps"
    Phase.SET_REST -> "Rest between sets"
    Phase.EXERCISE_REST -> "Next exercise in"
    Phase.PAUSED -> "Paused"
    Phase.COMPLETED -> "Workout complete"
    Phase.CANCELLED -> "Ended early"
    Phase.IDLE -> "Preparing workout"
}
@Composable fun PlayerScreen(model: PlayerViewModel, keepAwake: Boolean, onBack: () -> Unit, onRepeat: () -> Unit, openSpeechSettings: () -> Unit, notificationDenied: Boolean = false) {
    val state by model.state.collectAsStateWithLifecycle()
    val controller = model.controller
    val workout = state.workout
    val view = LocalView.current
    val awake = keepAwake && state.journey == Journey.RUNNING
    DisposableEffect(view, awake) { view.keepScreenOn = awake; onDispose { view.keepScreenOn = false } }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val paused = state.journey in listOf(Journey.PAUSED, Journey.RECOVERING, Journey.STORAGE_ERROR)
    val terminal = state.journey == Journey.TERMINAL
    val window = LocalWindowInfo.current.containerSize
    val landscape = window.width > window.height
    val primaryControl: @Composable (Modifier) -> Unit = { modifier ->
        if (state.journey == Journey.STORAGE_ERROR) Button(onClick = controller::retryPersistence, enabled = !state.saving, modifier = modifier.heightIn(min = 56.dp)) { Text("Retry saving") }
        else Button(onClick = { if (paused) controller.resume() else controller.pause() }, enabled = state.journey != Journey.STARTING && (!paused || (!state.serviceAttached && !state.saving)), modifier = modifier.heightIn(min = 64.dp).testTag("pauseResume")) { Text(if (paused) "Resume" else "Pause") }
    }
    val endControl: @Composable (Modifier) -> Unit = { modifier ->
        TextButton(onClick = { if (!paused) controller.pause(); confirming = true }, enabled = state.journey != Journey.STARTING, modifier = modifier.heightIn(min = 48.dp)) { Text("End workout") }
    }
    val skipControl: @Composable (Modifier) -> Unit = { modifier ->
        if (!paused && workout?.phase?.isRest == true) TextButton(onClick = { controller.skipRest(workout.revision) }, enabled = !state.saving, modifier = modifier.heightIn(min = 48.dp)) { Text("Skip rest") }
    }
    Scaffold(bottomBar = {
        if (!terminal && workout?.session != null && !state.needsAudioChoice) Surface(shadowElevation = 3.dp) {
            if (landscape) Row(Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                primaryControl(Modifier.weight(1f)); skipControl(Modifier.weight(1f)); endControl(Modifier.weight(1f))
            } else Column(Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                primaryControl(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { skipControl(Modifier); endControl(Modifier) }
            }
        }
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            TextButton(onClick = onBack) { Text(if (terminal) "Back to workout" else "Back") }
            if (notificationDenied) Text("Notifications are off. Use the in-app workout controls.")
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            if (state.journey == Journey.LOADING || state.journey == Journey.STARTING) { CircularProgressIndicator(); Text("Preparing your workout…"); TextButton(onClick = controller::stop, enabled = true) { Text("Cancel start") } }
            if (state.needsAudioChoice) {
                Text("Audio unavailable", style = MaterialTheme.typography.headlineMedium)
                Button(onClick = { controller.fallback(AudioMode.NORMAL) }, modifier = Modifier.fillMaxWidth()) { Text("Retry voice") }
                Button(onClick = { controller.fallback(AudioMode.TONES) }, modifier = Modifier.fillMaxWidth()) { Text("Use tones") }
                Button(onClick = { controller.fallback(AudioMode.SILENT) }, modifier = Modifier.fillMaxWidth()) { Text("Visual guidance only") }
                TextButton(onClick = openSpeechSettings) { Text("Speech settings") }
                TextButton(onClick = controller::dismissFallback) { Text("Cancel") }
            } else if (workout?.session != null) {
                val snapshot = requireNotNull(workout.session)
                val totals = PlanValidator.validate(snapshot.plan).totals
                if (terminal) {
                    Text(phaseLabel(workout), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.testTag("summaryTitle"))
                    Text("${workout.counts.reps} / ${totals?.guidedReps} guided reps", Modifier.testTag("summaryReps"))
                    Text("${workout.counts.sets} / ${totals?.sets} sets complete")
                    Text("${workout.counts.exercises} / ${totals?.exercises} exercises complete")
                    Text("Active time: ${workout.activeElapsedMs / 1_000} seconds")
                    Text("Counts describe guided repetitions, not sensor-verified movement.")
                    Button(onClick = onRepeat, enabled = !state.serviceAttached, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Repeat workout") }
                } else {
                    Text("Exercise ${workout.position.exercise + 1} of ${snapshot.plan.exercises.size}")
                    Text(workout.currentExercise?.name.orEmpty(), style = MaterialTheme.typography.headlineMedium)
                    Text("Set ${workout.position.set + 1} of ${workout.currentExercise?.sets?.size}")
                    val label = if (paused) "Paused" else phaseLabel(workout)
                    Text(label, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("phaseLabel"))
                    if (!workout.phase.isAnnouncement || paused) {
                        val remaining = if (state.journey == Journey.RECOVERING && workout.phase == Phase.HOLD) workout.phaseDurationMs else workout.remainingMs
                        val seconds = (remaining + 999) / 1_000
                        Box(Modifier.sizeIn(maxWidth = 260.dp, maxHeight = 260.dp).fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                            CircularProgressIndicator(progress = { if (workout.phaseDurationMs > 0) (remaining.toFloat() / workout.phaseDurationMs).coerceIn(0f, 1f) else 0f }, modifier = Modifier.size(180.dp).clearAndSetSemantics {}, strokeWidth = 5.dp)
                            Text(seconds.toString().padStart(2, '0'), fontSize = 64.sp, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"), modifier = Modifier.semantics { contentDescription = "$seconds seconds remaining" }.testTag("remainingSeconds"))
                        }
                        Text("seconds remaining")
                    }
                    Text("Rep ${workout.currentRepNumber} of ${workout.currentSet?.reps}", style = MaterialTheme.typography.titleLarge)
                    Text("${workout.counts.reps} guided reps completed")
                    snapshot.plan.exercises.getOrNull(workout.position.exercise + 1)?.let { Text("Next: ${it.name}") }
                    if (state.saving) Text("Saving progress…")
                }
            } else if (state.journey == Journey.STORAGE_ERROR) Button(onClick = controller::retryPersistence, enabled = !state.saving) { Text(if (state.serviceAttached) "Retry checking storage" else "Retry loading") }
        }
    }
    if (confirming) AlertDialog(onDismissRequest = { confirming = false }, title = { Text("End workout?") }, text = { Text("Your workout stays paused if you keep it. Ending saves your completed guided reps.") },
        confirmButton = { TextButton(onClick = { confirming = false; controller.stop() }, enabled = paused && !state.saving) { Text("End now") } },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text("Keep paused") } })
}

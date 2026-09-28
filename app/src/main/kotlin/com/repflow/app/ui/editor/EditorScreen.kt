package com.repflow.app.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.repflow.app.ui.*

@Composable fun EditorScreen(model: EditorViewModel, onBack: () -> Unit, previewVoice: @Composable (String, Boolean) -> Unit = { _, _ -> }) {
    val state by model.state.collectAsStateWithLifecycle()
    var discard by rememberSaveable { mutableStateOf(false) }
    var reload by rememberSaveable { mutableStateOf(false) }
    var rests by rememberSaveable { mutableStateOf(false) }
    fun back() { if (state.saving) return; if (state.dirty) discard = true else onBack() }
    BackHandler { back() }
    LaunchedEffect(state.saved) { if (state.saved) onBack() }
    Scaffold(modifier = Modifier.imePadding(), bottomBar = {
        Surface(shadowElevation = 3.dp) {
            Button(onClick = model::save, enabled = state.canSave, modifier = Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth().heightIn(min = 56.dp).testTag("saveExercise")) { Text(if (state.saving) "Saving…" else "Save exercise") }
        }
    }) { padding ->
        Column(Modifier.padding(padding).widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = { back() }, enabled = !state.saving) { Text("Back") }
            Text("Exercise editor", style = MaterialTheme.typography.headlineMedium)
            if (state.loading) CircularProgressIndicator()
            state.error?.let { ErrorNotice(it, { if (state.dirty) reload = true else model.reload() }, !state.saving) }
            if (state.routine?.activeSession == true) Text("Editing is unavailable while a workout is active or paused.")
            state.draft?.let { draft ->
                val enabled = !state.loading && !state.saving && state.routine?.activeSession == false
                val errors = state.errors
                OutlinedTextField(draft.name, { value -> model.change { it.copy(name = value) } }, Modifier.fillMaxWidth().testTag("exerciseName"), enabled = enabled,
                    label = { Text("Exercise name") }, isError = "name" in errors, supportingText = errors["name"]?.let { { Text(it) } })
                previewVoice(draft.name, enabled)
                Text("Sets and reps", style = MaterialTheme.typography.titleLarge)
                NumberField("Set count", draft.setCount, { value -> model.change { it.copy(setCount = value) } }, 1, 20, errors["setCount"], enabled, "setCount", model::applyCount)
                TextButton(onClick = model::applyCount, enabled = enabled) { Text("Apply set count") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Same reps for every set", Modifier.weight(1f).padding(top = 12.dp))
                    Switch(draft.sameReps, model::sameReps, enabled = enabled, modifier = Modifier.testTag("sameReps"))
                }
                NumberField(if (draft.sameReps) "Reps per set" else "Reps for new sets", draft.generalReps, { value -> model.change { it.withGeneral(value) } }, 1, 200, errors["generalReps"], enabled, "generalReps")
                if (!draft.sameReps) draft.sets.forEachIndexed { index, set ->
                    key(set.id) {
                        NumberField("Set ${index + 1} reps", set.reps, { value -> model.change { it.copy(sets = it.sets.mapIndexed { i, old -> if (i == index) old.copy(reps = value) else old }) } }, 1, 200, errors["rep$index"], enabled, "rep$index")
                    }
                }
                Text("Rep timing", style = MaterialTheme.typography.titleLarge)
                NumberField("Hold per rep (seconds)", draft.hold, { value -> model.change { it.copy(hold = value) } }, 1, 600, errors["hold"], enabled, "hold")
                NumberField("Gap between reps (seconds)", draft.gap, { value -> model.change { it.copy(gap = value) } }, 0, 300, errors["gap"], enabled, "gap")
                TextButton(onClick = { rests = !rests }) { Text(if (rests) "Hide rest settings" else "Rest settings") }
                if (rests) {
                    NumberField("Rest between sets (seconds)", draft.setRest, { value -> model.change { it.copy(setRest = value) } }, 0, 600, errors["setRest"], enabled, "setRest")
                    NumberField("Rest after exercise (seconds)", draft.exerciseRest, { value -> model.change { it.copy(exerciseRest = value) } }, 0, 600, errors["exerciseRest"], enabled, "exerciseRest")
                    Text("Exercise rest is used only when another exercise follows.")
                }
                errors["routine"]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text("${draft.sets.size} sets: ${draft.sets.joinToString { it.reps }} reps. Hold ${draft.hold} seconds, rest ${draft.gap} seconds between reps.")
            }
        }
    }
    if (discard || reload) AlertDialog(onDismissRequest = { discard = false; reload = false }, title = { Text("Discard unsaved changes?") }, text = { Text("Your saved exercise will stay unchanged.") },
        confirmButton = { TextButton(onClick = { val wasReload = reload; discard = false; reload = false; if (wasReload) model.reload() else onBack() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { discard = false; reload = false }) { Text("Keep editing") } })
    if (state.pendingCount != null) AlertDialog(onDismissRequest = { model.confirmCount(false) }, title = { Text("Remove customized sets?") }, text = { Text("The removed sets and their rep values will be discarded.") },
        confirmButton = { TextButton(onClick = { model.confirmCount(true) }) { Text("Remove sets") } }, dismissButton = { TextButton(onClick = { model.confirmCount(false) }) { Text("Keep sets") } })
    if (state.confirmSame) AlertDialog(onDismissRequest = { model.confirmSame(false) }, title = { Text("Replace custom reps?") }, text = { Text("Use the general rep value for every set?") },
        confirmButton = { TextButton(onClick = { model.confirmSame(true) }) { Text("Use same reps") } }, dismissButton = { TextButton(onClick = { model.confirmSame(false) }) { Text("Keep custom reps") } })
}

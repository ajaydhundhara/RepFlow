package com.repflow.app.ui.home

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.repflow.app.platform.workout.WorkoutUiState
import com.repflow.app.platform.workout.Journey
import com.repflow.app.R
import com.repflow.app.ui.*
import com.repflow.workout.model.PlanValidator
import java.util.UUID
import kotlinx.coroutines.launch

@Composable fun HomeScreen(model: HomeViewModel, onEdit: (UUID?) -> Unit, onSettings: () -> Unit, workout: WorkoutUiState, onStart: () -> Unit, onPlayer: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val routine = state.routine
    val saved = routine?.plan?.exercises.orEmpty()
    var order by remember(saved, state.busy) { mutableStateOf(saved.map { it.id }) }
    var dragging by remember { mutableStateOf<UUID?>(null) }
    var dragCenter by remember { mutableFloatStateOf(0f) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var details by rememberSaveable { mutableStateOf(false) }
    val lazy = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val enabled = routine != null && !workout.active && !routine.activeSession && !state.busy && !state.loading
    val totals = routine?.plan?.let { PlanValidator.validate(it).totals }
    val density = LocalDensity.current
    val compact = LocalWindowInfo.current.containerSize.height / density.density / density.fontScale < 480
    val footer: @Composable () -> Unit = {
        if (saved.isNotEmpty()) Surface(shadowElevation = 3.dp) {
            Column(Modifier.navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                totals?.let { Text("${it.guidedReps} guided reps | About ${(it.timedSeconds + 59) / 60} min", Modifier.testTag("routineTotals")) }
                TextButton(onClick = { details = !details }) { Text("Duration details") }
                if (details) totals?.let { Text("${it.timedSeconds} configured timed seconds. Plus brief voice introductions.", Modifier.testTag("exactDuration")) }
                Button(onClick = if (workout.active) onPlayer else onStart, enabled = (workout.active || totals != null) && !state.busy && workout.journey != Journey.LOADING, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(if (workout.active) "Return to workout" else "Start workout") }
            }
        }
    }
    Scaffold(bottomBar = { if (!compact) footer() }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize().testTag("routineList"), state = lazy, contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item("heading") {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.home_title), style = MaterialTheme.typography.headlineLarge)
                TextButton(onClick = onSettings) { Text("Settings") }
                workout.message?.let { Text(it) }
                if (workout.active) TextButton(onClick = onPlayer) { Text("Return to workout") }
                if (state.loading) CircularProgressIndicator()
                state.error?.let { ErrorNotice(it, model::reload, !state.busy) }
                if (routine?.activeSession == true) Text("Editing is unavailable while a workout is active or paused.")
                if (!state.loading && state.error == null && saved.isEmpty()) {
                    Text(stringResource(R.string.home_description))
                    Text(stringResource(R.string.home_empty))
                }
            }
            items(order, key = { it.toString() }) { id ->
                val exercise = saved.find { it.id == id } ?: return@items
                val index = order.indexOf(id)
                var menu by remember { mutableStateOf(false) }
                Card(onClick = { onEdit(id) }, enabled = enabled && dragging == null, modifier = Modifier.fillMaxWidth().testTag("exercise-$id")) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(exercise.name, style = MaterialTheme.typography.titleLarge)
                        Text("${exercise.sets.size} sets | ${exercise.sets.joinToString(" / ") { it.reps.toString() }} reps")
                        Text("${exercise.holdSeconds}s hold | ${exercise.repGapSeconds}s gap")
                        Row {
                            TextButton(onClick = { menu = true }, enabled = enabled, modifier = Modifier.semantics { contentDescription = "Actions for ${exercise.name}" }) { Text("Actions") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; onEdit(id) })
                                DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; model.duplicate(id) })
                                DropdownMenuItem(text = { Text("Move up") }, enabled = index > 0, onClick = { menu = false; model.reorder(order.toMutableList().apply { add(index - 1, removeAt(index)) }) })
                                DropdownMenuItem(text = { Text("Move down") }, enabled = index < order.lastIndex, onClick = { menu = false; model.reorder(order.toMutableList().apply { add(index + 1, removeAt(index)) }) })
                                DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; deleteId = id.toString() })
                            }
                            Text("≡", Modifier.size(48.dp).testTag("drag-$id").semantics {
                                contentDescription = "Reorder ${exercise.name}. Long press and drag, or use Actions."
                                customActions = listOf(CustomAccessibilityAction("Move up") {
                                    if (enabled && index > 0) { model.reorder(order.toMutableList().apply { add(index - 1, removeAt(index)) }); true } else false
                                }, CustomAccessibilityAction("Move down") {
                                    if (enabled && index < order.lastIndex) { model.reorder(order.toMutableList().apply { add(index + 1, removeAt(index)) }); true } else false
                                })
                            }.pointerInput(id, enabled) {
                                if (enabled) detectDragGesturesAfterLongPress(
                                    onDragStart = { dragging = id; lazy.layoutInfo.visibleItemsInfo.find { it.key == id.toString() }?.let { dragCenter = it.offset + it.size / 2f } },
                                    onDragCancel = { dragging = null; order = saved.map { it.id } },
                                    onDragEnd = { dragging = null; if (order != saved.map { it.id }) model.reorder(order) },
                                    onDrag = { change, amount ->
                                        change.consume(); dragCenter += amount.y
                                        val target = lazy.layoutInfo.visibleItemsInfo.find { it.key != id.toString() && it.key in order.map(UUID::toString) && dragCenter >= it.offset && dragCenter <= it.offset + it.size }
                                        target?.let { item ->
                                            val from = order.indexOf(id); val to = order.indexOfFirst { it.toString() == item.key }
                                            if (from >= 0 && to >= 0 && from != to) order = order.toMutableList().apply { add(to, removeAt(from)) }
                                        }
                                        val viewport = lazy.layoutInfo
                                        val scroll = when { dragCenter > viewport.viewportEndOffset - 80 -> 24f; dragCenter < viewport.viewportStartOffset + 80 -> -24f; else -> 0f }
                                        if (scroll != 0f) scope.launch { lazy.scroll { scrollBy(scroll) } }
                                    })
                            })
                        }
                        if (dragging == id) Text("Moving ${exercise.name}")
                    }
                }
            }
            item("add") {
                Button(onClick = { onEdit(null) }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.add_exercise)) }

            }
            if (compact) item("footer") { footer() }
        }
    }
    deleteId?.let { text -> AlertDialog(onDismissRequest = { deleteId = null }, title = { Text("Delete exercise?") }, text = { Text("This removes the exercise from your saved routine.") },
        confirmButton = { TextButton(onClick = { deleteId = null; model.delete(UUID.fromString(text)) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Cancel") } }) }
}

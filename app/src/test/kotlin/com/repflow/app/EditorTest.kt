package com.repflow.app

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import com.repflow.app.data.repository.*
import com.repflow.app.ui.*
import com.repflow.app.ui.editor.*
import com.repflow.workout.model.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class EditorTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun cleanup() { store.clear(); Dispatchers.resetMain() }
    private fun <T : ViewModel> own(model: T): T = model.also { store.put(UUID.randomUUID().toString(), it) }
    private fun draft() = EditorDraft(UUID.randomUUID().toString(), name = "Exercise")
    @Test fun rawInvalidNumbersAndUnicodeLimitsNeverCoerceToValidValues() {
        for (invalid in listOf("", "-1", "1.5", "9999999999999999999999999999999", "0", "601")) assertTrue(draft().copy(hold = invalid).errors(null).containsKey("hold"))
        assertTrue(draft().copy(name = "😀".repeat(60), gap = "0", setRest = "0", exerciseRest = "0").errors(null).isEmpty())
        assertTrue(draft().copy(name = "😀".repeat(61)).errors(null).containsKey("name"))
    }
    @Test fun durationValidationUsesWholeRoutineAndExactFourHourLimit() {
        val d = draft().copy(sets = listOf(DraftSet(UUID.randomUUID().toString(), "24")), setCount = "1", generalReps = "24", hold = "600", gap = "0")
        val plan = WorkoutPlan(UUID.randomUUID(), emptyList(), 0)
        assertTrue(d.errors(plan).isEmpty())
        assertTrue(d.errors(plan.copy(prepareSeconds = 1)).containsKey("routine"))
    }
    @Test fun customRepModeAndIncreasingSetsPreserveExistingValuesAndIds() {
        val original = draft().copy(sameReps = false)
        val changed = original.withGeneral("8").resize(4)
        assertEquals(original.sets, changed.sets.take(3)); assertEquals("8", changed.sets.last().reps)
        val same = original.unify().withGeneral("7")
        assertTrue(same.sets.all { it.reps == "7" })
    }
    @Test fun customRemovalAndUnificationRequireExplicitConfirmation() = runTest(dispatcher) {
        val repo = FakeRoutines(); val vm = own(EditorViewModel(repo, SavedStateHandle(), UUID.randomUUID(), true)); runCurrent()
        vm.change { it.copy(name = "Hold", sameReps = false, sets = it.sets.mapIndexed { i, s -> s.copy(reps = (10 - i).toString()) }, setCount = "1") }
        val original = vm.state.value.draft!!.sets
        vm.applyCount(); assertEquals(1, vm.state.value.pendingCount); assertEquals(original, vm.state.value.draft!!.sets)
        vm.confirmCount(false); assertEquals("3", vm.state.value.draft!!.setCount); assertEquals(original, vm.state.value.draft!!.sets)
        vm.sameReps(true); assertTrue(vm.state.value.confirmSame)
        vm.confirmSame(false); assertEquals(original, vm.state.value.draft!!.sets)
        vm.sameReps(true); vm.confirmSame(true); assertTrue(vm.state.value.draft!!.sets.all { it.reps == "10" })
        vm.change { it.copy(sameReps = false, setCount = "1") }; vm.applyCount(); vm.confirmCount(true)
        assertEquals(1, vm.state.value.draft!!.sets.size)
    }
    @Test fun failedSaveKeepsDraftAndDuplicateTapsIssueOneWriteThenRetrySucceeds() = runTest(dispatcher) {
        val repo = FakeRoutines(); repo.fail = true
        val vm = own(EditorViewModel(repo, SavedStateHandle(), UUID.randomUUID(), true)); runCurrent()
        vm.change { it.copy(name = "Plank") }; vm.save(); vm.save(); runCurrent()
        assertEquals(1, repo.writes); assertEquals("Plank", vm.state.value.draft!!.name)
        assertNotNull(vm.state.value.error); assertFalse(vm.state.value.saved); assertTrue(vm.state.value.dirty)
        repo.fail = false; vm.save(); runCurrent()
        assertTrue(vm.state.value.saved); assertEquals(2, repo.writes)
    }
    @Test fun handleRestoresDraftWithoutOverwritingSavedData() = runTest(dispatcher) {
        val repo = FakeRoutines(); val id = UUID.randomUUID(); val handle = SavedStateHandle()
        val vm = own(EditorViewModel(repo, handle, id, true)); runCurrent()
        vm.change { it.copy(name = "Unsaved", hold = "") }
        val restoredHandle = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })
        val restored = own(EditorViewModel(repo, restoredHandle, id, true)); runCurrent()
        assertEquals(vm.state.value.draft, restored.state.value.draft); assertTrue(restored.state.value.dirty)
        assertEquals(0, repo.writes); assertFalse(restored.state.value.canSave)
    }
    @Test fun staleRestoredDraftRequiresReloadAndActiveSessionDisablesSaving() = runTest(dispatcher) {
        val repo = FakeRoutines(); val handle = SavedStateHandle(); val id = UUID.randomUUID()
        val vm = own(EditorViewModel(repo, handle, id, true)); runCurrent(); vm.change { it.copy(name = "Draft") }
        repo.record.value = repo.record.value.copy(revision = 2)
        val restored = own(EditorViewModel(repo, handle, id, true)); runCurrent()
        assertTrue(restored.state.value.conflict); assertFalse(restored.state.value.canSave)
        restored.reload(); runCurrent(); assertFalse(restored.state.value.conflict)
        repo.record.value = repo.record.value.copy(activeSession = true)
        restored.reload(); runCurrent(); restored.change { it.copy(name = "Blocked") }
        assertFalse(restored.state.value.canSave)
    }
    @Test fun homeReadFailureIsAnErrorRatherThanAnEmptyRoutine() = runTest(dispatcher) {
        val repo = FakeRoutines(); repo.readFailure = true
        val vm = own(HomeViewModel(repo)); runCurrent()
        assertNotNull(vm.state.value.error); assertNull(vm.state.value.routine); assertFalse(vm.state.value.loading)
        repo.readFailure = false; vm.reload(); runCurrent(); assertNotNull(vm.state.value.routine); assertNull(vm.state.value.error)
    }
    @Test fun preparationRejectsInvalidInputAndRetainsFailures() = runTest(dispatcher) {
        val repo = FakeRoutines(); val vm = own(SettingsViewModel(repo, SavedStateHandle())); runCurrent()
        vm.change("1.5"); vm.save(); runCurrent(); assertEquals(0, repo.writes)
        repo.fail = true; vm.change("7"); vm.save(); runCurrent()
        assertNotNull(vm.state.value.error); assertEquals("7", vm.state.value.prepare)
        repo.fail = false; vm.save(); runCurrent(); assertTrue(vm.state.value.saved)
    }
}

private class FakeRoutines : RoutineRepository {
    val record = MutableStateFlow(StoredRoutine(WorkoutPlan(UUID.randomUUID(), emptyList()), 0, emptyMap()))
    var writes = 0; var fail = false; var readFailure = false
    override fun observe(): Flow<StoredRoutine> = flow { if (readFailure) error("injected read failure"); emitAll(record) }
    override suspend fun load() = record.value
    override suspend fun saveExercise(exercise: ExercisePlan, metadata: EditorMetadata, expectedRevision: Long) { writes++; if (fail) error("injected write failure") }
    override suspend fun duplicate(id: UUID, expectedRevision: Long) = Unit
    override suspend fun delete(id: UUID, expectedRevision: Long) = Unit
    override suspend fun reorder(ids: List<UUID>, expectedRevision: Long) = Unit
    override suspend fun preparation(seconds: Long, expectedRevision: Long) { writes++; if (fail) error("injected write failure"); record.value = record.value.copy(plan = record.value.plan.copy(prepareSeconds = seconds), revision = record.value.revision + 1) }
}

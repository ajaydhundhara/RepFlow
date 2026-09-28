package com.repflow.app.ui.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.repflow.app.data.repository.*
import com.repflow.app.ui.userMessage
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class EditorUiState(val draft: EditorDraft? = null, val routine: StoredRoutine? = null, val error: String? = null, val loading: Boolean = true, val saving: Boolean = false,
    val saved: Boolean = false, val dirty: Boolean = false, val pendingCount: Int? = null, val confirmSame: Boolean = false, val conflict: Boolean = false) {
    val errors get() = draft?.errors(routine?.plan).orEmpty()
    val canSave get() = !loading && !saving && !saved && !conflict && routine?.activeSession == false && draft != null && errors.isEmpty() && pendingCount == null && !confirmSame
}
class EditorViewModel(private val repository: RoutineRepository, private val handle: SavedStateHandle, private val id: UUID, private val isNew: Boolean) : ViewModel() {
    private val mutable = MutableStateFlow(EditorUiState())
    val state = mutable.asStateFlow()
    private var initial = ""
    init { load(false) }
    fun reload() = load(true)
    private fun load(discard: Boolean) {
        if (mutable.value.saving) return
        mutable.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val routine = repository.load()
                val stored: String? = if (discard) null else handle["draft"]
                val draft = stored?.let { Json.decodeFromString<EditorDraft>(it) } ?: if (isNew) EditorDraft(id.toString()) else {
                    val exercise = routine.plan.exercises.find { it.id == id } ?: throw DataConflict()
                    EditorDraft.from(exercise, routine.metadata.getValue(id))
                }
                initial = if (stored != null) handle["initial"] ?: stored else Json.encodeToString(draft)
                val revision: Long = if (stored != null) handle["revision"] ?: routine.revision else routine.revision
                handle["revision"] = revision; handle["initial"] = initial; handle["draft"] = Json.encodeToString(draft)
                val conflict = revision != routine.revision
                mutable.value = EditorUiState(draft, routine, if (conflict) DataConflict().message else null, loading = false, dirty = Json.encodeToString(draft) != initial, conflict = conflict)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                mutable.update { it.copy(loading = false, error = userMessage(e)) }
            }
        }
    }
    fun change(transform: (EditorDraft) -> EditorDraft) {
        val s = mutable.value
        if (s.saving || s.loading || s.saved || s.routine?.activeSession == true) return
        val draft = transform(s.draft ?: return)
        val text = Json.encodeToString(draft)
        handle["draft"] = text
        mutable.update { it.copy(draft = draft, dirty = text != initial) }
    }
    fun applyCount() {
        val draft = mutable.value.draft ?: return
        val count = draft.setCount.toIntOrNull()?.takeIf { it in 1..20 } ?: return
        if (count == draft.sets.size) return
        if (count < draft.sets.size && !draft.sameReps) mutable.update { it.copy(pendingCount = count) }
        else change { it.resize(count) }
    }
    fun confirmCount(accept: Boolean) {
        val count = mutable.value.pendingCount ?: return
        change { if (accept) it.resize(count) else it.copy(setCount = it.sets.size.toString()) }
        mutable.update { it.copy(pendingCount = null) }
    }
    fun sameReps(enabled: Boolean) {
        val draft = mutable.value.draft ?: return
        if (enabled && draft.sets.any { it.reps != draft.generalReps }) mutable.update { it.copy(confirmSame = true) }
        else change { if (enabled) it.unify() else it.copy(sameReps = false) }
    }
    fun confirmSame(accept: Boolean) {
        if (accept) change { it.unify() }
        mutable.update { it.copy(confirmSame = false) }
    }
    fun save() {
        val s = mutable.value
        if (!s.canSave) return
        val draft = requireNotNull(s.draft)
        mutable.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                repository.saveExercise(requireNotNull(draft.parsed()), EditorMetadata(draft.sameReps, draft.generalReps.toInt()), requireNotNull(handle.get<Long>("revision")))
                mutable.update { it.copy(saving = false, saved = true, dirty = false) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                mutable.update { it.copy(saving = false, error = userMessage(e), conflict = e is DataConflict || e is ActiveSessionConflict) }
            }
        }
    }
}

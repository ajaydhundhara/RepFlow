package com.repflow.app.ui

import androidx.lifecycle.*
import com.repflow.app.data.repository.*
import com.repflow.app.data.preferences.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

fun userMessage(error: Exception): String = when (error) {
    is DataConflict, is ActiveSessionConflict, is InvalidStoredData, is InvalidRoutine -> error.message ?: "Unable to save. Please retry."
    else -> "Unable to access saved data. Your changes have been kept. Please retry."
}
data class HomeUiState(val routine: StoredRoutine? = null, val loading: Boolean = true, val busy: Boolean = false, val error: String? = null)
class HomeViewModel(private val repository: RoutineRepository) : ViewModel() {
    private val mutable = MutableStateFlow(HomeUiState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    init { reload() }
    fun reload() {
        if (mutable.value.busy) return
        job?.cancel(); mutable.value = HomeUiState()
        job = viewModelScope.launch {
            try { repository.observe().collect { routine -> mutable.update { it.copy(routine = routine, loading = false) } } }
            catch (e: Exception) { if (e is CancellationException) throw e; mutable.update { it.copy(loading = false, error = userMessage(e)) } }
        }
    }
    private fun action(block: suspend (StoredRoutine) -> Unit) {
        val routine = mutable.value.routine ?: return
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try { block(routine) }
            catch (e: Exception) { if (e is CancellationException) throw e; mutable.update { it.copy(error = userMessage(e)) } }
            finally { mutable.update { it.copy(busy = false) } }
        }
    }
    fun duplicate(id: UUID) = action { repository.duplicate(id, it.revision) }
    fun delete(id: UUID) = action { repository.delete(id, it.revision) }
    fun reorder(ids: List<UUID>) = action { repository.reorder(ids, it.revision) }
}
data class SettingsUiState(val prepare: String = "5", val routine: StoredRoutine? = null, val loading: Boolean = true, val saving: Boolean = false, val error: String? = null, val saved: Boolean = false, val conflict: Boolean = false)
class SettingsViewModel(private val routines: RoutineRepository, private val handle: SavedStateHandle) : ViewModel() {
    private val mutable = MutableStateFlow(SettingsUiState())
    val state = mutable.asStateFlow()
    init { reload(false) }
    fun reload(discard: Boolean = true) {
        if (mutable.value.saving) return
        viewModelScope.launch {
            try {
                val routine = routines.load()
                val text = if (discard) routine.plan.prepareSeconds.toString() else handle["prepare"] ?: routine.plan.prepareSeconds.toString()
                val revision = if (discard) routine.revision else handle.get<Long>("revision") ?: routine.revision
                handle["revision"] = revision; handle["prepare"] = text
                mutable.value = SettingsUiState(text, routine, loading = false, conflict = revision != routine.revision, error = if (revision != routine.revision) DataConflict().message else null)
            } catch (e: Exception) { if (e is CancellationException) throw e; mutable.update { it.copy(loading = false, error = userMessage(e)) } }
        }
    }
    fun change(value: String) { if (!mutable.value.saving) { handle["prepare"] = value; mutable.update { it.copy(prepare = value, saved = false) } } }
    fun save() {
        val s = mutable.value
        val number = s.prepare.toLongOrNull()?.takeIf { s.prepare.matches(Regex("[0-9]+")) && it in 0..30 } ?: return
        if (s.saving || s.loading || s.conflict || s.routine == null) return
        mutable.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                routines.preparation(number, requireNotNull(handle.get<Long>("revision")))
                val next = routines.load(); handle["revision"] = next.revision
                mutable.update { it.copy(saving = false, routine = next, saved = true) }
            } catch (e: Exception) { if (e is CancellationException) throw e; mutable.update { it.copy(saving = false, error = userMessage(e), conflict = e is DataConflict || e is ActiveSessionConflict) } }
        }
    }
}
data class AppearanceState(val appearance: Appearance = Appearance.SYSTEM, val error: String? = null, val preferences: UserPreferences = UserPreferences())
class AppearanceViewModel(private val preferences: PreferencesRepository) : ViewModel() {
    private val mutable = MutableStateFlow(AppearanceState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    init { reload() }
    fun reload() {
        job?.cancel()
        job = viewModelScope.launch {
            try { preferences.preferences.collect { mutable.value = AppearanceState(it.appearance, preferences = it) } }
            catch (e: Exception) { if (e is CancellationException) throw e; mutable.update { it.copy(error = userMessage(e)) } }
        }
    }
    fun change(appearance: Appearance) = viewModelScope.launch {
        try { preferences.setAppearance(appearance) }
        catch (e: Exception) { if (e is CancellationException) throw e; mutable.update { it.copy(error = userMessage(e)) } }
    }
}

package com.repflow.app.ui.player

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.repflow.app.data.preferences.*
import com.repflow.app.data.repository.RoutineRepository
import com.repflow.app.platform.audio.VoicePreview
import com.repflow.app.platform.workout.WorkoutController
import com.repflow.workout.model.HoldSecondMode
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class PlaybackSettingsState(val preferences: UserPreferences = UserPreferences(), val locked: Boolean = true, val saving: Boolean = false, val error: String? = null)
class PlaybackSettingsViewModel(private val preferences: PreferencesRepository, private val routines: RoutineRepository, private val controller: WorkoutController) : ViewModel() {
    private val mutable = MutableStateFlow(PlaybackSettingsState())
    val state = mutable.asStateFlow()
    init { viewModelScope.launch {
        try { combine(preferences.preferences, routines.observe(), controller.state) { p, r, s -> Triple(p, r.activeSession, s.active) }.collect { (p, active, preparing) -> mutable.update { it.copy(preferences = p, locked = active || preparing) } } }
        catch (e: Exception) { if (e is CancellationException) throw e; mutable.update { it.copy(error = "Playback settings could not be read.") } }
    } }
    fun update(change: (UserPreferences) -> UserPreferences) {
        if (mutable.value.locked || mutable.value.saving || controller.state.value.active) return
        val next = change(mutable.value.preferences)
        mutable.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try { if (!routines.load().activeSession && !controller.state.value.active) preferences.setPlayback(next) }
            catch (e: Exception) { if (e is CancellationException) throw e; mutable.update { it.copy(error = "Settings could not be saved. Please retry.") } }
            finally { mutable.update { it.copy(saving = false) } }
        }
    }
}
@Composable fun PlaybackSettings(model: PlaybackSettingsViewModel, preview: VoicePreview, openSpeechSettings: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val voice by preview.state.collectAsStateWithLifecycle()
    val enabled = !state.locked && !state.saving
    val p = state.preferences
    DisposableEffect(preview) { onDispose { preview.cancel() } }
    Text("Workout guidance", style = MaterialTheme.typography.titleLarge)
    if (state.locked) Text("End the current workout before changing guidance settings.")
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Toggle("Voice guidance", p.voiceEnabled, enabled) { value -> model.update { it.copy(voiceEnabled = value) } }
    Text("Hold-second cues")
    HoldSecondMode.entries.forEach { mode ->
        Row { RadioButton(p.holdSecondMode == mode, onClick = { model.update { it.copy(holdSecondMode = mode) } }, enabled = enabled)
            TextButton(onClick = { model.update { it.copy(holdSecondMode = mode) } }, enabled = enabled) { Text(when (mode) { HoldSecondMode.TICKS -> "Ticks"; HoldSecondMode.SPOKEN -> "Spoken seconds"; HoldSecondMode.OFF -> "Off" }) } }
    }
    Toggle("Haptics", p.hapticsEnabled, enabled) { value -> model.update { it.copy(hapticsEnabled = value) } }
    Toggle("Keep display awake", p.keepScreenAwake, enabled) { value -> model.update { it.copy(keepScreenAwake = value) } }
    Text("Changes apply to your next workout.")
    TextButton(onClick = { preview.preview("Ready for your workout") }, enabled = enabled && !voice.busy) { Text("Preview voice") }
    TextButton(onClick = { preview.preview("Voice selection", listOnly = true) }, enabled = enabled && !voice.busy) { Text("Load installed local voices") }
    if (voice.busy) Text("Preparing voice…")
    voice.message?.let { Text(it) }
    TextButton(onClick = { model.update { it.copy(preferredLocalVoice = null) } }, enabled = enabled) { Text(if (p.preferredLocalVoice == null) "Automatic local voice ✓" else "Use automatic local voice") }
    voice.voices.forEach { option -> TextButton(onClick = { model.update { it.copy(preferredLocalVoice = option.id) } }, enabled = enabled) { Text(option.label + if (p.preferredLocalVoice == option.id) " ✓" else "") } }
    TextButton(onClick = openSpeechSettings, enabled = enabled) { Text("System speech settings") }
}
@Composable private fun Toggle(label: String, value: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(value, onCheckedChange = change, enabled = enabled, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = label })
    }
}

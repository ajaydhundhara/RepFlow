package com.repflow.app.platform.audio

import android.content.Context
import com.repflow.app.data.preferences.PreferencesRepository
import com.repflow.app.data.repository.RoutineRepository
import com.repflow.app.platform.workout.*
import com.repflow.workout.Clock
import com.repflow.workout.engine.*
import com.repflow.workout.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

data class PreviewState(val busy: Boolean = false, val message: String? = null, val voices: List<LocalVoice> = emptyList())
/** Preview audio has exclusive ownership; it is not a session runner and never persists workout state. */
class VoicePreview(private val context: Context, private val clock: Clock, private val preferences: PreferencesRepository, private val routines: RoutineRepository, private val workouts: WorkoutController) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(PreviewState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var player: AndroidCuePlayer? = null
    private var generation = 0L
    fun cancel() { generation++; job?.cancel(); job = null; player?.close(); player = null; mutable.update { it.copy(busy = false) } }
    fun preview(text: String, listOnly: Boolean = false) {
        cancel()
        if (workouts.state.value.active || text.isBlank()) return
        mutable.update { it.copy(busy = true, message = null) }
        val owner = generation
        job = scope.launch {
            try {
                if (routines.load().activeSession || workouts.state.value.active) { mutable.update { it.copy(busy = false) }; return@launch }
                val prefs = preferences.preferences.first()
                ensureActive()
                if (owner != generation) return@launch
                val audio = AndroidCuePlayer(context, clock, scope, interrupted = { if (owner == generation) cancel() })
                player = audio
                val ready = audio.prepare(true, prefs.preferredLocalVoice, AudioMode.NORMAL)
                ensureActive()
                if (owner != generation) return@launch
                mutable.update { it.copy(voices = audio.voices) }
                if (ready is AudioReadiness.Unavailable) { mutable.update { it.copy(message = ready.message) }; audio.close(); mutable.update { it.copy(busy = false) }; return@launch }
                if (listOnly) { audio.close(); mutable.update { it.copy(busy = false) }; return@launch }
                val id = UUID.randomUUID()
                val state = WorkoutState(session = SessionSnapshot(id, WorkoutPlan(UUID.randomUUID(), emptyList())), revision = 1)
                audio.play(CueRequest(CueId(id, 1, CueKind.EXERCISE), clock.nowMs(), clock.nowMs() + 8_000, true, 2, exerciseName = text.trim()), { state }) { result ->
                    if (owner == generation && (result is Command.AnnouncementFinished || result is Command.AnnouncementFailed)) { audio.close(); mutable.update { it.copy(busy = false, message = if (result is Command.AnnouncementFailed) "Voice preview failed." else null) } }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (owner == generation) { player?.close(); mutable.update { it.copy(busy = false, message = "Voice preview is unavailable.") } } }
        }
    }
}

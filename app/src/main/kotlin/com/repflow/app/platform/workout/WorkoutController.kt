package com.repflow.app.platform.workout

import com.repflow.app.data.repository.SessionRepository
import com.repflow.app.platform.service.WorkoutService
import com.repflow.workout.engine.Command
import com.repflow.workout.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

enum class Journey { LOADING, IDLE, STARTING, RUNNING, PAUSED, RECOVERING, STORAGE_ERROR, TERMINAL }
enum class AudioMode { NORMAL, TONES, SILENT }
data class WorkoutUiState(
    val journey: Journey = Journey.LOADING,
    val workout: WorkoutState? = null,
    val saving: Boolean = false,
    val message: String? = null,
    val needsAudioChoice: Boolean = false,
    val serviceAttached: Boolean = false,
) {
    val active get() = journey !in listOf(Journey.IDLE, Journey.TERMINAL, Journey.LOADING) || serviceAttached
}
interface WorkoutController {
    val state: StateFlow<WorkoutUiState>
    fun refresh()
    fun start()
    fun resume()
    fun pause()
    fun skipRest(revision: Long)
    fun stop()
    fun retryPersistence()
    fun fallback(mode: AudioMode)
    fun dismissFallback()
}

/** Application-lifetime facade only. The live engine and command endpoint belong to the Service. */
class AndroidWorkoutController(
    private val sessions: SessionRepository,
    private val launcher: ServiceLauncher,
    private val notifications: NotificationStatusReader,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : WorkoutController {
    private val notificationState = MutableStateFlow(NotificationStatus.AVAILABLE)
    val notificationStatus = notificationState.asStateFlow()
    private var generation = 0L
    private var waitingLaunch: ServiceRequest? = null
    private val mutable = MutableStateFlow(WorkoutUiState())
    override val state = mutable.asStateFlow()
    private var owner: Ownership? = null
    private var endpoint: ((Command) -> Boolean)? = null
    private var refreshJob: Job? = null
    private var request: Pair<String, UUID>? = null
    var cancelPreview: () -> Unit = {}
    init { refresh() }
    override fun refresh() {
        notificationState.value = notifications.read()
        if (owner != null || mutable.value.journey == Journey.STARTING || mutable.value.needsAudioChoice) return
        refreshJob?.cancel()
        val observedGeneration = generation
        refreshJob = scope.launch {
            try {
                val checkpoint = sessions.recoverable()
                val summary = if (checkpoint == null) sessions.latestSummary() else null
                if (observedGeneration == generation && owner == null && mutable.value.journey != Journey.STARTING) mutable.value = when {
                    checkpoint != null -> WorkoutUiState(Journey.RECOVERING, checkpoint.state, message = if (checkpoint.state.deliberatelyPaused) "Your paused workout is ready." else "Guidance was interrupted. An unfinished hold restarts in full when you resume.")
                    summary != null -> WorkoutUiState(Journey.TERMINAL, summary.state)
                    else -> WorkoutUiState(Journey.IDLE)
                }
            } catch (e: Exception) { if (e is CancellationException) throw e; if (observedGeneration == generation && owner == null) mutable.value = WorkoutUiState(Journey.STORAGE_ERROR, message = "Saved workout could not be read. Data has been preserved. Retry loading.") }
        }
    }
    override fun start() {
        if ((mutable.value.active && mutable.value.journey != Journey.TERMINAL) || mutable.value.journey == Journey.LOADING) return
        launch(WorkoutService.START, UUID.randomUUID(), AudioMode.NORMAL)
    }
    override fun resume() {
        val s = mutable.value
        if (s.saving || s.needsAudioChoice || s.journey !in listOf(Journey.PAUSED, Journey.RECOVERING)) return
        s.workout?.session?.sessionId?.let { launch(WorkoutService.RESUME, it, AudioMode.NORMAL) }
    }
    private fun launch(action: String, id: UUID, mode: AudioMode) {
        refreshJob?.cancel(); cancelPreview()
        request = action to id
        mutable.update { it.copy(journey = Journey.STARTING, saving = false, needsAudioChoice = false, message = null) }
        val next = ServiceRequest(action, id, mode, ++generation)
        if (owner != null) waitingLaunch = next else dispatch(next)
    }
    private fun dispatch(next: ServiceRequest) {
        try { launcher.launch(next) }
        catch (_: RuntimeException) { if (next.generation == generation) failed("Workout service could not start. Return to the app and retry.") }
    }
    fun requested(id: UUID, value: Long): Boolean = value == generation && request?.second == id && mutable.value.journey == Journey.STARTING

    private fun send(make: (UUID) -> Command) { (if (mutable.value.journey == Journey.STARTING) request?.second else mutable.value.workout?.session?.sessionId ?: request?.second)?.let { id ->
        val accepted = endpoint?.invoke(make(id))
        if (accepted == false) mutable.update { it.copy(message = "Controls are busy. Please retry.") }
    } }
    override fun pause() = send { Command.Pause(it) }
    override fun skipRest(revision: Long) = send { Command.SkipRest(it, revision) }
    override fun stop() {
        waitingLaunch = null
        if (endpoint != null) send { Command.Stop(it) }
        else if (mutable.value.journey == Journey.STARTING) { generation++; failed("Workout stopped before guidance started.") }
        else mutable.value.workout?.session?.sessionId?.let { launch(WorkoutService.END, it, AudioMode.SILENT) }
    }
    override fun retryPersistence() { if (endpoint != null) send { Command.RetryPersistence(it) } else refresh() }
    override fun fallback(mode: AudioMode) { if (mutable.value.needsAudioChoice) request?.let { launch(it.first, it.second, mode) } }
    override fun dismissFallback() { mutable.update { it.copy(journey = Journey.IDLE, needsAudioChoice = false) }; refresh() }
    fun attach(token: Ownership, command: (Command) -> Boolean): Boolean {
        if (owner != null || !token.acceptsStartup) return false
        owner = token; endpoint = command; mutable.update { it.copy(serviceAttached = true) }; return true
    }
    fun publish(token: Ownership, value: CoordinatorState) {
        if (owner !== token || !token.acceptsResults || waitingLaunch != null) return
        val w = value.workout
        val journey = when {
            value.stalled || w.storageError -> Journey.STORAGE_ERROR
            w.phase.isTerminal -> Journey.TERMINAL
            w.phase == Phase.PAUSED -> Journey.PAUSED
            w.session == null -> Journey.STARTING
            else -> Journey.RUNNING
        }
        mutable.value = WorkoutUiState(journey, w, value.saving, value.warning, serviceAttached = true)
    }
    fun detach(token: Ownership) {
        if (owner !== token) return
        endpoint = null; owner = null
        mutable.update { it.copy(serviceAttached = false) }
        val next = waitingLaunch; waitingLaunch = null
        if (next != null) dispatch(next)
        else if (mutable.value.journey == Journey.STARTING) { failed("Workout was interrupted during startup. Please retry."); refresh() }
    }
    fun audioUnavailable(token: Ownership, message: String) {
        if (owner === token && token.acceptsResults && waitingLaunch == null) mutable.update { it.copy(journey = Journey.PAUSED, message = message, needsAudioChoice = true) }
    }
    fun failed(token: Ownership, message: String) { if (owner === token && token.acceptsResults && waitingLaunch == null) failed(message) }
    private fun failed(message: String) { mutable.update { it.copy(journey = when { it.workout?.phase?.isTerminal == true -> Journey.TERMINAL; it.workout?.session != null -> Journey.RECOVERING; else -> Journey.IDLE }, message = message, saving = false) } }
}

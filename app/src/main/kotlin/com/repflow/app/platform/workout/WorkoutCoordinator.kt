package com.repflow.app.platform.workout

import com.repflow.app.data.repository.*
import com.repflow.workout.Clock
import com.repflow.workout.engine.*
import com.repflow.workout.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import java.util.UUID

/** Android-free adapter contract; all implementations are confined to the coordinator dispatcher. */
interface CuePlayer {
    fun play(cue: CueRequest, current: () -> WorkoutState, reply: (Command) -> Unit)
    fun cancel()
    fun haptic()
    fun close()
}
data class CoordinatorState(val workout: WorkoutState = WorkoutState(), val saving: Boolean = false, val warning: String? = null, val stalled: Boolean = false)

/** Sole live engine owner. Storage suspends independently; its acknowledgement returns to this mailbox. */
class WorkoutCoordinator(
    private val clock: Clock,
    private val repository: SessionRepository,
    private val audio: CuePlayer,
    private val scope: CoroutineScope,
    private val publish: (CoordinatorState) -> Unit,
    private val quiesce: () -> Unit = {},
    private val trace: (WorkoutState) -> Unit = {},
    private val diagnostic: (String) -> Unit = {},
) {
    private val engine = WorkoutEngine(clock)
    private val mailbox = Channel<Command>(64)
    private var prepared: PreparedSession? = null
    private var durableRevision: Long? = null
    private var followingRecovery: Command? = null
    private var warning: String? = null
    private var tickQueued = false
    private var closed = false
    private var suppressed = false
    private var pendingSession: UUID? = null
    private var reconcileJob: Job? = null
    private var observedBoundary = -1L
    private var lastObservation = clock.nowMs()
    private var writing = false
    private var writeStarted = 0L
    private var stalled = false
    private var uncertain: Effect.Persist? = null
    private var reconciling = false
    private var scheduler: Job? = null
    private var writeJob: Job? = null
    private var lastTraceRevision = -1L
    private val consumer = scope.launch {
        for (command in mailbox) {
            if (command is Command.Tick) tickQueued = false
            if (closed) break
            val before = current
            val gap = clock.nowMs() - lastObservation
            lastObservation = clock.nowMs()
            val result = engine.dispatch(command)
            // The engine alone decides whether observation was interrupted. Inspect its effect;
            // do not copy the domain's interruption threshold into this scheduler adapter.
            val interrupted = command !is Command.Recover && result.effects.filterIsInstance<Effect.Persist>().any {
                it.checkpoints.last().state.let { state -> state.phase == Phase.PAUSED && state.pauseReason == PauseReason.INTERRUPTED }
            }
            if (interrupted) {
                suppressed = true; audio.cancel(); quiesce()
                diagnostic("event=discontinuity observedMs=${clock.nowMs()} gapMs=$gap")
            }
            val deadline = before.deadlineMs
            if (command is Command.Tick && deadline != null && clock.nowMs() >= deadline && observedBoundary != before.revision) {
                observedBoundary = before.revision
                diagnostic("event=observation revision=${before.revision} phase=${before.phase} intendedMs=$deadline observedMs=${clock.nowMs()} latenessMs=${clock.nowMs() - deadline} interrupted=${suppressed || interrupted}")
            }
            consume(result)
        }
    }
    val current: WorkoutState get() = engine.currentState()
    fun start(value: PreparedSession) {
        check(prepared == null && current.session == null)
        prepared = value
        submit(Command.Start(value.snapshot))
    }
    fun recover(value: SessionCheckpoint, after: Command? = null) {
        check(current.session == null)
        pendingSession = value.state.session?.sessionId
        durableRevision = value.state.revision
        followingRecovery = after
        submit(Command.Recover(value))
    }
    fun submit(command: Command): Boolean {
        if (closed) return false
        if (command is Command.RetryPersistence && uncertain != null && command.sessionId == (current.session?.sessionId ?: prepared?.snapshot?.sessionId)) { reconcile(); return true }
        if (command is Command.Tick && tickQueued) return true
        if (command is Command.Pause || command is Command.Stop || command is Command.Interrupt || command is Command.AudioFocusLost || command is Command.AudioRouteLost) {
            if (command.sessionId == (current.session?.sessionId ?: prepared?.snapshot?.sessionId ?: pendingSession)) { suppressed = true; audio.cancel(); quiesce() }
        }
        if (command is Command.Resume && command.sessionId == current.session?.sessionId && current.phase == Phase.PAUSED) suppressed = false
        // Main.immediate can consume during trySend: mark before delivery, not afterward.
        if (command is Command.Tick) tickQueued = true
        val accepted = mailbox.trySend(command).isSuccess
        if (!accepted && command is Command.Tick) tickQueued = false
        if (!accepted) { warning = "Controls are busy. Please retry."; publish(CoordinatorState(current, writing, warning, stalled)) }
        return accepted
    }
    private fun callback(command: Command) {
        if (!closed) scope.launch {
            try { if (!closed) mailbox.send(command) }
            catch (_: ClosedSendChannelException) { /* Owner disposed while a callback waited for queue capacity. */ }
        }
    }
    private fun consume(result: EngineResult) {
        if (closed) return
        result.effects.forEach { effect -> when (effect) {
            is Effect.Persist -> persist(effect)
            is Effect.CancelCues -> audio.cancel()
            is Effect.PlayCue -> if (!stalled && !suppressed) audio.play(effect.cue, { current }, ::callback)
            is Effect.Haptic -> if (effect.sessionId == current.session?.sessionId && effect.revision == current.revision && !stalled && !suppressed) audio.haptic()
            is Effect.Warning -> warning = effect.reason
            is Effect.Rejected -> warning = effect.reason
            else -> Unit
        } }
        if (closed) return
        if (!result.awaitingPersistence && followingRecovery != null && !result.state.storageError) {
            val next = followingRecovery!!; followingRecovery = null
            consume(engine.dispatch(next)); return
        }
        if (result.state.storageError) followingRecovery = null
        if (result.state.revision != lastTraceRevision) { lastTraceRevision = result.state.revision; trace(result.state) }
        publish(CoordinatorState(result.state, result.awaitingPersistence && uncertain == null, warning, stalled))
        if (closed) return
        if (uncertain == null && (result.state.phase.isActive || result.awaitingPersistence)) startScheduler() else { scheduler?.cancel(); scheduler = null }
    }
    private fun startScheduler() {
        if (scheduler?.isActive == true) return
        scheduler = scope.launch {
            while (isActive) {
                delay(100) // Observation only; the engine's monotonic deadline controls progression.
                if (writing && clock.nowMs() - writeStarted > 2_000 && !stalled) {
                    stalled = true; audio.cancel(); quiesce()
                    warning = "Saving is taking longer than expected. Guidance is suspended until storage settles."
                    publish(CoordinatorState(current, true, warning, true))
                }
                (current.session?.sessionId ?: prepared?.snapshot?.sessionId)?.let { submit(Command.Tick(it)) }
            }
        }
    }
    private fun persist(effect: Effect.Persist) {
        check(!writing) { "Only one write may be in flight" }
        writing = true; writeStarted = clock.nowMs()
        val last = effect.checkpoints.last()
        val id = requireNotNull(last.state.session).sessionId
        val previous = durableRevision
        writeJob = scope.launch {
            var success = false
            try {
                repository.commit(effect.checkpoints, previous, prepared)
                if (closed) return@launch
                success = true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (closed) return@launch
                // A lost acknowledgement must not roll back already committed progress.
                try {
                    val stored = if (last.state.phase.isTerminal) repository.latestSummary() else repository.recoverable()
                    success = stored == last
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* unresolved read is handled below, without a second write */
                    if (closed) return@launch
                    uncertain = effect
                    scheduler?.cancel(); scheduler = null
                    warning = "Storage could not be checked. Guidance is suspended. Retry to check the saved result."
                    stalled = true; audio.cancel(); quiesce()
                    publish(CoordinatorState(current, false, warning, true))
                    return@launch
                }
            }
            if (closed) return@launch
            diagnostic("event=ack revision=${last.state.revision} phase=${last.state.phase} observedMs=${clock.nowMs()} success=$success")
            if (success) durableRevision = last.state.revision
            writing = false; stalled = false
            mailbox.send(if (success) Command.PersistenceSucceeded(id, effect.transactionId) else Command.PersistenceFailed(id, effect.transactionId))
        }
    }
    private fun reconcile() {
        val effect = uncertain ?: return
        if (reconciling) return
        reconciling = true
        reconcileJob = scope.launch {
            try {
                val last = effect.checkpoints.last()
                val stored = if (last.state.phase.isTerminal) repository.latestSummary() else repository.recoverable()
                if (closed) return@launch
                val succeeded = stored == last
                if (succeeded) durableRevision = last.state.revision
                uncertain = null; writing = false; stalled = false; warning = null
                val id = requireNotNull(last.state.session).sessionId
                if (succeeded && !last.state.phase.isTerminal) mailbox.send(Command.Interrupt(id))
                mailbox.send(if (succeeded) Command.PersistenceSucceeded(id, effect.transactionId) else Command.PersistenceFailed(id, effect.transactionId))
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (!closed) publish(CoordinatorState(current, false, warning, true)) }
            finally { reconciling = false }
        }
    }
    /** Called only once storage has settled, or when Android destroys the owner. No final-save assumption. */
    fun close() { if (closed) return; closed = true; scheduler?.cancel(); consumer.cancel(); writeJob?.cancel(); reconcileJob?.cancel(); mailbox.close(); audio.cancel(); quiesce(); audio.close() }
}

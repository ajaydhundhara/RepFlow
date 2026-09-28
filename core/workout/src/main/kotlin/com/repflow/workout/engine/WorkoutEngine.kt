package com.repflow.workout.engine

import com.repflow.workout.Clock
import com.repflow.workout.model.*
import java.util.ArrayDeque
import java.util.Collections

/**
 * One session owner, no jobs, threads, Android objects or I/O. The coordinator feeds ordered inputs,
 * executes Persist atomically off the UI thread, then returns the matching acknowledgement.
 */
class WorkoutEngine(private val clock: Clock) {
    private var live = WorkoutState()
    private var lastObservedMs = clock.nowMs()
    private var transactionSequence = 0L
    private data class Pending(val id: Long, val states: List<WorkoutState>, val checkpoints: List<SessionCheckpoint>, val warnings: List<Effect>, val boundaryMs: Long?)
    private var pending: Pending? = null
    private var durable: SessionCheckpoint? = null
    private val deferred = ArrayDeque<Command>()
    private var speech: CueRequest? = null
    private var lastSecond: Pair<Long, Long>? = null
    private var entryRevision: Long? = null
    private var entryBoundaryMs: Long? = null
    private val output = mutableListOf<Effect>()

    @Synchronized
    fun currentState(): WorkoutState = view(live, clock.nowMs())

    @Synchronized
    fun dispatch(command: Command): EngineResult {
        output.clear()
        val now = clock.nowMs()
        if (now < 0 || now > Long.MAX_VALUE - 14_500_000) {
            output += Effect.Rejected("Monotonic clock is outside the supported millisecond range.")
            return result(now)
        }
        val expectedSession = pending?.states?.last()?.session?.sessionId ?: live.session?.sessionId
        if (expectedSession != null && command.sessionId != expectedSession) return result(now)
        if (command is Command.PersistenceSucceeded || command is Command.PersistenceFailed) {
            acknowledge(command, now)
        } else if (pending != null) {
            // A Resume issued while running must not resume a later interruption pause.
            if (command is Command.Resume && (live.phase != Phase.PAUSED || live.storageError || pending?.states?.last()?.phase != Phase.PAUSED)) return result(now)
            // Ticks need no replay. User commands wait in order; cancellation is immediate.
            if (command !is Command.Tick && command !is Command.Start && command !is Command.Recover) {
                if (deferred.size < 64) deferred.addLast(command)
                else output += Effect.Rejected("Pending command limit reached; coordinator must apply backpressure.")
                if (command is Command.Pause || command is Command.Stop || command is Command.Interrupt || command is Command.AudioFocusLost || command is Command.AudioRouteLost) cancelCues()
            }
        } else process(command, now)
        drainCommands(now)
        deliverEntry(now)
        return result(now)
    }

    private fun result(now: Long) = EngineResult(view(live, now), Collections.unmodifiableList(output.toList()), pending != null)
    private fun view(state: WorkoutState, now: Long): WorkoutState = state.copy(
        remainingMs = state.deadlineMs?.let { (it - now).coerceAtLeast(0) } ?: state.remainingMs,
    )
    private fun checkpoint(state: WorkoutState, now: Long) = SessionCheckpoint(view(state, now).copy(deadlineMs = null))

    private fun process(command: Command, now: Long) {
        if (command is Command.Start) {
            if (live.phase != Phase.IDLE) return
            val validation = PlanValidator.validate(command.snapshot.plan)
            if (!validation.isValid) {
                output += Effect.Rejected("Invalid workout plan.", validation.errors)
                return
            }
            lastObservedMs = now
            val base = WorkoutState(session = command.snapshot.copy(plan = command.snapshot.plan.snapshot()))
            stageAndSettle(enter(base, Phase.ANNOUNCE_EXERCISE, now), now)
            return
        }
        if (command is Command.Recover) {
            if (live.phase != Phase.IDLE) return
            recover(command.checkpoint, now)
            return
        }
        if (live.session == null || live.phase.isTerminal) return
        if (command is Command.CueFinished && speech?.id != command.id) return
        if (command is Command.AnnouncementFinished && (command.revision != live.revision || !live.phase.isAnnouncement)) return
        if (command is Command.AnnouncementFailed && (command.revision != live.revision || !live.phase.isAnnouncement)) return
        if (command is Command.SkipRest && (command.expectedRevision != live.revision || !live.phase.isRest)) return
        if (live.storageError && command !is Command.RetryPersistence && command !is Command.Stop) {
            output += Effect.Rejected("Storage failed. Retry persistence or stop before resuming.")
            return
        }
        if (live.phase.isActive && (now < lastObservedMs || now - lastObservedMs > 2_000)) {
            lastObservedMs = now
            cancelCues()
            stageAndSettle(paused(live, now, PauseReason.INTERRUPTED, conservative = true), now)
            if (command is Command.Stop) deferred.addLast(command)
            return
        }
        account(now)
        if (command is Command.Interrupt && live.phase.isActive) {
            cancelCues()
            stageAndSettle(paused(live, now, PauseReason.INTERRUPTED, conservative = true), now)
            return
        }
        if (live.phase.isActive && requireNotNull(live.deadlineMs) <= now) {
            stageAndSettle(live, now, includeFirst = false)
            if (command !is Command.Tick) deferred.addLast(command)
            return
        }
        when (command) {
            is Command.Tick -> emitSecond(now)
            is Command.Pause -> if (live.phase.isActive) {
                cancelCues()
                stageAndSettle(paused(live, now, PauseReason.USER), now)
            }
            is Command.AudioFocusLost -> audioPause(now, PauseReason.AUDIO_FOCUS)
            is Command.AudioRouteLost -> audioPause(now, PauseReason.AUDIO_ROUTE)
            is Command.Interrupt -> if (live.phase.isActive) {
                cancelCues()
                stageAndSettle(paused(live, now, PauseReason.INTERRUPTED, conservative = true), now)
            }
            is Command.Resume -> if (live.phase == Phase.PAUSED) stageAndSettle(enter(live, Phase.RESUME_COUNTDOWN, now).copy(pauseReason = null, deliberatelyPaused = false), now)
            is Command.SkipRest -> {
                cancelCues()
                stageAndSettle(next(live, now), now)
            }
            is Command.Stop -> {
                cancelCues()
                val saved = live.savedPhase ?: SavedPhase(live.phase, live.phaseDurationMs, view(live, now).remainingMs)
                stageAndSettle(enter(live, Phase.CANCELLED, now).copy(storageError = false, savedPhase = saved), now)
            }
            is Command.AnnouncementFinished -> stageAndSettle(next(live, now), now)
            is Command.AnnouncementFailed -> {
                cancelCues()
                stageAndSettle(next(live, now), now, warnings = listOf(Effect.Warning("Announcement failed; continuing with available cues.")))
            }
            is Command.CueFinished -> speech = null
            is Command.RetryPersistence -> if (live.storageError) stageAndSettle(live.copy(storageError = false, revision = live.revision + 1), now)
            else -> Unit
        }
    }

    private fun account(now: Long) {
        val elapsed = (now - lastObservedMs).coerceAtLeast(0)
        live = when {
            live.phase.isActive -> live.copy(activeElapsedMs = Math.addExact(live.activeElapsedMs, elapsed))
            live.phase == Phase.PAUSED -> live.copy(pausedElapsedMs = Math.addExact(live.pausedElapsedMs, elapsed))
            else -> live
        }
        lastObservedMs = now
    }

    private fun audioPause(now: Long, reason: PauseReason) {
        if (live.session?.guidance?.voiceEnabled == true && live.phase.isActive) {
            cancelCues()
            stageAndSettle(paused(live, now, reason), now)
        }
    }

    private fun paused(state: WorkoutState, now: Long, reason: PauseReason, conservative: Boolean = false): WorkoutState {
        var saved = state.savedPhase.takeIf { state.phase == Phase.RESUME_COUNTDOWN || state.phase == Phase.PAUSED }
            ?: SavedPhase(state.phase, state.phaseDurationMs, view(state, now).remainingMs)
        if (conservative) {
            val committed = durable?.state
            val remaining = when {
                saved.phase == Phase.HOLD || saved.phase.isAnnouncement -> saved.durationMs
                committed?.phase == saved.phase && committed.position == state.position -> committed.remainingMs
                else -> saved.remainingMs
            }
            saved = saved.copy(remainingMs = remaining)
        }
        return state.copy(
            phase = Phase.PAUSED, deadlineMs = null, remainingMs = saved.remainingMs, phaseDurationMs = saved.durationMs,
            savedPhase = saved, pauseReason = reason, deliberatelyPaused = reason == PauseReason.USER, revision = state.revision + 1,
        )
    }

    private fun enter(state: WorkoutState, phase: Phase, at: Long, position: Position = state.position, remaining: Long? = null): WorkoutState {
        val exercise = requireNotNull(state.session).plan.exercises[position.exercise]
        val duration = when (phase) {
            Phase.ANNOUNCE_EXERCISE -> if (state.session.guidance.voiceEnabled) 8_000L else 0L
            Phase.ANNOUNCE_SET -> if (state.session.guidance.voiceEnabled) 4_000L else 0L
            Phase.PREPARE_EXERCISE -> state.session.plan.prepareSeconds * 1_000
            Phase.HOLD -> exercise.holdSeconds * 1_000
            Phase.REP_GAP -> exercise.repGapSeconds * 1_000
            Phase.SET_REST -> exercise.setRestSeconds * 1_000
            Phase.EXERCISE_REST -> exercise.restAfterSeconds * 1_000
            Phase.RESUME_COUNTDOWN -> 3_000L
            else -> 0L
        }
        return state.copy(
            phase = phase, position = position, phaseDurationMs = duration,
            deadlineMs = if (phase.isActive) Math.addExact(at, remaining ?: duration) else null,
            remainingMs = remaining ?: duration, revision = state.revision + 1,
        )
    }

    private fun next(state: WorkoutState, at: Long): WorkoutState {
        val p = state.position
        val exercise = requireNotNull(state.currentExercise)
        return when (state.phase) {
            Phase.ANNOUNCE_EXERCISE -> enter(state, Phase.PREPARE_EXERCISE, at)
            Phase.PREPARE_EXERCISE -> enter(state, Phase.ANNOUNCE_SET, at)
            Phase.ANNOUNCE_SET -> enter(state, Phase.HOLD, at)
            Phase.REP_GAP -> enter(state, Phase.HOLD, at, p.copy(rep = p.rep + 1))
            Phase.SET_REST -> enter(state, Phase.ANNOUNCE_SET, at, p.copy(set = p.set + 1, rep = 0))
            Phase.EXERCISE_REST -> enter(state, Phase.ANNOUNCE_EXERCISE, at, Position(exercise = p.exercise + 1))
            Phase.RESUME_COUNTDOWN -> {
                val saved = requireNotNull(state.savedPhase)
                enter(state, saved.phase, at, remaining = if (saved.phase.isAnnouncement) null else saved.remainingMs).copy(savedPhase = null)
            }
            Phase.HOLD -> {
                val setDone = p.rep == requireNotNull(state.currentSet).reps - 1
                val exerciseDone = setDone && p.set == exercise.sets.lastIndex
                val updated = state.copy(counts = state.counts.copy(
                    reps = state.counts.reps + 1, sets = state.counts.sets + if (setDone) 1 else 0,
                    exercises = state.counts.exercises + if (exerciseDone) 1 else 0,
                ))
                val phase = when {
                    !setDone -> Phase.REP_GAP
                    !exerciseDone -> Phase.SET_REST
                    p.exercise < requireNotNull(state.session).plan.exercises.lastIndex -> Phase.EXERCISE_REST
                    else -> Phase.COMPLETED
                }
                enter(updated, phase, at)
            }
            else -> error("Not an advancing phase: ${state.phase}")
        }
    }

    private fun stageAndSettle(first: WorkoutState, now: Long, includeFirst: Boolean = true, warnings: List<Effect> = emptyList()) {
        val states = mutableListOf<WorkoutState>()
        val notices = warnings.toMutableList()
        var cursor = first
        var boundary: Long? = null
        if (includeFirst) states += cursor
        // A valid minimum hold is 1s and scheduler catch-up is capped at 2s. 64 also bounds zero phases.
        repeat(64) {
            if (!cursor.phase.isActive || requireNotNull(cursor.deadlineMs) > now) {
                check(states.isNotEmpty())
                val checkpoints = states.map { checkpoint(it, now) }
                val id = ++transactionSequence
                pending = Pending(id, states.toList(), checkpoints, notices.toList(), boundary)
                output += Effect.Persist(id, Collections.unmodifiableList(checkpoints))
                return
            }
            val at = requireNotNull(cursor.deadlineMs)
            if (cursor.phase == Phase.HOLD) boundary = at
            if (cursor.phase.isAnnouncement && cursor.phaseDurationMs > 0) notices += Effect.Warning("Announcement timed out; continuing with available cues.")
            cursor = next(cursor, at)
            states += cursor
        }
        error("Bounded transition limit exceeded by an invalid engine state.")
    }

    private fun acknowledge(command: Command, now: Long) {
        val transaction = pending ?: return
        val id = when (command) {
            is Command.PersistenceSucceeded -> command.transactionId
            is Command.PersistenceFailed -> command.transactionId
            else -> return
        }
        if (transaction.id != id) return
        pending = null
        entryRevision = null
        entryBoundaryMs = null
        if (command is Command.PersistenceFailed) {
            cancelCues(transaction.states.last())
            // Roll back all uncommitted completion counters, including a final completion.
            val base = if (live.session == null) transaction.states.first().copy(counts = CompletionCounts()) else live
            live = paused(base, now, PauseReason.STORAGE_ERROR, conservative = true).copy(
                storageError = true, revision = maxOf(base.revision, transaction.states.last().revision) + 1,
            )
            lastObservedMs = now
            output += Effect.StateChanged(live)
            output += Effect.Warning("Storage failed. Retry or stop; no uncommitted progress was awarded.")
            return
        }
        live = transaction.states.last()
        durable = transaction.checkpoints.last()
        output += transaction.states.map { Effect.StateChanged(it) }
        output += transaction.warnings
        cancelCues()
        lastSecond = null
        if (live.phase == Phase.COMPLETED) {
            transaction.boundaryMs?.let { if (now - it <= 250) emitCue(CueKind.BOUNDARY, it, it + 250, false, 1) }
            output += Effect.Completed(requireNotNull(live.session).sessionId, live.counts)
            emitCue(CueKind.COMPLETE, now, now + 8_000, speech = live.session?.guidance?.voiceEnabled == true, priority = 2)
        } else if (live.phase == Phase.CANCELLED) output += Effect.Cancelled(requireNotNull(live.session).sessionId, live.counts)
        else {
            // Storage latency is real elapsed time. A long stall pauses before any further completion.
            if (live.phase.isActive && (now < lastObservedMs || now - lastObservedMs > 2_000)) {
                lastObservedMs = now
                stageAndSettle(paused(live, now, PauseReason.INTERRUPTED, conservative = true), now)
                return
            }
            if (live.phase.isActive && requireNotNull(live.deadlineMs) <= now) {
                account(now)
                stageAndSettle(live, now, includeFirst = false)
                return
            }
            if (live.phase.isActive) {
                entryRevision = live.revision
                entryBoundaryMs = transaction.boundaryMs
            }
        }
        account(now)
    }

    private fun deliverEntry(now: Long) {
        // Process queued pause/stop commands first, but stale callbacks cannot suppress entry cues.
        if (pending != null || entryRevision != live.revision || !live.phase.isActive) return
        entryBoundaryMs?.let { at ->
            if (now - at in 0..250) {
                emitCue(CueKind.BOUNDARY, at, at + 250, speech = false, priority = 1)
                if (live.session?.guidance?.hapticsEnabled == true) output += Effect.Haptic(requireNotNull(live.session).sessionId, live.revision)
            }
        }
        entryRevision = null
        entryBoundaryMs = null
        emitEntry(now)
    }

    private fun drainCommands(now: Long) {
        repeat(64) {
            if (pending != null || deferred.isEmpty()) return
            process(deferred.removeFirst(), now)
        }
    }

    private fun emitEntry(now: Long) {
        val guidance = live.session?.guidance ?: return
        when (live.phase) {
            Phase.ANNOUNCE_EXERCISE -> if (guidance.voiceEnabled) emitCue(CueKind.EXERCISE, now, requireNotNull(live.deadlineMs), true, 2, exerciseName = live.currentExercise?.name)
            Phase.ANNOUNCE_SET -> if (guidance.voiceEnabled) emitCue(CueKind.SET, now, requireNotNull(live.deadlineMs), true, 2, live.position.set + 1, live.currentSet?.reps)
            Phase.HOLD -> if (guidance.voiceEnabled) emitCue(CueKind.REP, now, requireNotNull(live.deadlineMs), true, 2, live.currentRepNumber, live.currentSet?.reps)
            else -> Unit
        }
        emitSecond(now)
    }

    private fun emitSecond(now: Long) {
        if (!live.phase.isActive || live.phase.isAnnouncement) return
        val state = view(live, now)
        val second = state.displayedSeconds
        val key = state.revision to second
        if (second <= 0 || lastSecond == key) return
        lastSecond = key // A skipped cue is never replayed by a later speech callback.
        val due = requireNotNull(state.deadlineMs) - second * 1_000
        if (now < due || now - due > 250 || due < requireNotNull(live.deadlineMs) - live.remainingMs) return
        val guidance = requireNotNull(state.session).guidance
        when {
            state.phase == Phase.HOLD && second < state.phaseDurationMs / 1_000 -> when (guidance.holdSecondMode) {
                HoldSecondMode.OFF -> Unit
                HoldSecondMode.TICKS -> emitCue(CueKind.HOLD_TICK, due, due + 250, false, 0, second.toInt(), secondIndex = second)
                HoldSecondMode.SPOKEN -> emitCue(if (guidance.voiceEnabled) CueKind.HOLD_SECOND else CueKind.HOLD_TICK, due, due + 250, guidance.voiceEnabled, 0, second.toInt(), secondIndex = second)
            }
            state.phase.isRest && second <= 3 -> emitCue(CueKind.REST_SECOND, due, due + 250, guidance.voiceEnabled, 0, second.toInt(), secondIndex = second)
            (state.phase == Phase.PREPARE_EXERCISE || state.phase == Phase.RESUME_COUNTDOWN) && second <= 3 -> emitCue(CueKind.PREPARE_SECOND, due, due + 250, guidance.voiceEnabled, 0, second.toInt(), secondIndex = second)
        }
    }

    private fun emitCue(kind: CueKind, due: Long, expires: Long, speech: Boolean, priority: Int, number: Int? = null, total: Int? = null, exerciseName: String? = null, secondIndex: Long = 0) {
        val session = live.session ?: return
        if (priority == 0 && this.speech != null) return
        val request = CueRequest(CueId(session.sessionId, live.revision, kind, secondIndex), due, expires, speech, priority, number, total, exerciseName)
        if (speech) {
            if (this.speech != null && priority <= this.speech!!.priority) return
            if (this.speech != null) cancelCues()
            this.speech = request
        }
        output += Effect.PlayCue(request)
    }

    private fun cancelCues(state: WorkoutState = live) {
        state.session?.let { output += Effect.CancelCues(it.sessionId) }
        speech = null
    }

    private fun recover(checkpoint: SessionCheckpoint, now: Long) {
        val restored = checkpoint.state
        val session = restored.session
        val valid = CheckpointValidator.isValid(checkpoint)
        if (!valid) {
            output += Effect.Rejected("Invalid or unsupported recovery checkpoint.")
            return
        }
        live = restored.copy(session = requireNotNull(session).copy(plan = session.plan.snapshot()))
        durable = checkpoint.copy(state = live)
        lastObservedMs = now
        if (restored.phase.isTerminal) {
            output += Effect.StateChanged(live) // Never replay a historical completion cue/event.
        } else {
            val next = if (restored.phase == Phase.PAUSED) live.copy(revision = live.revision + 1)
            else paused(live, now, PauseReason.INTERRUPTED, conservative = true)
            live = next
            stageAndSettle(next, now)
        }
    }

}

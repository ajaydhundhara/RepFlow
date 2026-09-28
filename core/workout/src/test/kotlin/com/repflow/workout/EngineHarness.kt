package com.repflow.workout

import com.repflow.workout.engine.*
import com.repflow.workout.model.*
import java.util.UUID

internal fun id(number: Int) = UUID(0, number.toLong())
internal fun plan(reps: List<Int> = listOf(3), hold: Long = 5, gap: Long = 2, rest: Long = 30, prepare: Long = 0): WorkoutPlan =
    WorkoutPlan(id(1), listOf(ExercisePlan(id(2), "Exercise", reps.mapIndexed { i, r -> SetPlan(id(100 + i), r) }, hold, gap, rest)), prepare)

internal class FakeClock(var timeMs: Long = 0) : Clock {
    var wallTimeMs = 0L
    override fun nowMs() = timeMs
}

/** Fake coordinator/storage/audio. No sleeps, coroutines or platform dependencies. */
internal class EngineHarness(val clock: FakeClock = FakeClock(), val engine: WorkoutEngine = WorkoutEngine(clock)) {
    val sessionId = id(999)
    val effects = mutableListOf<Effect>()
    val transitions get() = effects.filterIsInstance<Effect.StateChanged>().map { it.state }
    val cues get() = effects.filterIsInstance<Effect.PlayCue>().map { it.cue }
    val committed = mutableListOf<SessionCheckpoint>()
    var failNextWrite = false
    var autoCommit = true
    val state get() = engine.currentState()

    fun start(plan: WorkoutPlan = plan(), guidance: Guidance = Guidance(voiceEnabled = false)) = send(Command.Start(SessionSnapshot(sessionId, plan, guidance)))
    fun send(command: Command): EngineResult {
        var result = engine.dispatch(command)
        repeat(128) {
            effects += result.effects
            val write = result.effects.filterIsInstance<Effect.Persist>().singleOrNull()
            if (write == null || !autoCommit) return result
            result = if (failNextWrite) {
                failNextWrite = false
                engine.dispatch(Command.PersistenceFailed(requireNotNull(write.checkpoints.last().state.session).sessionId, write.transactionId))
            } else {
                committed += write.checkpoints
                engine.dispatch(Command.PersistenceSucceeded(requireNotNull(write.checkpoints.last().state.session).sessionId, write.transactionId))
            }
        }
        error("Persistence/transition loop did not terminate")
    }
    fun to(time: Long, step: Long = 100) {
        require(time >= clock.timeMs)
        while (clock.timeMs < time) {
            clock.timeMs = minOf(time, clock.timeMs + step)
            send(Command.Tick(sessionId))
        }
    }
    fun advance(ms: Long) = to(clock.timeMs + ms)
    fun finishAnnouncement() = send(Command.AnnouncementFinished(sessionId, state.revision))
    fun startVoiced(plan: WorkoutPlan = plan(), mode: HoldSecondMode = HoldSecondMode.TICKS) {
        start(plan, Guidance(holdSecondMode = mode))
        finishAnnouncement()
        if (state.phase == Phase.PREPARE_EXERCISE) advance(state.remainingMs)
        finishAnnouncement()
        check(state.phase == Phase.HOLD)
    }
}

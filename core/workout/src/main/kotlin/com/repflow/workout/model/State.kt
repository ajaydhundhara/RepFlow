package com.repflow.workout.model

enum class Phase {
    IDLE, ANNOUNCE_EXERCISE, PREPARE_EXERCISE, ANNOUNCE_SET, HOLD,
    REP_GAP, SET_REST, EXERCISE_REST, PAUSED, RESUME_COUNTDOWN, COMPLETED, CANCELLED;

    val isRest: Boolean get() = this == REP_GAP || this == SET_REST || this == EXERCISE_REST
    val isAnnouncement: Boolean get() = this == ANNOUNCE_EXERCISE || this == ANNOUNCE_SET
    val isTerminal: Boolean get() = this == COMPLETED || this == CANCELLED
    val isActive: Boolean get() = this != IDLE && this != PAUSED && !isTerminal
}

enum class PauseReason { USER, AUDIO_FOCUS, AUDIO_ROUTE, INTERRUPTED, STORAGE_ERROR }
data class Position(val exercise: Int = 0, val set: Int = 0, val rep: Int = 0)
data class CompletionCounts(val reps: Long = 0, val sets: Int = 0, val exercises: Int = 0)
data class SavedPhase(val phase: Phase, val durationMs: Long, val remainingMs: Long)

data class WorkoutState(
    val session: SessionSnapshot? = null,
    val phase: Phase = Phase.IDLE,
    val position: Position = Position(),
    val phaseDurationMs: Long = 0,
    val deadlineMs: Long? = null,
    val remainingMs: Long = 0,
    val counts: CompletionCounts = CompletionCounts(),
    val revision: Long = 0,
    val savedPhase: SavedPhase? = null,
    val pauseReason: PauseReason? = null,
    val deliberatelyPaused: Boolean = false,
    val storageError: Boolean = false,
    val activeElapsedMs: Long = 0,
    val pausedElapsedMs: Long = 0,
) {
    val currentExercise: ExercisePlan? get() = session?.plan?.exercises?.getOrNull(position.exercise)
    val currentSet: SetPlan? get() = currentExercise?.sets?.getOrNull(position.set)
    val currentRepNumber: Int get() = position.rep + 1
    val displayedSeconds: Long get() = (remainingMs + 999) / 1_000
}

/** No process-local deadline is serializable/restorable. M2 supplies a versioned codec. */
data class SessionCheckpoint(val state: WorkoutState, val schemaVersion: Int = 1) {
    init {
        require(state.session != null) { "A checkpoint must identify its session." }
        require(state.deadlineMs == null) { "A checkpoint must not contain a live deadline." }
    }
}

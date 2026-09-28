package com.repflow.workout.engine

import com.repflow.workout.model.*
import java.util.UUID

sealed interface Command {
    val sessionId: UUID
    data class Start(val snapshot: SessionSnapshot) : Command { override val sessionId get() = snapshot.sessionId }
    data class Recover(val checkpoint: SessionCheckpoint) : Command {
        override val sessionId get() = requireNotNull(checkpoint.state.session).sessionId
    }
    data class Tick(override val sessionId: UUID) : Command
    data class Pause(override val sessionId: UUID) : Command
    data class Resume(override val sessionId: UUID) : Command
    data class SkipRest(override val sessionId: UUID, val expectedRevision: Long) : Command
    /** The controller handles the app confirmation first; a notification Stop is immediate. */
    data class Stop(override val sessionId: UUID) : Command
    data class Interrupt(override val sessionId: UUID) : Command
    data class AudioFocusLost(override val sessionId: UUID) : Command
    data class AudioRouteLost(override val sessionId: UUID) : Command
    data class AnnouncementFinished(override val sessionId: UUID, val revision: Long) : Command
    data class AnnouncementFailed(override val sessionId: UUID, val revision: Long) : Command
    data class CueFinished(val id: CueId) : Command { override val sessionId get() = id.sessionId }
    data class PersistenceSucceeded(override val sessionId: UUID, val transactionId: Long) : Command
    data class PersistenceFailed(override val sessionId: UUID, val transactionId: Long) : Command
    data class RetryPersistence(override val sessionId: UUID) : Command
}

enum class CueKind { EXERCISE, SET, REP, HOLD_SECOND, HOLD_TICK, REST_SECOND, PREPARE_SECOND, BOUNDARY, COMPLETE }
data class CueId(val sessionId: UUID, val revision: Long, val kind: CueKind, val secondIndex: Long = 0)
data class CueRequest(
    val id: CueId,
    val dueMs: Long,
    val expiresAtMs: Long,
    val speech: Boolean,
    val priority: Int,
    val number: Int? = null,
    val total: Int? = null,
    val exerciseName: String? = null,
)

sealed interface Effect {
    /** Atomically persist all transition checkpoints, including their matching completion counts. */
    data class Persist(val transactionId: Long, val checkpoints: List<SessionCheckpoint>) : Effect
    data class StateChanged(val state: WorkoutState) : Effect
    data class CancelCues(val sessionId: UUID) : Effect
    data class PlayCue(val cue: CueRequest) : Effect
    data class Haptic(val sessionId: UUID, val revision: Long) : Effect
    data class Completed(val sessionId: UUID, val counts: CompletionCounts) : Effect
    data class Cancelled(val sessionId: UUID, val counts: CompletionCounts) : Effect
    data class Warning(val reason: String) : Effect
    data class Rejected(val reason: String, val validationErrors: List<ValidationError> = emptyList()) : Effect
}

data class EngineResult(val state: WorkoutState, val effects: List<Effect>, val awaitingPersistence: Boolean)

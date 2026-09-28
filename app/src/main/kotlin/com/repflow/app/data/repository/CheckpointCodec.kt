package com.repflow.app.data.repository

import com.repflow.workout.model.*
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Storage DTOs deliberately live in app, not in the domain module. */
class CheckpointCodec {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = false }
    fun encode(checkpoint: SessionCheckpoint): String {
        require(CheckpointValidator.isValid(checkpoint)) { "Invalid checkpoint" }
        return json.encodeToString(CheckpointDto.from(checkpoint))
    }
    fun decode(text: String): SessionCheckpoint = try {
        json.decodeFromString<CheckpointDto>(text).domain().also { require(CheckpointValidator.isValid(it)) }
    } catch (_: IllegalArgumentException) { throw InvalidStoredData() }
    fun encodeSnapshot(snapshot: SessionSnapshot): String = json.encodeToString(SnapshotDto.from(snapshot))
}

@Serializable internal data class SetDto(val id: String, val reps: Int)
@Serializable internal data class ExerciseDto(val id: String, val name: String, val sets: List<SetDto>, val holdSeconds: Long, val repGapSeconds: Long, val setRestSeconds: Long, val restAfterSeconds: Long)
@Serializable internal data class SnapshotDto(val schemaVersion: Int = 1, val sessionId: String, val routineId: String, val name: String, val prepareSeconds: Long, val exercises: List<ExerciseDto>, val voiceEnabled: Boolean, val holdSecondMode: String, val hapticsEnabled: Boolean) {
    fun domain(): SessionSnapshot {
        require(schemaVersion == 1)
        return SessionSnapshot(UUID.fromString(sessionId), WorkoutPlan(UUID.fromString(routineId), exercises.map { e ->
            ExercisePlan(UUID.fromString(e.id), e.name, e.sets.map { SetPlan(UUID.fromString(it.id), it.reps) }, e.holdSeconds, e.repGapSeconds, e.setRestSeconds, e.restAfterSeconds)
        }, prepareSeconds, name).snapshot(), Guidance(voiceEnabled, HoldSecondMode.valueOf(holdSecondMode), hapticsEnabled))
    }
    companion object {
        fun from(s: SessionSnapshot) = SnapshotDto(sessionId = s.sessionId.toString(), routineId = s.plan.id.toString(), name = s.plan.name, prepareSeconds = s.plan.prepareSeconds,
            exercises = s.plan.exercises.map { e -> ExerciseDto(e.id.toString(), e.name, e.sets.map { SetDto(it.id.toString(), it.reps) }, e.holdSeconds, e.repGapSeconds, e.setRestSeconds, e.restAfterSeconds) },
            voiceEnabled = s.guidance.voiceEnabled, holdSecondMode = s.guidance.holdSecondMode.name, hapticsEnabled = s.guidance.hapticsEnabled)
    }
}
@Serializable internal data class SavedDto(val phase: String, val durationMs: Long, val remainingMs: Long)
@Serializable internal data class CheckpointDto(
    val schemaVersion: Int = 1, val snapshot: SnapshotDto, val phase: String,
    val exercise: Int, val set: Int, val rep: Int, val phaseDurationMs: Long, val remainingMs: Long,
    val completedReps: Long, val completedSets: Int, val completedExercises: Int, val revision: Long,
    val saved: SavedDto?, val pauseReason: String?, val deliberatelyPaused: Boolean, val storageError: Boolean,
    val activeElapsedMs: Long, val pausedElapsedMs: Long,
) {
    fun domain(): SessionCheckpoint {
        require(schemaVersion == 1)
        return SessionCheckpoint(WorkoutState(snapshot.domain(), Phase.valueOf(phase), Position(exercise, set, rep), phaseDurationMs,
            remainingMs = remainingMs, counts = CompletionCounts(completedReps, completedSets, completedExercises), revision = revision,
            savedPhase = saved?.let { SavedPhase(Phase.valueOf(it.phase), it.durationMs, it.remainingMs) },
            pauseReason = pauseReason?.let(PauseReason::valueOf), deliberatelyPaused = deliberatelyPaused, storageError = storageError,
            activeElapsedMs = activeElapsedMs, pausedElapsedMs = pausedElapsedMs), schemaVersion)
    }
    companion object {
        fun from(cp: SessionCheckpoint): CheckpointDto = cp.state.let { s ->
            CheckpointDto(cp.schemaVersion, SnapshotDto.from(requireNotNull(s.session)), s.phase.name, s.position.exercise, s.position.set, s.position.rep,
                s.phaseDurationMs, s.remainingMs, s.counts.reps, s.counts.sets, s.counts.exercises, s.revision,
                s.savedPhase?.let { SavedDto(it.phase.name, it.durationMs, it.remainingMs) }, s.pauseReason?.name, s.deliberatelyPaused, s.storageError, s.activeElapsedMs, s.pausedElapsedMs)
        }
    }
}

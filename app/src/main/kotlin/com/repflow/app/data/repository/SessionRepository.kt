package com.repflow.app.data.repository

import androidx.room.withTransaction
import com.repflow.app.data.db.*
import com.repflow.workout.model.*
import java.util.UUID

data class PreparedSession(val snapshot: SessionSnapshot, val routineRevision: Long)
enum class CommitResult { COMMITTED, ALREADY_COMMITTED }
interface SessionRepository {
    suspend fun prepareSnapshot(sessionId: UUID, guidance: Guidance): PreparedSession
    suspend fun commit(checkpoints: List<SessionCheckpoint>, expectedPreviousRevision: Long?, prepared: PreparedSession? = null): CommitResult
    suspend fun recoverable(): SessionCheckpoint?
    suspend fun latestSummary(): SessionCheckpoint?
}

class RoomSessionRepository(private val db: RepFlowDatabase, private val routines: RoutineRepository, private val codec: CheckpointCodec) : SessionRepository {
    private val dao = db.dao()
    override suspend fun prepareSnapshot(sessionId: UUID, guidance: Guidance): PreparedSession {
        val routine = routines.load()
        if (routine.activeSession) throw ActiveSessionConflict()
        val validation = PlanValidator.validate(routine.plan)
        if (!validation.isValid) throw InvalidRoutine(validation.errors)
        return PreparedSession(SessionSnapshot(sessionId, routine.plan.snapshot(), guidance), routine.revision)
    }
    override suspend fun commit(checkpoints: List<SessionCheckpoint>, expectedPreviousRevision: Long?, prepared: PreparedSession?): CommitResult = db.withTransaction {
        require(checkpoints.isNotEmpty())
        val last = checkpoints.last()
        val state = last.state
        val snapshot = requireNotNull(state.session)
        val id = snapshot.sessionId.toString()
        require(checkpoints.all { it.state.session == snapshot && CheckpointValidator.isValid(it) })
        require(checkpoints.zipWithNext().all { (a, b) -> b.state.revision > a.state.revision })
        val encoded = codec.encode(last)
        val old = dao.session(id)
        val previous = dao.checkpoint(id)
        if (old != null) {
            val checked = read(old) // corrupt data must not be overwritten by a retry
            if (checked == last) return@withTransaction CommitResult.ALREADY_COMMITTED
            if (old.activeSlot == null || previous == null || previous.revision != expectedPreviousRevision || checkpoints.first().state.revision <= previous.revision) throw DataConflict()
            if (old.planSnapshotJson != codec.encodeSnapshot(snapshot)) throw DataConflict()
            if (state.counts.reps < checked.state.counts.reps || state.counts.sets < checked.state.counts.sets || state.counts.exercises < checked.state.counts.exercises) throw DataConflict()
        } else {
            if (expectedPreviousRevision != null || prepared == null || prepared.snapshot != snapshot) throw DataConflict()
            if (dao.hasActiveSession()) throw ActiveSessionConflict()
            val routine = RoomRoutineRepository.decode(requireNotNull(dao.routine()))
            if (routine.revision != prepared.routineRevision || routine.plan != snapshot.plan) throw DataConflict()
        }
        val now = System.currentTimeMillis() // human-readable dates only, never interval progression
        val terminal = state.phase.isTerminal
        val row = SessionEntity(id, codec.encodeSnapshot(snapshot), 1, if (terminal) state.phase.name else if (state.phase == Phase.PAUSED) "PAUSED" else "RUNNING",
            if (terminal) null else 1, old?.startedAt ?: now, if (terminal) now else null, state.activeElapsedMs, state.pausedElapsedMs,
            state.counts.reps, state.counts.sets, state.counts.exercises)
        if (old == null) dao.insertSession(row) else dao.updateSession(row)
        dao.upsertCheckpoint(CheckpointEntity(id, state.revision, encoded, last.schemaVersion, now))
        if (terminal) dao.pruneTerminal(id)
        CommitResult.COMMITTED
    }
    override suspend fun recoverable(): SessionCheckpoint? = db.withTransaction { dao.activeSession()?.let { read(it) } }
    override suspend fun latestSummary(): SessionCheckpoint? = db.withTransaction { dao.latestTerminal()?.let { read(it) } }
    private suspend fun read(row: SessionEntity): SessionCheckpoint {
        val cp = dao.checkpoint(row.id) ?: throw InvalidStoredData()
        val decoded = codec.decode(cp.checkpointJson)
        val s = decoded.state
        val status = if (s.phase.isTerminal) s.phase.name else if (s.phase == Phase.PAUSED) "PAUSED" else "RUNNING"
        if (cp.revision != s.revision || cp.checkpointSchemaVersion != decoded.schemaVersion || row.snapshotSchemaVersion != 1 ||
            row.id != s.session?.sessionId.toString() || row.planSnapshotJson != codec.encodeSnapshot(requireNotNull(s.session)) ||
            row.status != status || row.activeSlot != (if (s.phase.isTerminal) null else 1) ||
            row.completedReps != s.counts.reps || row.completedSets != s.counts.sets || row.completedExercises != s.counts.exercises ||
            row.activeElapsedMs != s.activeElapsedMs || row.pausedElapsedMs != s.pausedElapsedMs) throw InvalidStoredData()
        return decoded
    }
}

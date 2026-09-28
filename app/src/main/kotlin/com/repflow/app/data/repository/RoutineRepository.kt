package com.repflow.app.data.repository

import androidx.room.withTransaction
import com.repflow.app.data.db.*
import com.repflow.workout.model.*
import java.util.UUID
import kotlinx.coroutines.flow.*

data class EditorMetadata(val sameReps: Boolean, val generalReps: Int)
data class StoredRoutine(val plan: WorkoutPlan, val revision: Long, val metadata: Map<UUID, EditorMetadata>, val activeSession: Boolean = false)
class DataConflict : IllegalStateException("Your workout changed. Reload it before saving again.")
class ActiveSessionConflict : IllegalStateException("Editing is unavailable while a workout is active or paused.")
class InvalidRoutine(val errors: List<ValidationError>) : IllegalArgumentException(errors.firstOrNull()?.message ?: "Invalid workout")
class InvalidStoredData : IllegalStateException("Saved data could not be read. Your data has been preserved.")

interface RoutineRepository {
    fun observe(): Flow<StoredRoutine>
    suspend fun load(): StoredRoutine
    suspend fun saveExercise(exercise: ExercisePlan, metadata: EditorMetadata, expectedRevision: Long)
    suspend fun duplicate(id: UUID, expectedRevision: Long)
    suspend fun delete(id: UUID, expectedRevision: Long)
    suspend fun reorder(ids: List<UUID>, expectedRevision: Long)
    suspend fun preparation(seconds: Long, expectedRevision: Long)
}

class RoomRoutineRepository(private val db: RepFlowDatabase) : RoutineRepository {
    private val dao = db.dao()
    private suspend fun initialize() = db.withTransaction {
        if (dao.routine() == null) dao.insertRoutine(RoutineEntity(UUID.randomUUID().toString()))
    }
    override fun observe(): Flow<StoredRoutine> = flow {
        initialize()
        emitAll(combine(dao.observeRoutine(), dao.observeActiveSession()) { graph, active ->
            decode(requireNotNull(graph)).copy(activeSession = active)
        })
    }
    override suspend fun load(): StoredRoutine {
        initialize()
        return db.withTransaction { decode(requireNotNull(dao.routine())).copy(activeSession = dao.hasActiveSession()) }
    }
    private suspend fun mutate(expectedRevision: Long, change: (StoredRoutine) -> StoredRoutine) {
        initialize()
        db.withTransaction {
            if (dao.hasActiveSession()) throw ActiveSessionConflict()
            val graph = requireNotNull(dao.routine())
            val old = decode(graph)
            if (old.revision != expectedRevision) throw DataConflict()
            val next = change(old)
            validateEditable(next.plan)
            next.plan.exercises.forEach { e ->
                val metadata = next.metadata.getValue(e.id)
                require(metadata.generalReps in 1..200)
                require(!metadata.sameReps || e.sets.all { it.reps == metadata.generalReps })
            }
            dao.updateRoutine(graph.routine.copy(prepareSeconds = next.plan.prepareSeconds, revision = Math.addExact(old.revision, 1), updatedAt = System.currentTimeMillis()))
            dao.deleteExercises(graph.routine.id)
            dao.insertExercises(next.plan.exercises.mapIndexed { index, e ->
                val meta = next.metadata.getValue(e.id)
                ExerciseEntity(e.id.toString(), graph.routine.id, index, e.name.trim(), e.holdSeconds, e.repGapSeconds, e.setRestSeconds, e.restAfterSeconds, meta.sameReps, meta.generalReps)
            })
            dao.insertSets(next.plan.exercises.flatMap { e -> e.sets.mapIndexed { index, s -> SetEntity(s.id.toString(), e.id.toString(), index, s.reps) } })
        }
    }
    override suspend fun saveExercise(exercise: ExercisePlan, metadata: EditorMetadata, expectedRevision: Long) = mutate(expectedRevision) { old ->
        val list = old.plan.exercises.toMutableList()
        val index = list.indexOfFirst { it.id == exercise.id }
        if (index < 0) list.add(exercise) else list[index] = exercise
        old.copy(plan = old.plan.copy(exercises = list), metadata = old.metadata + (exercise.id to metadata))
    }
    override suspend fun duplicate(id: UUID, expectedRevision: Long) = mutate(expectedRevision) { old ->
        val index = old.plan.exercises.indexOfFirst { it.id == id }
        if (index < 0) throw DataConflict()
        val original = old.plan.exercises[index]
        val duplicate = original.copy(id = UUID.randomUUID(), sets = original.sets.map { it.copy(id = UUID.randomUUID()) })
        val list = old.plan.exercises.toMutableList().apply { add(index + 1, duplicate) }
        old.copy(plan = old.plan.copy(exercises = list), metadata = old.metadata + (duplicate.id to old.metadata.getValue(id)))
    }
    override suspend fun delete(id: UUID, expectedRevision: Long) = mutate(expectedRevision) { old ->
        if (old.plan.exercises.none { it.id == id }) throw DataConflict()
        old.copy(plan = old.plan.copy(exercises = old.plan.exercises.filterNot { it.id == id }), metadata = old.metadata - id)
    }
    override suspend fun reorder(ids: List<UUID>, expectedRevision: Long) = mutate(expectedRevision) { old ->
        if (ids.size != old.plan.exercises.size || ids.toSet() != old.plan.exercises.map { it.id }.toSet()) throw DataConflict()
        val byId = old.plan.exercises.associateBy { it.id }
        old.copy(plan = old.plan.copy(exercises = ids.map { byId.getValue(it) }))
    }
    override suspend fun preparation(seconds: Long, expectedRevision: Long) = mutate(expectedRevision) { it.copy(plan = it.plan.copy(prepareSeconds = seconds)) }

    companion object {
        fun validateEditable(plan: WorkoutPlan) {
            if (plan.exercises.isEmpty()) {
                if (plan.prepareSeconds !in 0..30) throw InvalidRoutine(listOf(ValidationError("prepareSeconds", "Must be between 0 and 30.")))
            } else PlanValidator.validate(plan).let { if (!it.isValid) throw InvalidRoutine(it.errors) }
        }
        fun decode(graph: RoutineGraph): StoredRoutine = try {
            val sorted = graph.exercises.sortedBy { it.exercise.position }
            require(sorted.map { it.exercise.position } == sorted.indices.toList())
            val exercises = sorted.map { row ->
                val e = row.exercise
                val sets = row.sets.sortedBy { it.position }
                require(sets.map { it.position } == sets.indices.toList())
                require(e.generalReps in 1..200 && (!e.sameReps || sets.all { it.reps == e.generalReps }))
                ExercisePlan(UUID.fromString(e.id), e.name, sets.map { SetPlan(UUID.fromString(it.id), it.reps) }, e.holdSeconds, e.repGapSeconds, e.setRestSeconds, e.restAfterSeconds)
            }
            val plan = WorkoutPlan(UUID.fromString(graph.routine.id), exercises, graph.routine.prepareSeconds, graph.routine.name)
            validateEditable(plan)
            require(graph.routine.revision >= 0)
            StoredRoutine(plan.snapshot(), graph.routine.revision, sorted.associate { UUID.fromString(it.exercise.id) to EditorMetadata(it.exercise.sameReps, it.exercise.generalReps) })
        } catch (_: IllegalArgumentException) { throw InvalidStoredData() }
    }
}

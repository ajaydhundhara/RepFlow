package com.repflow.app.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "routines", indices = [Index(value = ["slot"], unique = true)])
data class RoutineEntity(@PrimaryKey val id: String, val slot: Int = 1, val name: String = "Your workout", val prepareSeconds: Long = 5, val revision: Long = 0, val updatedAt: Long = 0)

@Entity(tableName = "exercises", foreignKeys = [ForeignKey(entity = RoutineEntity::class, parentColumns = ["id"], childColumns = ["routineId"], onDelete = ForeignKey.CASCADE)], indices = [Index("routineId"), Index(value = ["routineId", "position"], unique = true)])
data class ExerciseEntity(@PrimaryKey val id: String, val routineId: String, val position: Int, val name: String, val holdSeconds: Long, val repGapSeconds: Long, val setRestSeconds: Long, val restAfterSeconds: Long, val sameReps: Boolean, val generalReps: Int)

@Entity(tableName = "sets", foreignKeys = [ForeignKey(entity = ExerciseEntity::class, parentColumns = ["id"], childColumns = ["exerciseId"], onDelete = ForeignKey.CASCADE)], indices = [Index("exerciseId"), Index(value = ["exerciseId", "position"], unique = true)])
data class SetEntity(@PrimaryKey val id: String, val exerciseId: String, val position: Int, val reps: Int)

data class ExerciseWithSets(@Embedded val exercise: ExerciseEntity, @Relation(parentColumn = "id", entityColumn = "exerciseId") val sets: List<SetEntity>)
data class RoutineGraph(@Embedded val routine: RoutineEntity, @Relation(entity = ExerciseEntity::class, parentColumn = "id", entityColumn = "routineId") val exercises: List<ExerciseWithSets>)

// A nullable unique slot allows one active session and any retained terminal row.
@Entity(tableName = "sessions", indices = [Index(value = ["activeSlot"], unique = true)])
data class SessionEntity(@PrimaryKey val id: String, val planSnapshotJson: String, val snapshotSchemaVersion: Int, val status: String, val activeSlot: Int?, val startedAt: Long, val endedAt: Long?, val activeElapsedMs: Long, val pausedElapsedMs: Long, val completedReps: Long, val completedSets: Int, val completedExercises: Int)

@Entity(tableName = "checkpoints", foreignKeys = [ForeignKey(entity = SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)])
data class CheckpointEntity(@PrimaryKey val sessionId: String, val revision: Long, val checkpointJson: String, val checkpointSchemaVersion: Int, val updatedAt: Long)

@Dao
interface RepFlowDao {
    @Transaction @Query("SELECT * FROM routines WHERE slot = 1") suspend fun routine(): RoutineGraph?
    @Transaction @Query("SELECT * FROM routines WHERE slot = 1") fun observeRoutine(): Flow<RoutineGraph?>
    @Insert suspend fun insertRoutine(row: RoutineEntity)
    @Update suspend fun updateRoutine(row: RoutineEntity)
    @Query("DELETE FROM exercises WHERE routineId = :routineId") suspend fun deleteExercises(routineId: String)
    @Insert suspend fun insertExercises(rows: List<ExerciseEntity>)
    @Insert suspend fun insertSets(rows: List<SetEntity>)
    @Query("SELECT EXISTS(SELECT 1 FROM sessions WHERE activeSlot = 1)") suspend fun hasActiveSession(): Boolean
    @Query("SELECT EXISTS(SELECT 1 FROM sessions WHERE activeSlot = 1)") fun observeActiveSession(): Flow<Boolean>
    @Query("SELECT * FROM sessions WHERE id = :id") suspend fun session(id: String): SessionEntity?
    @Query("SELECT * FROM sessions WHERE activeSlot = 1") suspend fun activeSession(): SessionEntity?
    @Query("SELECT * FROM sessions WHERE activeSlot IS NULL ORDER BY endedAt DESC LIMIT 1") suspend fun latestTerminal(): SessionEntity?
    @Query("SELECT * FROM checkpoints WHERE sessionId = :id") suspend fun checkpoint(id: String): CheckpointEntity?
    @Insert suspend fun insertSession(row: SessionEntity)
    @Update suspend fun updateSession(row: SessionEntity)
    @Upsert suspend fun upsertCheckpoint(row: CheckpointEntity)
    @Query("DELETE FROM sessions WHERE activeSlot IS NULL AND id != :keepId") suspend fun pruneTerminal(keepId: String)
}

@Database(entities = [RoutineEntity::class, ExerciseEntity::class, SetEntity::class, SessionEntity::class, CheckpointEntity::class], version = 1, exportSchema = true)
abstract class RepFlowDatabase : RoomDatabase() { abstract fun dao(): RepFlowDao }

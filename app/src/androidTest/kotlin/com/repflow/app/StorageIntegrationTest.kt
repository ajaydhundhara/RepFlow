package com.repflow.app

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.repflow.app.data.db.*
import com.repflow.app.data.repository.*
import com.repflow.app.data.preferences.*
import com.repflow.workout.Clock
import com.repflow.workout.engine.*
import com.repflow.workout.model.*
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*

internal fun fixture(): WorkoutPlan {
    val context = InstrumentationRegistry.getInstrumentation().context
    val root = JSONObject(context.assets.open("example-routine.json").bufferedReader().readText())
    val exercises = root.getJSONArray("exercises")
    return WorkoutPlan(UUID.fromString(root.getString("id")), (0 until exercises.length()).map { i ->
        val e = exercises.getJSONObject(i); val sets = e.getJSONArray("sets")
        ExercisePlan(UUID.fromString(e.getString("id")), e.getString("name"), (0 until sets.length()).map { j -> sets.getJSONObject(j).let { SetPlan(UUID.fromString(it.getString("id")), it.getInt("reps")) } },
            e.getLong("holdSeconds"), e.getLong("repGapSeconds"), e.getLong("setRestSeconds"), e.getLong("restAfterSeconds"))
    }, root.getLong("prepareSeconds"), root.getString("name"))
}
class StorageIntegrationTest {
    @get:Rule val schemas = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), RepFlowDatabase::class.java)
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: RepFlowDatabase
    private lateinit var routines: RoomRoutineRepository
    private lateinit var sessions: RoomSessionRepository
    private val codec = CheckpointCodec()
    @Before fun setup() { db = Room.inMemoryDatabaseBuilder(context, RepFlowDatabase::class.java).build(); wire() }
    private fun wire() { routines = RoomRoutineRepository(db); sessions = RoomSessionRepository(db, routines, codec) }
    @After fun cleanup() { db.close() }
    private suspend fun populate() {
        fixture().exercises.forEach { routines.saveExercise(it, EditorMetadata(true, it.sets.first().reps), routines.load().revision) }
    }
    private suspend fun start(id: UUID = UUID.randomUUID()): Pair<PreparedSession, WorkoutEngine> {
        val prepared = sessions.prepareSnapshot(id, Guidance(voiceEnabled = false))
        val engine = WorkoutEngine(Clock { 0 })
        val write = engine.dispatch(Command.Start(prepared.snapshot)).effects.filterIsInstance<Effect.Persist>().single()
        sessions.commit(write.checkpoints, null, prepared)
        engine.dispatch(Command.PersistenceSucceeded(id, write.transactionId))
        return prepared to engine
    }
    @Test fun firstCreationFixtureAndFileReopenPreserveDataAndSchema() = runBlocking {
        val name = "m2-reopen-${UUID.randomUUID()}.db"
        db.close(); db = Room.databaseBuilder(context, RepFlowDatabase::class.java, name).build(); wire()
        try {
            assertTrue(routines.load().plan.exercises.isEmpty()); assertEquals(5, routines.load().plan.prepareSeconds)
            populate(); val before = routines.load()
            assertEquals(109, PlanValidator.validate(before.plan).totals!!.timedSeconds)
            assertEquals(10, PlanValidator.validate(before.plan).totals!!.guidedReps)
            db.close(); db = Room.databaseBuilder(context, RepFlowDatabase::class.java, name).build(); wire()
            assertEquals(before, routines.load())
            assertEquals(1, db.openHelper.readableDatabase.version)
        } finally { db.close(); context.deleteDatabase(name) }
    }
    @Test fun exportedVersionOneSchemaOpensWithoutDestructiveMigration() = runBlocking {
        val name = "m2-schema-${UUID.randomUUID()}.db"
        schemas.createDatabase(name, 1).close()
        val fromSchema = Room.databaseBuilder(context, RepFlowDatabase::class.java, name).build()
        try { assertTrue(RoomRoutineRepository(fromSchema).load().plan.exercises.isEmpty()) }
        finally { fromSchema.close(); context.deleteDatabase(name) }
    }
    @Test fun duplicateReorderDeleteAndMetadataRemainIndependent() = runBlocking {
        populate(); val first = routines.load().plan.exercises.first()
        routines.duplicate(first.id, routines.load().revision)
        val three = routines.load(); val duplicate = three.plan.exercises[1]
        assertNotEquals(first.id, duplicate.id); assertTrue(first.sets.map { it.id }.intersect(duplicate.sets.map { it.id }.toSet()).isEmpty())
        routines.saveExercise(duplicate.copy(name = "Independent", sets = duplicate.sets.mapIndexed { i, s -> s.copy(reps = i + 1) }), EditorMetadata(false, 7), three.revision)
        assertEquals(first, routines.load().plan.exercises.first())
        assertEquals(EditorMetadata(false, 7), routines.load().metadata[duplicate.id])
        val reversed = routines.load().plan.exercises.reversed().map { it.id }
        routines.reorder(reversed, routines.load().revision)
        assertEquals(reversed, routines.load().plan.exercises.map { it.id })
        reversed.forEach { routines.delete(it, routines.load().revision) }
        assertTrue(routines.load().plan.exercises.isEmpty())
    }
    @Test fun staleEditsInvalidOrderAndInvalidPlanLeaveDatabaseUnchanged() = runBlocking {
        populate(); val before = routines.load()
        expect<DataConflict> { routines.delete(before.plan.exercises.first().id, before.revision - 1) }
        expect<DataConflict> { routines.reorder(listOf(before.plan.exercises.first().id), before.revision) }
        expect<InvalidRoutine> { routines.saveExercise(before.plan.exercises.first().copy(holdSeconds = Long.MAX_VALUE), before.metadata.values.first(), before.revision) }
        assertEquals(before, routines.load())
    }
    @Test fun sqlFailureRollsBackExerciseAndRevisionTogether() = runBlocking {
        populate(); val before = routines.load()
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_set BEFORE INSERT ON sets BEGIN SELECT RAISE(ABORT, 'injected rollback'); END")
        expect<Exception> { routines.duplicate(before.plan.exercises.first().id, before.revision) }
        assertEquals(before, routines.load())
    }
    @Test fun initialSnapshotRejectsInterveningEditAndActiveSessionLocksAllMutations() = runBlocking {
        populate(); val prepared = sessions.prepareSnapshot(UUID.randomUUID(), Guidance(false))
        routines.preparation(0, routines.load().revision)
        val write = WorkoutEngine(Clock { 0 }).dispatch(Command.Start(prepared.snapshot)).effects.filterIsInstance<Effect.Persist>().single()
        expect<DataConflict> { sessions.commit(write.checkpoints, null, prepared) }
        start(); val before = routines.load(); assertTrue(before.activeSession)
        val e = before.plan.exercises.first()
        expect<ActiveSessionConflict> { routines.delete(e.id, before.revision) }
        expect<ActiveSessionConflict> { routines.duplicate(e.id, before.revision) }
        expect<ActiveSessionConflict> { routines.reorder(before.plan.exercises.map { it.id }, before.revision) }
        expect<ActiveSessionConflict> { routines.preparation(5, before.revision) }
        expect<ActiveSessionConflict> { routines.saveExercise(e, before.metadata.getValue(e.id), before.revision) }
    }
    @Test fun concurrentStartsAllowExactlyOneActiveSession() = runBlocking {
        populate()
        val a = sessions.prepareSnapshot(UUID.randomUUID(), Guidance(false)); val b = sessions.prepareSnapshot(UUID.randomUUID(), Guidance(false))
        val results = listOf(a, b).map { prepared -> async(Dispatchers.IO) {
            try { val write = WorkoutEngine(Clock { 0 }).dispatch(Command.Start(prepared.snapshot)).effects.filterIsInstance<Effect.Persist>().single(); sessions.commit(write.checkpoints, null, prepared); true }
            catch (_: ActiveSessionConflict) { false }
        } }.awaitAll()
        assertEquals(1, results.count { it }); assertNotNull(sessions.recoverable())
        val active = db.dao().activeSession()!!
        expect<Exception> { db.dao().insertSession(active.copy(id = UUID.randomUUID().toString())) }
    }
    @Test fun checkpointRoundTripUsesRealRoomAndRecoversExactPauseWithoutDeadlines() = runBlocking {
        populate(); routines.preparation(0, routines.load().revision)
        var now = 0L
        val prepared = sessions.prepareSnapshot(UUID.randomUUID(), Guidance(false)); val engine = WorkoutEngine(Clock { now })
        var previous: Long? = null
        suspend fun send(command: Command) {
            var result = engine.dispatch(command)
            while (true) {
                val write = result.effects.filterIsInstance<Effect.Persist>().singleOrNull() ?: break
                assertEquals(CommitResult.COMMITTED, sessions.commit(write.checkpoints, previous, if (previous == null) prepared else null))
                assertEquals(CommitResult.ALREADY_COMMITTED, sessions.commit(write.checkpoints, previous, if (previous == null) prepared else null))
                previous = write.checkpoints.last().state.revision
                result = engine.dispatch(Command.PersistenceSucceeded(prepared.snapshot.sessionId, write.transactionId))
            }
        }
        val id = prepared.snapshot.sessionId
        send(Command.Start(prepared.snapshot))
        val running = sessions.recoverable()!!
        now = 1_000; send(Command.Tick(id)); now = 2_125; send(Command.Pause(id))
        val paused = sessions.recoverable()!!
        assertEquals(2_875, paused.state.remainingMs); assertNull(paused.state.deadlineMs)
        assertEquals(paused, codec.decode(codec.encode(paused)))
        expect<DataConflict> { sessions.commit(listOf(running), previous) }
        val recovered = WorkoutEngine(Clock { 987_654 })
        val recovery = recovered.dispatch(Command.Recover(paused)).effects.filterIsInstance<Effect.Persist>().single()
        sessions.commit(recovery.checkpoints, previous)
        recovered.dispatch(Command.PersistenceSucceeded(id, recovery.transactionId))
        assertEquals(2_875, recovered.currentState().remainingMs)
        assertEquals(Phase.PAUSED, recovered.currentState().phase)
        val interrupted = WorkoutEngine(Clock { 2 })
        val restart = interrupted.dispatch(Command.Recover(running))
        assertEquals(5_000, restart.state.remainingMs); assertEquals(0, restart.state.counts.reps)
    }
    @Test fun completionRollbackNeverPublishesUncommittedCounts() = runBlocking {
        val e = fixture().exercises.first().copy(sets = listOf(fixture().exercises.first().sets.first().copy(reps = 1)), holdSeconds = 1)
        routines.saveExercise(e, EditorMetadata(true, 1), routines.load().revision); routines.preparation(0, routines.load().revision)
        var now = 0L
        val prepared = sessions.prepareSnapshot(UUID.randomUUID(), Guidance(false)); val engine = WorkoutEngine(Clock { now })
        val first = engine.dispatch(Command.Start(prepared.snapshot)).effects.filterIsInstance<Effect.Persist>().single()
        sessions.commit(first.checkpoints, null, prepared); engine.dispatch(Command.PersistenceSucceeded(prepared.snapshot.sessionId, first.transactionId))
        val before = sessions.recoverable()!!
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_cp BEFORE UPDATE ON checkpoints BEGIN SELECT RAISE(ABORT, 'injected rollback'); END")
        now = 1_000
        val end = engine.dispatch(Command.Tick(prepared.snapshot.sessionId)).effects.filterIsInstance<Effect.Persist>().single()
        expect<Exception> { sessions.commit(end.checkpoints, before.state.revision) }
        val failed = engine.dispatch(Command.PersistenceFailed(prepared.snapshot.sessionId, end.transactionId))
        assertEquals(0, failed.state.counts.reps); assertEquals(Phase.PAUSED, failed.state.phase)
        assertEquals(before, sessions.recoverable()); assertNull(sessions.latestSummary())
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_cp")
        // The original write was definitely rolled back. Its deterministic content can be committed once.
        assertEquals(CommitResult.COMMITTED, sessions.commit(end.checkpoints, before.state.revision))
        assertEquals(1, sessions.latestSummary()!!.state.counts.reps); assertNull(sessions.recoverable())
        val terminal = sessions.latestSummary()
        routines.delete(e.id, routines.load().revision)
        assertEquals(terminal, sessions.latestSummary()) // editable rows cannot cascade into snapshots
    }
    @Test fun corruptAndUnsupportedCheckpointIsPreservedAndNeverOverwritten() = runBlocking {
        populate(); val (prepared, _) = start()
        val row = db.dao().checkpoint(prepared.snapshot.sessionId.toString())!!
        val bad = row.copy(checkpointJson = row.checkpointJson.replaceFirst("\"schemaVersion\":1", "\"schemaVersion\":99"))
        db.dao().upsertCheckpoint(bad)
        expect<InvalidStoredData> { sessions.recoverable() }
        assertEquals(bad, db.dao().checkpoint(row.sessionId))
        expect<InvalidStoredData> { codec.decode("not JSON") }
        expect<InvalidStoredData> { codec.decode(row.checkpointJson.replaceFirst("\"phase\":\"PREPARE_EXERCISE\"", "\"phase\":\"FUTURE\"")) }
    }
    @Test fun preferencesDefaultsAppearanceAndFileReopen() = runBlocking {
        val file = File(context.cacheDir, "m2-${UUID.randomUUID()}.preferences_pb")
        var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        try {
            var repo = DataStorePreferencesRepository(store)
            assertEquals(UserPreferences(), repo.preferences.first())
            repo.setAppearance(Appearance.DARK)
            repo.setPlayback(UserPreferences(voiceEnabled = false, holdSecondMode = HoldSecondMode.SPOKEN, hapticsEnabled = true, keepScreenAwake = false, preferredLocalVoice = "local-test-voice"))
            scope.coroutineContext.job.cancelAndJoin()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }); repo = DataStorePreferencesRepository(store)
            assertEquals(UserPreferences(appearance = Appearance.DARK, voiceEnabled = false, holdSecondMode = HoldSecondMode.SPOKEN, hapticsEnabled = true, keepScreenAwake = false, preferredLocalVoice = "local-test-voice"), repo.preferences.first())
        } finally { scope.coroutineContext.job.cancelAndJoin(); file.delete() }
    }
    private suspend inline fun <reified T : Throwable> expect(noinline action: suspend () -> Unit) {
        try { action(); fail("Expected ${T::class.java.simpleName}") } catch (e: Throwable) { if (e !is T) throw e }
    }
}

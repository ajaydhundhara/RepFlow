package com.repflow.app

import com.repflow.app.data.repository.*
import com.repflow.app.platform.workout.*
import com.repflow.workout.Clock
import com.repflow.workout.engine.*
import com.repflow.workout.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import kotlinx.serialization.json.*

@OptIn(ExperimentalCoroutinesApi::class)
class CoordinatorTest {
    private fun plan(reps: List<Int> = listOf(3, 3), prepare: Long = 5) = WorkoutPlan(UUID.randomUUID(), listOf(
        ExercisePlan(UUID.randomUUID(), "Squat hold", reps.map { SetPlan(UUID.randomUUID(), it) }, 5, 2, 30, 20),
        ExercisePlan(UUID.randomUUID(), "Calf raise", listOf(SetPlan(UUID.randomUUID(), 4)), 2, 1, 30, 30)), prepare)
    private fun fixture(): WorkoutPlan {
        val root = Json.parseToJsonElement(requireNotNull(javaClass.classLoader!!.getResource("example-routine.json")).readText()).jsonObject
        fun JsonObject.long(key: String) = getValue(key).jsonPrimitive.long
        fun JsonObject.id() = UUID.fromString(getValue("id").jsonPrimitive.content)
        return WorkoutPlan(root.id(), root.getValue("exercises").jsonArray.map { item ->
            val e = item.jsonObject
            ExercisePlan(e.id(), e.getValue("name").jsonPrimitive.content, e.getValue("sets").jsonArray.map { it.jsonObject.let { set -> SetPlan(set.id(), set.long("reps").toInt()) } }, e.long("holdSeconds"), e.long("repGapSeconds"), e.long("setRestSeconds"), e.long("restAfterSeconds"))
        }, root.long("prepareSeconds"), root.getValue("name").jsonPrimitive.content)
    }
    private class Store(val plan: WorkoutPlan) : SessionRepository {
        var ackGate: CompletableDeferred<Unit>? = null
        var readGate: CompletableDeferred<Unit>? = null
        var saved: SessionCheckpoint? = null; var fail = false; var lostAck = false; var latency = 0L; var readFails = false; var commits = 0
        override suspend fun prepareSnapshot(sessionId: UUID, guidance: Guidance) = PreparedSession(SessionSnapshot(sessionId, plan, guidance), 0)
        override suspend fun commit(checkpoints: List<SessionCheckpoint>, expectedPreviousRevision: Long?, prepared: PreparedSession?): CommitResult {
            commits++
            delay(latency)
            if (fail) throw IllegalStateException("rollback")
            if (saved == checkpoints.last()) return CommitResult.ALREADY_COMMITTED
            check(saved?.state?.revision == expectedPreviousRevision)
            saved = checkpoints.last()
            ackGate?.let { withContext(NonCancellable) { it.await() } }
            if (lostAck) { lostAck = false; throw IllegalStateException("lost acknowledgement") }
            return CommitResult.COMMITTED
        }
        override suspend fun recoverable(): SessionCheckpoint? { readGate?.let { withContext(NonCancellable) { it.await() } }; if (readFails) error("read failed"); return saved?.takeUnless { it.state.phase.isTerminal } }
        override suspend fun latestSummary(): SessionCheckpoint? { if (readFails) error("read failed"); return saved?.takeIf { it.state.phase.isTerminal } }
    }
    private class Audio : CuePlayer {
        var callback: ((Command) -> Unit)? = null
        var closes = 0
        val cues = mutableListOf<CueRequest>(); var cancellations = 0; var disposed = false
        override fun play(cue: CueRequest, current: () -> WorkoutState, reply: (Command) -> Unit) { cues += cue; callback = reply }
        override fun cancel() { cancellations++ }
        override fun haptic() {}
        override fun close() { disposed = true; closes++ }
    }
    @Test fun immediateDispatcherDoesNotLatchTheTickCoalescingFlag() = runTest {
        val store = Store(plan(prepare = 0)); var state = CoordinatorState()
        val immediate = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), immediate, { state = it })
        try {
            runner.start(store.prepareSnapshot(UUID.randomUUID(), Guidance(false)))
            advanceTimeBy(5_100); runCurrent()
            assertEquals(1L, state.workout.counts.reps)
            assertEquals(Phase.REP_GAP, state.workout.phase)
        } finally { runner.close(); immediate.cancel() }
    }
    @Test fun fixtureRuns109SecondsWithTenCommittedRepsAndOneCompletionCue() = runTest {
        val store = Store(fixture()); val audio = Audio(); var state = CoordinatorState()
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, audio, backgroundScope, { state = it })
        val prepared = store.prepareSnapshot(UUID.randomUUID(), Guidance(false))
        runner.start(prepared); runCurrent()
        assertEquals(Phase.PREPARE_EXERCISE, state.workout.phase)
        runner.submit(Command.Start(prepared.snapshot)); runCurrent()
        advanceTimeBy(109_000); runCurrent()
        assertEquals(Phase.COMPLETED, state.workout.phase)
        assertEquals(CompletionCounts(10, 3, 2), state.workout.counts)
        assertEquals(109_000L, state.workout.activeElapsedMs)
        assertEquals(state.workout.counts, store.saved!!.state.counts)
        runner.submit(Command.Stop(prepared.snapshot.sessionId)); runner.submit(Command.Tick(prepared.snapshot.sessionId)); runCurrent()
        assertEquals(1, audio.cues.count { it.id.kind == CueKind.COMPLETE })
        runner.close(); assertTrue(audio.disposed)
    }
    @Test fun pauseResumeAndStaleRestCommandPreserveExactHold() = runTest {
        val store = Store(plan(prepare = 0)); var state = CoordinatorState()
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, { state = it })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(false)); runner.start(p); runCurrent()
        advanceTimeBy(2_125); runCurrent(); runner.submit(Command.Pause(p.snapshot.sessionId)); runCurrent()
        assertEquals(2_875L, state.workout.remainingMs)
        advanceTimeBy(60_000); runner.submit(Command.Resume(p.snapshot.sessionId)); runCurrent()
        assertEquals(Phase.RESUME_COUNTDOWN, state.workout.phase)
        advanceTimeBy(3_000); runCurrent()
        runner.submit(Command.SkipRest(p.snapshot.sessionId, state.workout.revision - 1)); runCurrent()
        assertEquals(Phase.HOLD, state.workout.phase); assertEquals(2_875L, state.workout.remainingMs)
        advanceTimeBy(2_900); runCurrent(); assertEquals(1L, state.workout.counts.reps)
        runner.close()
    }
    @Test fun rollbackPausesWithoutCreditAndRetryDoesNotResume() = runTest {
        val store = Store(plan(prepare = 0)); var state = CoordinatorState()
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, { state = it })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(false)); runner.start(p); runCurrent()
        store.fail = true; advanceTimeBy(5_000); runCurrent()
        assertEquals(0L, state.workout.counts.reps); assertTrue(state.workout.storageError)
        store.fail = false; runner.submit(Command.RetryPersistence(p.snapshot.sessionId)); runCurrent()
        assertEquals(Phase.PAUSED, state.workout.phase); assertFalse(state.workout.storageError)
        runner.close()
    }
    @Test fun lostAcknowledgementReconcilesWithoutDuplicateProgress() = runTest {
        val store = Store(plan(prepare = 0)); var state = CoordinatorState()
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, { state = it })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(false)); runner.start(p); runCurrent()
        store.lostAck = true; advanceTimeBy(5_000); runCurrent()
        assertEquals(1L, state.workout.counts.reps); assertFalse(state.workout.storageError)
        runner.close()
    }
    @Test fun slowStorageCancelsCuesAndNeverFastForwardsUnobservedHolds() = runTest {
        val store = Store(plan(prepare = 0)); val audio = Audio(); var state = CoordinatorState()
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, audio, backgroundScope, { state = it })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(false)); runner.start(p); runCurrent()
        store.latency = 3_000; advanceTimeBy(7_200); runCurrent(); assertTrue(state.stalled)
        assertEquals(0L, state.workout.counts.reps)
        advanceTimeBy(4_000); runCurrent()
        assertEquals(Phase.PAUSED, state.workout.phase); assertEquals(1L, state.workout.counts.reps)
        runner.close()
    }
    @Test fun storedActiveHoldRecoversPausedAndExplicitResumeRestartsFullHold() = runTest {
        val store = Store(plan(prepare = 0)); var state = CoordinatorState()
        val first = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, {})
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(false)); first.start(p); runCurrent(); advanceTimeBy(2_000); first.close()
        val next = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, { state = it })
        next.recover(store.saved!!); runCurrent()
        assertEquals(Phase.PAUSED, state.workout.phase); assertEquals(5_000L, state.workout.remainingMs)
        next.submit(Command.Resume(p.snapshot.sessionId)); runCurrent(); advanceTimeBy(3_000); runCurrent()
        assertEquals(Phase.HOLD, state.workout.phase); assertEquals(0L, state.workout.counts.reps)
        next.close()
    }
    @Test fun uncertainCommitRetriesOnlyTheReadUntilOutcomeIsKnown() = runTest {
        val store = Store(plan(prepare = 0)); var state = CoordinatorState()
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, { state = it })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(false)); runner.start(p); runCurrent()
        store.lostAck = true; store.readFails = true
        advanceTimeBy(5_000); runCurrent()
        assertTrue(state.stalled); assertFalse(state.saving); assertEquals(0L, state.workout.counts.reps)
        val writes = store.commits
        runner.submit(Command.RetryPersistence(p.snapshot.sessionId)); runCurrent(); assertEquals(writes, store.commits)
        store.readFails = false
        runner.submit(Command.RetryPersistence(p.snapshot.sessionId)); runCurrent()
        assertEquals(writes + 1, store.commits) // A new paused checkpoint follows reconciliation.
        assertEquals(Phase.PAUSED, state.workout.phase); assertEquals(1L, state.workout.counts.reps)
        runner.close()
    }
    @Test fun boundedMailboxRejectsFloodAndKeepsPauseEffective() = runTest {
        val store = Store(plan(prepare = 0)); var state = CoordinatorState()
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, { state = it })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(false)); runner.start(p); runCurrent()
        val accepted = (1..100).count { runner.submit(Command.Pause(p.snapshot.sessionId)) }
        assertEquals(65, accepted) // One handed to the suspended consumer plus 64 buffered.
        runCurrent()
        assertEquals(Phase.PAUSED, state.workout.phase); assertEquals(0L, state.workout.counts.reps)
        runner.close()
    }
    @Test fun oneRepZeroRestsAndExactBoundaryPauseCommitOnlyOnce() = runTest {
        val plan = WorkoutPlan(UUID.randomUUID(), listOf(ExercisePlan(UUID.randomUUID(), "One", listOf(SetPlan(UUID.randomUUID(), 1)), 1, 0, 0, 0)), 0)
        val store = Store(plan); val audio = Audio(); var state = CoordinatorState()
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, audio, backgroundScope, { state = it })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(false)); runner.start(p); runCurrent()
        advanceTimeBy(1_000); runner.submit(Command.Pause(p.snapshot.sessionId)); runCurrent()
        assertEquals(Phase.COMPLETED, state.workout.phase); assertEquals(CompletionCounts(1, 1, 1), state.workout.counts)
        // Pause suppresses output immediately even when the boundary commits completion.
        assertEquals(0, audio.cues.count { it.id.kind == CueKind.COMPLETE })
        runner.close()
    }
    @Test fun introductionWatchdogAndSlowSpeechDoNotDriveHoldsOrAcceptLateCallbacks() = runTest {
        val store = Store(plan(prepare = 0)); val audio = Audio(); var state = CoordinatorState()
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, audio, backgroundScope, { state = it })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(true, HoldSecondMode.SPOKEN)); runner.start(p); runCurrent()
        val old = state.workout.revision
        advanceTimeBy(8_000); runCurrent(); assertEquals(Phase.ANNOUNCE_SET, state.workout.phase)
        runner.submit(Command.AnnouncementFinished(p.snapshot.sessionId, old)); runCurrent()
        assertEquals(Phase.ANNOUNCE_SET, state.workout.phase)
        runner.submit(Command.AnnouncementFinished(p.snapshot.sessionId, state.workout.revision)); runCurrent()
        val holdRevision = state.workout.revision
        advanceTimeBy(5_000); runCurrent()
        assertEquals(Phase.REP_GAP, state.workout.phase); assertEquals(1L, state.workout.counts.reps)
        assertEquals(0, audio.cues.count { it.id.revision == holdRevision && it.id.kind == CueKind.HOLD_SECOND })
        runner.submit(Command.Stop(p.snapshot.sessionId)); runCurrent()
        val count = audio.cues.size
        runner.submit(Command.AnnouncementFinished(p.snapshot.sessionId, old)); runCurrent()
        assertEquals(Phase.CANCELLED, state.workout.phase); assertEquals(count, audio.cues.size)
        runner.close()
    }

    @Test fun unequalTargetsAndZeroRestsRemainCorrectThroughCoordinatorPersistence() = runTest {
        val unequal = plan(reps = listOf(2, 1))
        val zeroRests = unequal.copy(prepareSeconds = 0, exercises = unequal.exercises.map { it.copy(repGapSeconds = 0, setRestSeconds = 0, restAfterSeconds = 0) })
        for ((plan, seconds) in listOf(unequal to 88L, zeroRests to 23L)) {
            val store = Store(plan); var state = CoordinatorState()
            val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, { state = it })
            runner.start(store.prepareSnapshot(UUID.randomUUID(), Guidance(false))); runCurrent()
            assertEquals(seconds, PlanValidator.validate(plan).totals!!.timedSeconds)
            advanceTimeBy(seconds * 1_000); runCurrent()
            assertEquals(Phase.COMPLETED, state.workout.phase)
            assertEquals(CompletionCounts(7, 3, 2), state.workout.counts)
            assertEquals(state.workout.counts, store.saved!!.state.counts)
            runner.close()
        }
    }

    @Test fun firstCommitWithLostAcknowledgementAndFailedReadCanBeReconciled() = runTest {
        val store = Store(plan()); store.lostAck = true; store.readFails = true
        var state = CoordinatorState()
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, { state = it })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(false)); runner.start(p); runCurrent()
        assertTrue(state.stalled); assertNull(state.workout.session)
        store.readFails = false; runner.submit(Command.RetryPersistence(p.snapshot.sessionId)); runCurrent()
        assertEquals(Phase.PAUSED, state.workout.phase); assertFalse(state.stalled)
        assertEquals(0L, state.workout.counts.reps)
        runner.close()
    }

    @Test fun stopDuringFirstWriteSuppressesEveryCueAndWaitsForDurableCancellation() = runTest {
        val store = Store(plan()); store.latency = 500
        val audio = Audio(); var state = CoordinatorState(); var released = 0
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, audio, backgroundScope, { state = it }, { released++ })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(true)); runner.start(p); runCurrent()
        assertNull(state.workout.session); runner.submit(Command.Stop(p.snapshot.sessionId)); runCurrent()
        assertTrue(released > 0); assertTrue(audio.cues.isEmpty()); assertTrue(state.saving)
        advanceTimeBy(1_000); runCurrent()
        assertEquals(Phase.CANCELLED, state.workout.phase); assertTrue(audio.cues.isEmpty())
        assertEquals(state.workout.phase, store.saved!!.state.phase); runner.close()
    }
    @Test fun destructionAfterCommitBeforeAckKeepsDurableProgressAndIgnoresLateResult() = runTest {
        val store = Store(plan(prepare = 0)); val audio = Audio(); var publications = 0
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, audio, backgroundScope, { publications++ })
        runner.start(store.prepareSnapshot(UUID.randomUUID(), Guidance(false))); runCurrent()
        store.ackGate = CompletableDeferred(); advanceTimeBy(5_000); runCurrent()
        assertEquals(1L, store.saved!!.state.counts.reps); assertEquals(0L, runner.current.counts.reps)
        runner.close(); runner.close(); val before = publications
        store.ackGate!!.complete(Unit); runCurrent()
        assertEquals(before, publications); assertEquals(1, audio.closes)
        var recovered = CoordinatorState()
        store.ackGate = null
        val next = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, { recovered = it })
        next.recover(store.saved!!); runCurrent()
        assertEquals(Phase.PAUSED, recovered.workout.phase); assertEquals(1L, recovered.workout.counts.reps)
        next.close()
    }
    @Test fun destructionBeforeCommitRecoversLastCommittedHoldWithoutCredit() = runTest {
        val store = Store(plan(prepare = 0))
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, {})
        runner.start(store.prepareSnapshot(UUID.randomUUID(), Guidance(false))); runCurrent()
        store.latency = 500; advanceTimeBy(5_000); runCurrent(); runner.close(); advanceTimeBy(500); runCurrent()
        assertEquals(0L, store.saved!!.state.counts.reps)
        store.latency = 0; var recovered = CoordinatorState()
        val next = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, { recovered = it })
        next.recover(store.saved!!); runCurrent()
        assertEquals(5_000L, recovered.workout.remainingMs); assertEquals(Phase.PAUSED, recovered.workout.phase)
        next.close()
    }
    @Test fun lateAudioAndReconciliationResultsCannotPublishAfterDisposal() = runTest {
        val store = Store(plan(prepare = 0)); val audio = Audio(); var publications = 0
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, audio, backgroundScope, { publications++ })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(false)); runner.start(p); runCurrent()
        advanceTimeBy(1_000); runCurrent()
        val callback = audio.callback!!
        store.lostAck = true; store.readFails = true; advanceTimeBy(4_000); runCurrent()
        store.readFails = false; store.readGate = CompletableDeferred()
        runner.submit(Command.RetryPersistence(p.snapshot.sessionId)); runCurrent(); runner.close()
        val before = publications
        store.readGate!!.complete(Unit); callback(Command.AnnouncementFinished(p.snapshot.sessionId, 1)); runCurrent()
        assertEquals(before, publications); assertTrue(audio.disposed)
    }
    @Test fun terminalCommitLostBeforeAckReopensSummaryWithoutCompletionAudio() = runTest {
        val single = plan(prepare = 0).let { it.copy(exercises = listOf(it.exercises.first().copy(sets = listOf(SetPlan(UUID.randomUUID(), 1)), holdSeconds = 1))) }
        val store = Store(single); val audio = Audio()
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, audio, backgroundScope, {})
        runner.start(store.prepareSnapshot(UUID.randomUUID(), Guidance(false))); runCurrent()
        store.ackGate = CompletableDeferred(); advanceTimeBy(1_000); runCurrent(); runner.close()
        assertEquals(Phase.COMPLETED, store.latestSummary()!!.state.phase)
        store.ackGate!!.complete(Unit); runCurrent()
        assertEquals(0, audio.cues.count { it.id.kind == CueKind.COMPLETE })
    }
    @Test fun everyStoredPhaseRecoversConservativelyWithoutPlayingCues() = runTest {
        val store = Store(plan()); val checkpoints = mutableListOf<SessionCheckpoint>()
        val first = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, Audio(), backgroundScope, {})
        first.start(store.prepareSnapshot(UUID.randomUUID(), Guidance(true))); runCurrent()
        repeat(1500) { store.saved?.let { if (checkpoints.none { old -> old.state.phase == it.state.phase }) checkpoints += it }; advanceTimeBy(100); runCurrent() }
        first.close()
        assertTrue(checkpoints.map { it.state.phase }.containsAll(listOf(Phase.ANNOUNCE_EXERCISE, Phase.PREPARE_EXERCISE, Phase.ANNOUNCE_SET, Phase.HOLD, Phase.REP_GAP, Phase.SET_REST, Phase.EXERCISE_REST, Phase.COMPLETED)))
        for (checkpoint in checkpoints.filterNot { it.state.phase.isTerminal }) {
            val saved = Store(plan()); saved.saved = checkpoint; val audio = Audio(); var state = CoordinatorState()
            val next = WorkoutCoordinator(Clock { testScheduler.currentTime }, saved, audio, backgroundScope, { state = it })
            next.recover(checkpoint); runCurrent()
            assertEquals(Phase.PAUSED, state.workout.phase); assertEquals(checkpoint.state.counts, state.workout.counts)
            assertTrue(audio.cues.isEmpty()); assertNull(state.workout.deadlineMs); next.close()
        }
    }

    @Test fun twoSecondObservationGapReleasesResourcesBeforePausedWriteSettles() = runTest {
        var now = 0L; val store = Store(plan(prepare = 0)); var released = 0; var state = CoordinatorState()
        val runner = WorkoutCoordinator(Clock { now }, store, Audio(), backgroundScope, { state = it }, { released++ })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(false)); runner.start(p); runCurrent()
        store.latency = 500; now = 2_001; runner.submit(Command.Tick(p.snapshot.sessionId)); runCurrent()
        assertTrue(released > 0); assertTrue(state.saving); assertEquals(0L, state.workout.counts.reps)
        advanceTimeBy(500); runCurrent(); assertEquals(Phase.PAUSED, state.workout.phase)
        runner.close()
    }
    @Test fun stopWhileCommitOutcomeIsUnknownNeverPublishesProposedCounters() = runTest {
        val store = Store(plan(prepare = 0)); var state = CoordinatorState(); val audio = Audio()
        val runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, audio, backgroundScope, { state = it })
        val p = store.prepareSnapshot(UUID.randomUUID(), Guidance(false)); runner.start(p); runCurrent()
        store.lostAck = true; store.readFails = true; advanceTimeBy(5_000); runCurrent()
        runner.submit(Command.Stop(p.snapshot.sessionId)); runCurrent()
        assertEquals(0L, state.workout.counts.reps); assertTrue(state.stalled)
        store.readFails = false; runner.submit(Command.RetryPersistence(p.snapshot.sessionId)); runCurrent()
        assertEquals(Phase.CANCELLED, state.workout.phase); assertEquals(1L, state.workout.counts.reps)
        assertEquals(state.workout.counts, store.saved!!.state.counts)
        assertEquals(0, audio.cues.count { it.id.kind == CueKind.COMPLETE }); runner.close()
    }

    @Test fun disposalWhileAudioCallbackWaitsForQueueCapacityIsHarmless() = runTest {
        val immediate = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        val store = Store(plan()); lateinit var runner: WorkoutCoordinator
        var closed = false; var blockedReply = false
        val audio = object : CuePlayer {
            override fun play(cue: CueRequest, current: () -> WorkoutState, reply: (Command) -> Unit) {
                repeat(64) { assertTrue(runner.submit(Command.SkipRest(cue.id.sessionId, -1))) }
                reply(Command.CueFinished(cue.id)); blockedReply = true
                runner.close()
            }
            override fun cancel() {}; override fun haptic() {}; override fun close() { closed = true }
        }
        try {
            runner = WorkoutCoordinator(Clock { testScheduler.currentTime }, store, audio, immediate, {})
            runner.start(store.prepareSnapshot(UUID.randomUUID(), Guidance(true))); runCurrent()
            assertTrue(blockedReply); assertTrue(closed)
        } finally { runner.close(); immediate.cancel() }
    }

}

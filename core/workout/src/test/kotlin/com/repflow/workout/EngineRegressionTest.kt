package com.repflow.workout

import com.repflow.workout.engine.*
import com.repflow.workout.model.*
import org.junit.Assert.*
import org.junit.Test

class EngineRegressionTest {
    @Test fun staleCallbackDuringPersistenceDoesNotSuppressTheNextIntroduction() {
        val h = EngineHarness(); h.start(guidance = Guidance()); val oldRevision = h.state.revision
        h.autoCommit = false
        val result = h.finishAnnouncement()
        val write = result.effects.filterIsInstance<Effect.Persist>().single()
        h.send(Command.AnnouncementFinished(h.sessionId, oldRevision))
        h.send(Command.PersistenceSucceeded(h.sessionId, write.transactionId))
        assertEquals(Phase.ANNOUNCE_SET, h.state.phase)
        assertEquals(1, h.cues.count { it.id.kind == CueKind.SET })
    }

    @Test fun slowPersistenceStillInterruptsWhenCommandsWereQueued() {
        val h = EngineHarness(); h.start(); h.to(4_900); h.autoCommit = false
        h.clock.timeMs = 5_000
        val write = h.send(Command.Tick(h.sessionId)).effects.filterIsInstance<Effect.Persist>().single()
        h.send(Command.Resume(h.sessionId)) // harmless while running; cannot hide a storage stall
        h.send(Command.AnnouncementFinished(h.sessionId, 0)) // a queued stale callback must not hide it either
        h.clock.timeMs = 10_000
        h.autoCommit = true
        h.send(Command.PersistenceSucceeded(h.sessionId, write.transactionId))
        assertEquals(Phase.PAUSED, h.state.phase)
        assertEquals(PauseReason.INTERRUPTED, h.state.pauseReason)
        assertEquals(1, h.state.counts.reps)
    }

    @Test fun progressAndCompletionAreNotPublishedUntilAtomicAcknowledgement() {
        val h = EngineHarness(); h.start(plan(listOf(1), hold = 1)); h.to(900); h.autoCommit = false
        h.clock.timeMs = 1_000
        val write = h.send(Command.Tick(h.sessionId)).effects.filterIsInstance<Effect.Persist>().single()
        assertEquals(0, h.state.counts.reps)
        assertTrue(h.effects.none { it is Effect.Completed })
        h.send(Command.PersistenceSucceeded(h.sessionId, write.transactionId + 1))
        assertEquals(0, h.state.counts.reps)
        h.send(Command.PersistenceSucceeded(h.sessionId, write.transactionId))
        assertEquals(1, h.state.counts.reps)
        repeat(3) {
            h.send(Command.PersistenceSucceeded(h.sessionId, write.transactionId))
            h.send(Command.PersistenceFailed(h.sessionId, write.transactionId))
            h.send(Command.Tick(h.sessionId)); h.send(Command.Stop(h.sessionId))
        }
        assertEquals(1, h.effects.filterIsInstance<Effect.Completed>().size)
        assertEquals(1, h.cues.count { it.id.kind == CueKind.COMPLETE })
    }

    @Test fun pauseWhileWritePendingCancelsImmediatelyAndRemainsOrdered() {
        val h = EngineHarness(); h.startVoiced(); h.to(4_900); h.autoCommit = false
        h.clock.timeMs = 5_000
        val write = h.send(Command.Tick(h.sessionId)).effects.filterIsInstance<Effect.Persist>().single()
        assertTrue(h.send(Command.Pause(h.sessionId)).effects.any { it is Effect.CancelCues })
        h.autoCommit = true; h.send(Command.PersistenceSucceeded(h.sessionId, write.transactionId))
        assertEquals(Phase.PAUSED, h.state.phase)
        assertEquals(1, h.state.counts.reps)
        assertEquals(Phase.REP_GAP, h.state.savedPhase!!.phase)
    }

    @Test fun exactInterruptNeverAwardsAnUnconfirmedHoldAtTheDeadline() {
        val h = EngineHarness(); h.start(); h.to(4_900); h.clock.timeMs = 5_000
        h.send(Command.Interrupt(h.sessionId))
        assertEquals(Phase.PAUSED, h.state.phase)
        assertEquals(0, h.state.counts.reps)
        assertEquals(5_000, h.state.remainingMs)
    }

    @Test fun audioLossPreservesObservedProgressButNeverAutoResumes() {
        val h = EngineHarness(); h.startVoiced(); h.advance(1_250)
        h.send(Command.AudioFocusLost(h.sessionId)); assertEquals(3_750, h.state.remainingMs)
        h.advance(10_000); assertEquals(Phase.PAUSED, h.state.phase)
        h.send(Command.Resume(h.sessionId)); h.advance(3_000)
        h.send(Command.AudioRouteLost(h.sessionId)); assertEquals(PauseReason.AUDIO_ROUTE, h.state.pauseReason)
        val silent = EngineHarness(); silent.start(); silent.send(Command.AudioFocusLost(silent.sessionId))
        silent.send(Command.AudioRouteLost(silent.sessionId)); assertEquals(Phase.HOLD, silent.state.phase)
    }

    @Test fun zeroRestOneSecondVoicedHoldsDoNotWaitForRepSpeech() {
        val h = EngineHarness(); h.startVoiced(plan(listOf(3), hold = 1, gap = 0), HoldSecondMode.SPOKEN)
        h.advance(3_000)
        assertEquals(CompletionCounts(3, 1, 1), h.state.counts)
        assertEquals(3, h.cues.count { it.id.kind == CueKind.REP })
        assertFalse(h.cues.any { it.id.kind == CueKind.HOLD_SECOND })
    }

    @Test fun pausedRestCannotBeSkippedAndOtherRestsSkipToCorrectDestination() {
        val plan = FixtureReader.workout()
        val h = EngineHarness(); h.start(plan); h.to(24_000)
        assertEquals(Phase.SET_REST, h.state.phase)
        h.send(Command.Pause(h.sessionId)); val revision = h.state.revision
        h.send(Command.SkipRest(h.sessionId, revision)); assertEquals(revision, h.state.revision)
        h.send(Command.Resume(h.sessionId)); h.advance(3_000)
        h.send(Command.SkipRest(h.sessionId, h.state.revision))
        assertEquals(Phase.HOLD, h.state.phase); assertEquals(1, h.state.position.set)
        h.advance(19_000); assertEquals(Phase.EXERCISE_REST, h.state.phase)
        val counts = h.state.counts
        h.send(Command.SkipRest(h.sessionId, h.state.revision))
        assertEquals(Phase.PREPARE_EXERCISE, h.state.phase)
        assertEquals(1, h.state.position.exercise); assertEquals(counts, h.state.counts)
    }

    @Test fun restAndResumeCountdownRecoveryDoNotRestoreOldDeadlines() {
        val h = EngineHarness(); h.start(); h.to(5_500)
        val recoveredRest = EngineHarness(FakeClock(4))
        recoveredRest.send(Command.Recover(h.committed.last()))
        assertEquals(2_000, recoveredRest.state.remainingMs) // replay from the last committed rest entry
        assertNull(recoveredRest.state.deadlineMs)
        h.send(Command.Pause(h.sessionId)); h.send(Command.Resume(h.sessionId)); h.advance(1_000)
        val recoveredCountdown = EngineHarness(FakeClock(900_000))
        recoveredCountdown.send(Command.Recover(h.committed.last()))
        assertEquals(Phase.REP_GAP, recoveredCountdown.state.savedPhase!!.phase)
        recoveredCountdown.send(Command.Resume(recoveredCountdown.sessionId))
        assertEquals(3_000, recoveredCountdown.state.remainingMs)
    }

    @Test fun recoveryOfCompletedSessionDoesNotReplayCompletion() {
        val h = EngineHarness(); h.start(plan(listOf(1), hold = 1)); h.advance(1_000)
        val recovered = EngineHarness(); recovered.send(Command.Recover(h.committed.last()))
        assertEquals(Phase.COMPLETED, recovered.state.phase)
        assertTrue(recovered.effects.none { it is Effect.Completed || it is Effect.PlayCue })
    }

    @Test fun corruptCheckpointCountsAndPhaseDurationsAreRejected() {
        val h = EngineHarness(); h.start()
        val checkpoint = h.committed.last()
        val invalid = listOf(
            checkpoint.copy(schemaVersion = 2),
            checkpoint.copy(state = checkpoint.state.copy(counts = CompletionCounts(2))),
            checkpoint.copy(state = checkpoint.state.copy(phaseDurationMs = 500_000)),
            checkpoint.copy(state = checkpoint.state.copy(position = Position(rep = 100))),
            checkpoint.copy(state = checkpoint.state.copy(revision = Long.MAX_VALUE)),
        )
        invalid.forEach { cp ->
            val restored = EngineHarness(); restored.send(Command.Recover(cp))
            assertEquals(Phase.IDLE, restored.state.phase)
            assertTrue(restored.effects.any { it is Effect.Rejected })
        }
    }

    @Test fun failedPauseAndFailedStopCannotPublishDurableTerminalState() {
        for (stop in listOf(false, true)) {
            val h = EngineHarness(); h.start(); h.advance(1_000); h.failNextWrite = true
            h.send(if (stop) Command.Stop(h.sessionId) else Command.Pause(h.sessionId))
            assertEquals(Phase.PAUSED, h.state.phase); assertTrue(h.state.storageError)
            assertEquals(CompletionCounts(), h.state.counts)
            assertTrue(h.effects.none { it is Effect.Cancelled })
            h.send(Command.Stop(h.sessionId)); assertEquals(Phase.CANCELLED, h.state.phase)
        }
    }

    @Test fun repeatedTicksNeverWriteCheckpointsOrDuplicateSecondCues() {
        val h = EngineHarness(); h.start()
        val writes = h.committed.size
        h.advance(1_000); val cueCount = h.cues.size
        repeat(10) { h.send(Command.Tick(h.sessionId)) }
        assertEquals(writes, h.committed.size)
        assertEquals(cueCount, h.cues.size)
    }

    @Test fun callerCollectionMutationsCannotChangeLivePlanOrRecoverySnapshot() {
        val sets = mutableListOf(SetPlan(id(10), 3))
        val exercises = mutableListOf(ExercisePlan(id(2), "  Plank  ", sets))
        val h = EngineHarness(); h.start(WorkoutPlan(id(1), exercises, 0))
        sets.clear(); exercises.clear()
        assertEquals("Plank", h.state.currentExercise!!.name)
        assertEquals(3, h.state.currentSet!!.reps)
        assertEquals(3, h.committed.last().state.currentSet!!.reps)
        val snapshot = h.state.session!!.plan
        assertThrows(UnsupportedOperationException::class.java) { (snapshot.exercises as MutableList).clear() }
    }

    @Test fun validationIncludesIdentityUnicodeLimitsAndExactFourHourBoundary() {
        val base = plan(listOf(24), hold = 600, gap = 0)
        assertEquals(14_400, PlanValidator.validate(base).totals!!.timedSeconds)
        assertFalse(PlanValidator.validate(base.copy(prepareSeconds = 1)).isValid)
        val exercise = base.exercises.single()
        assertFalse(PlanValidator.validate(base.copy(exercises = List(51) { exercise })).isValid)
        assertFalse(PlanValidator.validate(base.copy(exercises = listOf(exercise, exercise))).isValid)
        assertFalse(PlanValidator.validate(base.copy(exercises = listOf(exercise.copy(sets = listOf(SetPlan(id(4), 1), SetPlan(id(4), 1)))))).isValid)
        assertTrue(PlanValidator.validate(plan().copy(exercises = listOf(exercise.copy(name = "😀".repeat(60), sets = listOf(SetPlan(id(4), 1)))))).isValid)
        assertFalse(PlanValidator.validate(base.copy(exercises = listOf(exercise.copy(name = "x".repeat(61))))).isValid)
        val duplicateName = plan().let { p -> p.copy(exercises = listOf(p.exercises.single(), p.exercises.single().copy(id = id(5), sets = listOf(SetPlan(id(6), 1))))) }
        assertTrue(PlanValidator.validate(duplicateName).isValid)
    }

    @Test fun everyGeneratedCheckpointRecoversWithoutReplayingHistoricalWork() {
        val h = EngineHarness(); h.start(FixtureReader.workout()); h.to(109_000)
        h.committed.forEach { checkpoint ->
            val recovered = EngineHarness(FakeClock(7))
            recovered.send(Command.Recover(checkpoint))
            assertFalse(checkpoint.state.toString(), recovered.effects.any { it is Effect.Rejected })
            assertEquals(checkpoint.state.counts, recovered.state.counts)
            assertEquals(if (checkpoint.state.phase.isTerminal) Phase.COMPLETED else Phase.PAUSED, recovered.state.phase)
            assertNull(recovered.state.deadlineMs)
            assertTrue(recovered.effects.none { it is Effect.Completed || it is Effect.PlayCue })
        }
    }

    @Test fun contradictoryPausedCheckpointsAreRejectedBeforeResume() {
        val h = EngineHarness(); h.start(); h.advance(1_000); h.send(Command.Pause(h.sessionId))
        val checkpoint = h.committed.last()
        val invalid = listOf(
            checkpoint.copy(state = checkpoint.state.copy(remainingMs = 1)),
            checkpoint.copy(state = checkpoint.state.copy(deliberatelyPaused = false)),
            checkpoint.copy(state = checkpoint.state.copy(pausedElapsedMs = Long.MAX_VALUE)),
        )
        invalid.forEach { cp ->
            val recovered = EngineHarness(); recovered.send(Command.Recover(cp))
            assertEquals(Phase.IDLE, recovered.state.phase)
            assertTrue(recovered.effects.any { it is Effect.Rejected })
        }
    }
}

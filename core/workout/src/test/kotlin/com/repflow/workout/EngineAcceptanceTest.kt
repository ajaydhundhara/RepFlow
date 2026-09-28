package com.repflow.workout

import com.repflow.workout.engine.*
import com.repflow.workout.model.*
import org.junit.Assert.*
import org.junit.Test

class EngineAcceptanceTest {
    @Test fun E01_threeHoldsHaveExactBoundariesAndNoFinalGap() {
        val h = EngineHarness(); h.start(); h.to(19_000)
        assertEquals(listOf(5_000L, 12_000L, 19_000L), h.transitions.filter { it.phase == Phase.HOLD }.map { it.deadlineMs })
        assertEquals(listOf(0L, 1L, 2L), h.transitions.filter { it.phase == Phase.HOLD }.map { it.counts.reps })
        assertEquals(listOf(1L, 2L), h.transitions.filter { it.phase == Phase.REP_GAP }.map { it.counts.reps })
        assertEquals(CompletionCounts(3, 1, 1), h.state.counts)
        assertEquals(Phase.COMPLETED, h.state.phase)
    }

    @Test fun E02_E03_E04_referenceFixturesCoverSetBoundariesPreparationAndUnequalReps() {
        val cases = FixtureReader.document("expected-results.json").objects("referenceCases")
        for (case in cases) {
            val reps = (case["reps"] as List<*>).map { (it as Long).toInt() }
            val plan = plan(reps, case.number("hold"), case.number("gap"), case.number("setRest"), case.number("prepare"))
            val expected = case.number("seconds")
            val h = EngineHarness(); h.start(plan)
            assertEquals(case["id"].toString(), expected, PlanValidator.validate(plan).totals!!.timedSeconds)
            h.to(expected * 1_000 - 1)
            assertFalse(h.state.phase.isTerminal)
            h.advance(1)
            assertEquals(Phase.COMPLETED, h.state.phase)
            assertEquals(CompletionCounts(reps.sum().toLong(), reps.size, 1), h.state.counts)
            val setRests = h.transitions.filter { it.phase == Phase.SET_REST }
            assertEquals(reps.size - 1, setRests.size)
            setRests.forEachIndexed { i, s ->
                assertEquals(reps.take(i + 1).sum().toLong(), s.counts.reps)
                assertEquals(i + 1, s.counts.sets)
                assertEquals(0, s.counts.exercises)
            }
        }
    }

    @Test fun E05_suppliedTwoExerciseFixtureCompletesTenRepsIn109TimedSeconds() {
        val plan = FixtureReader.workout()
        val expected = FixtureReader.document("expected-results.json")
        val h = EngineHarness(); h.start(plan)
        assertEquals(expected.number("expectedTimedSecondsExcludingAnnouncementsAndPauses"), PlanValidator.validate(plan).totals!!.timedSeconds)
        h.to(109_000)
        assertEquals(Phase.COMPLETED, h.state.phase)
        assertEquals(expected.number("expectedGuidedReps"), h.state.counts.reps)
        assertEquals(expected.number("expectedSets").toInt(), h.state.counts.sets)
        assertEquals(expected.number("expectedExercises").toInt(), h.state.counts.exercises)
        val rests = h.transitions.filter { it.phase == Phase.EXERCISE_REST }
        assertEquals(1, rests.size)
        assertEquals(20_000, rests.single().phaseDurationMs)
        assertEquals(CompletionCounts(6, 2, 1), rests.single().counts)
        assertEquals(109_000, h.state.activeElapsedMs)
    }

    @Test fun E06_E07_singleRepSingleSetIgnoresAllTrailingRests() {
        val h = EngineHarness(); h.start(plan(listOf(1), hold = 1, gap = 300, rest = 600))
        h.to(1_000)
        assertEquals(CompletionCounts(1, 1, 1), h.state.counts)
        assertFalse(h.transitions.any { it.phase.isRest })
        assertEquals(1, h.effects.filterIsInstance<Effect.Completed>().size)
        assertEquals(1, h.cues.count { it.id.kind == CueKind.BOUNDARY })
    }

    @Test fun E08_zeroDurationsAcrossAllRestTypesTerminateWithoutExtraSeconds() {
        val first = plan(listOf(2, 1), hold = 1, gap = 0, rest = 0).exercises.single().copy(restAfterSeconds = 0)
        val second = first.copy(id = id(3), sets = listOf(SetPlan(id(103), 1)))
        val h = EngineHarness(); h.start(WorkoutPlan(id(1), listOf(first, second), 0)); h.to(4_000)
        assertEquals(CompletionCounts(4, 3, 2), h.state.counts)
        assertEquals(Phase.COMPLETED, h.state.phase)
        assertFalse(h.cues.any { it.number == 0 })
        assertFalse(h.cues.any { it.id.kind == CueKind.REST_SECOND || it.id.kind == CueKind.PREPARE_SECOND })
        assertTrue(h.transitions.size < 30)
    }

    @Test fun E09_deliberatePauseKeepsExactHoldRemainderAcrossLongPause() {
        val h = EngineHarness(); h.start(); h.to(2_000); h.send(Command.Pause(h.sessionId))
        assertEquals(3_000, h.state.remainingMs)
        h.advance(60_000); assertEquals(0, h.state.counts.reps)
        h.send(Command.Resume(h.sessionId)); assertEquals(Phase.RESUME_COUNTDOWN, h.state.phase)
        h.advance(3_000); assertEquals(Phase.HOLD, h.state.phase); assertEquals(3_000, h.state.remainingMs)
        h.advance(2_999); assertEquals(0, h.state.counts.reps)
        h.advance(1); assertEquals(1, h.state.counts.reps)
        assertEquals(60_000, h.state.pausedElapsedMs)
    }

    @Test fun E10_pausedAnnouncementRestartsOnceWithNewRevision() {
        val h = EngineHarness(); h.start(guidance = Guidance())
        val old = h.state.revision
        h.advance(500); h.send(Command.Pause(h.sessionId)); h.send(Command.Resume(h.sessionId)); h.advance(3_000)
        assertEquals(Phase.ANNOUNCE_EXERCISE, h.state.phase)
        assertEquals(8_000, h.state.remainingMs)
        assertEquals(2, h.cues.count { it.id.kind == CueKind.EXERCISE })
        h.send(Command.AnnouncementFinished(h.sessionId, old))
        assertEquals(Phase.ANNOUNCE_EXERCISE, h.state.phase)
        h.finishAnnouncement(); assertEquals(Phase.ANNOUNCE_SET, h.state.phase)
    }

    @Test fun E11_pauseDuringResumeDoesNotNestCountdowns() {
        val h = EngineHarness(); h.start(); h.advance(1_250); h.send(Command.Pause(h.sessionId))
        h.send(Command.Resume(h.sessionId)); h.advance(1_500); h.send(Command.Pause(h.sessionId))
        assertEquals(Phase.HOLD, h.state.savedPhase!!.phase)
        assertEquals(3_750, h.state.remainingMs)
        h.send(Command.Resume(h.sessionId)); assertEquals(3_000, h.state.remainingMs)
        h.advance(3_000); assertEquals(3_750, h.state.remainingMs)
    }

    @Test fun E12_skipRepGapStartsNextHoldWithoutExtraRep() {
        val h = EngineHarness(); h.start(); h.to(5_000)
        h.send(Command.SkipRest(h.sessionId, h.state.revision))
        assertEquals(Phase.HOLD, h.state.phase); assertEquals(1, h.state.position.rep)
        assertEquals(1, h.state.counts.reps); assertEquals(5_000, h.state.remainingMs)
    }

    @Test fun E13_staleSkipCannotSkipNewerRestOrHoldAndDeadlineSkipIsHarmless() {
        val h = EngineHarness(); h.start(); h.to(5_000)
        val old = h.state.revision
        h.to(12_000); val current = h.state.revision
        h.send(Command.SkipRest(h.sessionId, old)); assertEquals(current, h.state.revision)
        h.to(13_900); h.clock.timeMs = 14_000
        h.send(Command.SkipRest(h.sessionId, current))
        assertEquals(Phase.HOLD, h.state.phase); assertEquals(2, h.state.counts.reps)
        assertEquals(5_000, h.state.remainingMs)
    }

    @Test fun E14_duplicateStartResumeAndStaleSessionsDoNotCreateAnotherRunner() {
        val h = EngineHarness(); h.start(); val rev = h.state.revision
        h.start(); h.send(Command.Start(SessionSnapshot(id(998), plan())))
        h.send(Command.Stop(id(998))); h.send(Command.Resume(h.sessionId))
        assertEquals(rev, h.state.revision)
        assertEquals(1, h.transitions.count { it.phase == Phase.HOLD })
        h.send(Command.Pause(h.sessionId)); h.send(Command.Resume(h.sessionId))
        h.advance(1_000); h.send(Command.Resume(h.sessionId)); assertEquals(2_000, h.state.remainingMs)
    }

    @Test fun E15_pauseAndTickAtExactHoldBoundaryCommitOnceInEitherOrder() {
        for (tickFirst in listOf(true, false)) {
            val h = EngineHarness(); h.start(); h.to(4_900); h.clock.timeMs = 5_000
            if (tickFirst) h.send(Command.Tick(h.sessionId))
            h.send(Command.Pause(h.sessionId)); h.send(Command.Tick(h.sessionId))
            assertEquals(Phase.PAUSED, h.state.phase)
            assertEquals(1, h.state.counts.reps)
            assertEquals(Phase.REP_GAP, h.state.savedPhase!!.phase)
            assertEquals(2_000, h.state.remainingMs)
        }
    }

    @Test fun E16_wallClockAndTimezoneDoNotAffectMonotonicProgress() {
        val h = EngineHarness(); h.start(); h.advance(1_000)
        h.clock.wallTimeMs = Long.MAX_VALUE; assertEquals(4_000, h.state.remainingMs)
        h.clock.wallTimeMs = Long.MIN_VALUE; h.advance(4_000)
        assertEquals(1, h.state.counts.reps)
    }

    @Test fun E17_smallLateWakeupsDoNotDriftOrReplayOldSecondCues() {
        val h = EngineHarness(); h.start(); h.to(4_000)
        h.clock.timeMs = 5_200; h.send(Command.Tick(h.sessionId))
        assertEquals(7_000L, h.state.deadlineMs)
        h.to(6_900); h.clock.timeMs = 7_150; h.send(Command.Tick(h.sessionId))
        assertEquals(12_000L, h.state.deadlineMs)
        val before = h.cues.size
        h.clock.timeMs = 8_400; h.send(Command.Tick(h.sessionId))
        assertEquals(before, h.cues.size) // second 4 is 400 ms late, never queued
        h.to(9_000); assertEquals(3, h.cues.last().number)
    }

    @Test fun E18_unexpectedGapPausesBeforeAwardingUnobservedReps() {
        val h = EngineHarness(); h.start(plan(listOf(10), hold = 1, gap = 0)); h.to(1_000)
        h.clock.timeMs = 10_000; h.send(Command.Tick(h.sessionId))
        assertEquals(Phase.PAUSED, h.state.phase); assertEquals(PauseReason.INTERRUPTED, h.state.pauseReason)
        assertEquals(1, h.state.counts.reps); assertEquals(1_000, h.state.remainingMs)
        h.send(Command.Resume(h.sessionId)); h.advance(3_999); assertEquals(1, h.state.counts.reps)
        h.advance(1); assertEquals(2, h.state.counts.reps)
    }

    @Test fun E19_hungIntroductionsTimeoutAtEightAndFourSeconds() {
        val h = EngineHarness(); h.start(guidance = Guidance())
        h.to(7_999); assertEquals(Phase.ANNOUNCE_EXERCISE, h.state.phase)
        h.advance(1); assertEquals(Phase.ANNOUNCE_SET, h.state.phase)
        h.advance(4_000); assertEquals(Phase.HOLD, h.state.phase)
        assertEquals(2, h.effects.filterIsInstance<Effect.Warning>().size)
        assertTrue(h.effects.any { it is Effect.CancelCues })
        h.advance(5_000); assertEquals(1, h.state.counts.reps)
    }

    @Test fun E20_lateCallbacksCannotAdvanceANewerPhase() {
        val h = EngineHarness(); h.start(guidance = Guidance()); val old = h.state.revision
        h.finishAnnouncement(); val setRevision = h.state.revision
        h.send(Command.AnnouncementFinished(h.sessionId, old)); h.send(Command.AnnouncementFailed(h.sessionId, old))
        assertEquals(setRevision, h.state.revision)
        h.finishAnnouncement(); h.send(Command.AnnouncementFinished(h.sessionId, setRevision))
        assertEquals(Phase.HOLD, h.state.phase); assertEquals(0, h.state.counts.reps)
    }

    @Test fun E21_stopThenLateCallbacksCannotResurrectAudioOrState() {
        val h = EngineHarness(); h.startVoiced(); val old = h.cues.last().id
        h.send(Command.Stop(h.sessionId)); val count = h.cues.size
        h.advance(50_000); h.send(Command.CueFinished(old)); h.finishAnnouncement(); h.send(Command.Resume(h.sessionId))
        assertEquals(Phase.CANCELLED, h.state.phase)
        assertEquals(count, h.cues.size)
        assertEquals(1, h.effects.filterIsInstance<Effect.Cancelled>().size)
        assertTrue(h.effects.none { it is Effect.Completed })
    }

    @Test fun E22_slowSpeechDropsLowerPrioritySecondsWithoutChangingHoldOrGap() {
        val h = EngineHarness(); h.startVoiced(mode = HoldSecondMode.SPOKEN)
        val rep = h.cues.last { it.id.kind == CueKind.REP }.id
        h.advance(2_000)
        assertFalse(h.cues.any { it.id.kind == CueKind.HOLD_SECOND })
        h.send(Command.CueFinished(rep)); h.advance(1_000)
        val second = h.cues.last(); assertEquals(2, second.number)
        h.advance(1_000); assertEquals(second, h.cues.last()) // slow "two" blocks "one"
        h.advance(1_000); assertEquals(Phase.REP_GAP, h.state.phase)
        h.advance(2_000); assertEquals(Phase.HOLD, h.state.phase); assertEquals(12_000L, h.state.deadlineMs)
    }

    @Test fun E23_interruptedRunningCheckpointRestartsOnlyUnconfirmedHold() {
        val h = EngineHarness(); h.start(); h.to(9_000)
        val checkpoint = h.committed.last()
        val restored = EngineHarness(FakeClock(900_000))
        restored.send(Command.Recover(checkpoint))
        assertEquals(Phase.PAUSED, restored.state.phase); assertNull(restored.state.deadlineMs)
        assertEquals(1, restored.state.counts.reps); assertEquals(5_000, restored.state.remainingMs)
        restored.send(Command.Resume(restored.sessionId)); restored.advance(7_999)
        assertEquals(1, restored.state.counts.reps)
        restored.advance(1); assertEquals(2, restored.state.counts.reps)
    }

    @Test fun E24_deliberatelyPausedCheckpointPreservesPartialHoldAfterProcessChange() {
        val h = EngineHarness(); h.start(); h.advance(2_125); h.send(Command.Pause(h.sessionId))
        val restored = EngineHarness(FakeClock(123))
        restored.send(Command.Recover(h.committed.last()))
        assertEquals(2_875, restored.state.remainingMs)
        restored.send(Command.Resume(restored.sessionId)); restored.advance(5_874)
        assertEquals(0, restored.state.counts.reps)
        restored.advance(1); assertEquals(1, restored.state.counts.reps)
    }

    @Test fun E25_invalidOversizedAndOverflowingPlansNeverStart() {
        val invalid = listOf(
            plan().copy(exercises = emptyList()), plan().copy(prepareSeconds = -1),
            plan(listOf(0)), plan(listOf(201)), plan(List(21) { 1 }),
            plan(hold = 0), plan(hold = Long.MAX_VALUE), plan(gap = -1), plan(gap = 301),
            plan(rest = 601), plan(prepare = 31), plan(List(20) { 200 }, hold = 600),
            plan().let { it.copy(exercises = listOf(it.exercises.single().copy(name = " "))) },
        )
        invalid.forEach { p ->
            val h = EngineHarness(); h.start(p)
            assertEquals(Phase.IDLE, h.state.phase)
            assertTrue(h.effects.any { it is Effect.Rejected })
            assertTrue(h.committed.isEmpty())
        }
    }

    @Test fun E26_failedCompletionTransactionPausesWithoutUncommittedCountsOrCompleteEffect() {
        val h = EngineHarness(); h.start(plan(listOf(1), hold = 1)); h.to(900)
        h.failNextWrite = true; h.to(1_000)
        assertEquals(Phase.PAUSED, h.state.phase); assertTrue(h.state.storageError)
        assertEquals(CompletionCounts(), h.state.counts)
        assertTrue(h.effects.none { it is Effect.Completed })
        h.send(Command.Resume(h.sessionId)); assertEquals(Phase.PAUSED, h.state.phase)
        h.advance(20_000); assertEquals(CompletionCounts(), h.state.counts)
        h.send(Command.RetryPersistence(h.sessionId)); assertFalse(h.state.storageError)
        h.send(Command.Resume(h.sessionId)); h.advance(4_000)
        assertEquals(CompletionCounts(1, 1, 1), h.state.counts)
        assertEquals(1, h.effects.filterIsInstance<Effect.Completed>().size)
        assertEquals(h.state.counts, h.committed.last().state.counts)
    }
}

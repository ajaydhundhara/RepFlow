package com.repflow.app

import com.repflow.app.platform.workout.*
import com.repflow.app.data.repository.*
import com.repflow.workout.model.*
import com.repflow.workout.engine.Command
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class OwnershipTest {
    private class Store : SessionRepository {
        var saved: SessionCheckpoint? = null
        override suspend fun prepareSnapshot(sessionId: UUID, guidance: Guidance): PreparedSession = error("not needed")
        override suspend fun commit(checkpoints: List<SessionCheckpoint>, expectedPreviousRevision: Long?, prepared: PreparedSession?): CommitResult = error("not needed")
        override suspend fun recoverable() = saved
        override suspend fun latestSummary(): SessionCheckpoint? = null
    }
    private fun state(phase: Phase) = WorkoutState(session = SessionSnapshot(UUID.randomUUID(), WorkoutPlan(UUID.randomUUID(), emptyList())), phase = phase)
    @Test fun disposedGenerationNeverReactivates() {
        val first = Ownership(); assertTrue(first.activate()); first.suspend()
        assertEquals(OwnershipStage.SUSPENDING, first.stage); assertFalse(first.activate())
        first.dispose(); first.dispose(); first.suspend()
        assertFalse(first.acceptsResults); assertFalse(first.activate())
        assertNotEquals(first.generation, Ownership().generation)
    }
    @Test fun launchFailureClearsStartingAndAllowsExplicitRetry() = runTest {
        var launches = 0
        val facade = AndroidWorkoutController(Store(), { launches++; error("platform rejected") }, { NotificationStatus.AVAILABLE }, backgroundScope)
        runCurrent(); facade.start()
        assertEquals(Journey.IDLE, facade.state.value.journey); assertNotNull(facade.state.value.message)
        facade.start(); assertEquals(2, launches)
    }
    @Test fun cancelBeforeServiceAttachmentInvalidatesLaunchGeneration() = runTest {
        val launches = mutableListOf<ServiceRequest>()
        val facade = AndroidWorkoutController(Store(), { launches += it }, { NotificationStatus.AVAILABLE }, backgroundScope)
        runCurrent(); facade.start(); facade.start()
        assertEquals(1, launches.size)
        val old = launches.single(); facade.stop()
        assertFalse(facade.requested(old.session, old.generation))
        facade.start(); assertEquals(2, launches.size)
        assertTrue(facade.requested(launches.last().session, launches.last().generation))
    }
    @Test fun resumeWaitsForDestructionAndOldCallbacksCannotOverwriteNewOwner() = runTest {
        val launches = mutableListOf<ServiceRequest>()
        val facade = AndroidWorkoutController(Store(), { launches += it }, { NotificationStatus.AVAILABLE }, backgroundScope)
        runCurrent()
        val old = Ownership(); assertTrue(facade.attach(old) { true }); old.activate()
        facade.publish(old, CoordinatorState(state(Phase.PAUSED))); old.suspend()
        facade.resume(); assertTrue(launches.isEmpty()); assertEquals(Journey.STARTING, facade.state.value.journey)
        facade.publish(old, CoordinatorState(state(Phase.CANCELLED)))
        facade.failed(old, "stale failure"); assertEquals(Journey.STARTING, facade.state.value.journey)
        old.dispose(); facade.detach(old); assertEquals(1, launches.size)
        val next = Ownership(); assertTrue(facade.attach(next) { true }); next.activate()
        facade.publish(next, CoordinatorState(state(Phase.HOLD)))
        facade.audioUnavailable(old, "late init"); facade.detach(old); facade.publish(old, CoordinatorState())
        assertEquals(Journey.RUNNING, facade.state.value.journey); assertTrue(facade.state.value.serviceAttached)
        assertFalse(facade.attach(Ownership()) { true })
    }
    @Test fun unexpectedStartupDestructionDoesNotLeaveFacadeStarting() = runTest {
        val facade = AndroidWorkoutController(Store(), {}, { NotificationStatus.AVAILABLE }, backgroundScope)
        runCurrent(); facade.start()
        val owner = Ownership(); facade.attach(owner) { true }; owner.dispose(); facade.detach(owner); runCurrent()
        assertEquals(Journey.IDLE, facade.state.value.journey)
    }
    @Test fun notificationStatusRefreshesEvenWhenServiceIsLive() = runTest {
        var notification = NotificationStatus.AVAILABLE
        val facade = AndroidWorkoutController(Store(), {}, { notification }, backgroundScope)
        runCurrent(); facade.attach(Ownership()) { true }
        NotificationStatus.entries.forEach { status -> notification = status; facade.refresh(); assertEquals(status, facade.notificationStatus.value) }
    }
    @Test fun stopDuringInitialWriteIsDeliveredWhileCountersAreUnpublished() = runTest {
        val commands = mutableListOf<Command>(); val launches = mutableListOf<ServiceRequest>()
        val facade = AndroidWorkoutController(Store(), { launches += it }, { NotificationStatus.AVAILABLE }, backgroundScope)
        runCurrent(); facade.start()
        val owner = Ownership(); facade.attach(owner) { commands += it; true }
        facade.publish(owner, CoordinatorState(saving = true)); facade.stop()
        assertEquals(Command.Stop(launches.single().session), commands.single())
    }
}

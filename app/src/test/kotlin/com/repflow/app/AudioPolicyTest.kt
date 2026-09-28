package com.repflow.app

import com.repflow.app.platform.audio.*
import com.repflow.workout.engine.*
import com.repflow.workout.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class AudioPolicyTest {
    @Test fun voiceSelectionNeverUsesNetworkAndHonorsInstalledPreference() {
        val list = listOf(VoiceCandidate("network", "en", true), VoiceCandidate("english", "en", false), VoiceCandidate("hindi", "hi", false))
        assertEquals("hindi", selectOfflineVoice(list, "hindi", "en"))
        assertEquals("english", selectOfflineVoice(list, "network", "en"))
        assertNull(selectOfflineVoice(list, null, "fr"))
        assertNull(selectOfflineVoice(emptyList(), null, "en"))
    }
    @Test fun initializationFailureAndMissingCallbackAreBoundedToEightSeconds() = runTest {
        assertFalse(awaitVoiceReady(CompletableDeferred(false)))
        assertTrue(awaitVoiceReady(CompletableDeferred(true)))
        val waiting = async { awaitVoiceReady(CompletableDeferred()) }
        advanceTimeBy(7_999); runCurrent(); assertFalse(waiting.isCompleted)
        advanceTimeBy(1); runCurrent(); assertFalse(waiting.await())
        assertEquals(8_000L, testScheduler.currentTime)
    }
    @Test fun cueIdentityExpiryAndRevisionAreCheckedAtActualPlaybackTime() {
        val id = UUID.randomUUID(); val state = WorkoutState(session = SessionSnapshot(id, WorkoutPlan(UUID.randomUUID(), emptyList())), revision = 5)
        val cue = CueRequest(CueId(id, 5, CueKind.HOLD_SECOND, 3), 1_000, 1_250, true, 0, number = 3)
        val gate = CueGate()
        assertFalse(gate.accept(cue, state, 999))
        assertFalse(gate.accept(cue, state.copy(revision = 6), 1_000))
        assertFalse(gate.accept(cue.copy(id = cue.id.copy(sessionId = UUID.randomUUID())), state, 1_000))
        assertFalse(gate.accept(cue, state, 1_251))
        assertTrue(gate.accept(cue, state, 1_250))
        assertFalse(gate.accept(cue, state, 1_250))
        assertTrue(gate.accept(cue.copy(id = cue.id.copy(revision = 6)), state.copy(revision = 6), 1_250))
    }
}

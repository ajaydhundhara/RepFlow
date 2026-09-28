package com.repflow.app

import android.app.*
import android.content.*
import android.content.pm.ActivityInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.repflow.app.data.preferences.*
import com.repflow.app.data.repository.*
import com.repflow.app.platform.audio.*
import com.repflow.workout.engine.*
import com.repflow.app.platform.service.WorkoutService
import com.repflow.app.platform.workout.*
import com.repflow.workout.model.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.util.UUID

class PlayerUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val container get() = (context.applicationContext as RepFlowApplication).container
    private fun shell(command: String): String = instrumentation.uiAutomation.executeShellCommand(command).let { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { stream -> stream.readBytes().decodeToString() } }
    @Before fun setup() {
        shell("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        shell("appops set --uid ${context.packageName} POST_NOTIFICATION allow")
        shell("settings put system font_scale 1.0")
        runBlocking(Dispatchers.IO) {
            container.database.clearAllTables(); container.routines.load()
            container.preferences.setAppearance(Appearance.LIGHT)
            container.preferences.setPlayback(UserPreferences(voiceEnabled = false))
        }
        instrumentation.runOnMainSync { container.workouts.refresh() }
        compose.activityRule.scenario.recreate()
        waitFor { !container.workouts.state.value.active && container.workouts.state.value.journey != Journey.LOADING }
    }
    @After fun cleanup() {
        instrumentation.runOnMainSync { container.workouts.stop(); container.preview.cancel() }
        waitFor { !container.workouts.state.value.serviceAttached }
        runBlocking(Dispatchers.IO) { container.database.clearAllTables(); container.routines.load(); container.preferences.setPlayback(UserPreferences()); container.preferences.setAppearance(Appearance.SYSTEM) }
        instrumentation.runOnMainSync { container.workouts.refresh() }
        shell("settings put system font_scale 1.0")
        shell("appops set --uid ${context.packageName} POST_NOTIFICATION allow")
    }
    private fun waitFor(timeout: Long = 12_000, predicate: () -> Boolean) = compose.waitUntil(timeout, predicate)
    private fun phase(phase: Phase, timeout: Long = 15_000) = waitFor(timeout) { container.workouts.state.value.workout?.phase == phase && !container.workouts.state.value.saving }
    private fun capture(name: String) {
        compose.waitForIdle()
        instrumentation.uiAutomation.waitForIdle(300, 3_000)
        shell("screencap -p /sdcard/Download/repflow-m3-$name.png")
    }
    private fun populate(plan: WorkoutPlan) = runBlocking {
        container.routines.preparation(plan.prepareSeconds, container.routines.load().revision)
        plan.exercises.forEach { container.routines.saveExercise(it, EditorMetadata(it.sets.map { s -> s.reps }.distinct().size == 1, it.sets.first().reps), container.routines.load().revision) }
    }
    private fun start() {
        val button = compose.onNodeWithText("Start workout")
        if (runCatching { button.assertIsDisplayed() }.isFailure) button.performScrollTo()
        button.performClick()
    }
    private fun shortPlan(hold: Long = 3, reps: Int = 1) = WorkoutPlan(UUID.randomUUID(), listOf(ExercisePlan(UUID.randomUUID(), "测试 — Long exercise name for accessible guidance", listOf(SetPlan(UUID.randomUUID(), reps)), hold, 2, 0, 0)), 0)
    @Test fun fixtureRunsEndToEndWithActualServiceRoomAndTenReps() {
        populate(fixture()); start(); phase(Phase.PREPARE_EXERCISE); capture("preparation-light")
        phase(Phase.HOLD); compose.onNodeWithTag("phaseLabel").assertTextEquals("Hold"); capture("hold-light")
        val session = container.workouts.state.value.workout!!.session!!.sessionId
        compose.activityRule.scenario.recreate(); assertEquals(session, container.workouts.state.value.workout!!.session!!.sessionId)
        phase(Phase.REP_GAP); capture("rep-gap-light")
        phase(Phase.SET_REST, 30_000); capture("set-rest-light")
        phase(Phase.EXERCISE_REST, 60_000); capture("exercise-rest-light")
        phase(Phase.COMPLETED, 45_000)
        compose.onNodeWithTag("summaryReps").assertTextEquals("10 / 10 guided reps")
        capture("complete-light")
        val summary = runBlocking { container.sessions.latestSummary() }!!
        assertEquals(CompletionCounts(10, 3, 2), summary.state.counts)
        assertEquals(109L, PlanValidator.validate(summary.state.session!!.plan).totals!!.timedSeconds)
        waitFor { !container.workouts.state.value.serviceAttached }
    }
    @Test fun U07_U08_U09_pauseRotateResumeCancelDialogAndEndPersistPartialSummary() {
        populate(shortPlan(hold = 20, reps = 2)); start(); phase(Phase.HOLD)
        val session = container.workouts.state.value.workout!!.session!!.sessionId
        compose.onNodeWithText("End workout").performClick()
        waitFor { container.workouts.state.value.journey == Journey.PAUSED && !container.workouts.state.value.serviceAttached }
        compose.onNodeWithText("Keep paused").performClick()
        val before = container.workouts.state.value.workout!!.remainingMs
        capture("paused-light")
        compose.activityRule.scenario.recreate()
        assertEquals(session, container.workouts.state.value.workout!!.session!!.sessionId)
        assertEquals(before, container.workouts.state.value.workout!!.remainingMs)
        val routine = runBlocking { container.routines.load() }
        assertTrue(routine.activeSession)
        compose.onNodeWithText("Resume").performClick(); phase(Phase.RESUME_COUNTDOWN); phase(Phase.HOLD)
        assertTrue(container.workouts.state.value.workout!!.remainingMs <= before)
        compose.onNodeWithText("End workout").performClick()
        waitFor { container.workouts.state.value.journey == Journey.PAUSED && !container.workouts.state.value.serviceAttached }
        compose.onNodeWithText("End now").performClick(); phase(Phase.CANCELLED)
        compose.onNodeWithTag("summaryTitle").assertTextEquals("Ended early"); capture("ended-early-light")
        assertEquals(0L, runBlocking { container.sessions.latestSummary() }!!.state.counts.reps)
    }
    @Test fun notificationPauseStopAndStaleActionCannotStopNewSession() {
        populate(shortPlan(hold = 20)); start(); phase(Phase.HOLD)
        val manager = context.getSystemService(NotificationManager::class.java)
        waitFor { manager.activeNotifications.any { it.id == WorkoutService.NOTICE && it.notification.actions?.any { action -> action.title.toString() == "Pause" } == true } }
        val notification = manager.activeNotifications.single { it.id == WorkoutService.NOTICE }.notification
        val sessionBeforeOpen = container.workouts.state.value.workout!!.session!!.sessionId
        val launchedActivity = compose.activity
        val launchIntent = Intent(launchedActivity.intent)
        try {
            notification.contentIntent.send(); compose.waitForIdle()
            assertEquals(sessionBeforeOpen, container.workouts.state.value.workout!!.session!!.sessionId)
        } finally {
            // ActivityScenario matches its launch intent when tracking teardown. The notification
            // deliberately replaces that intent; restore only test bookkeeping after delivery.
            instrumentation.runOnMainSync { launchedActivity.intent = launchIntent }
        }
        val staleStop = notification.actions.single { it.title.toString() == "Stop" }.actionIntent
        notification.actions.single { it.title.toString() == "Pause" }.actionIntent.send()
        waitFor { container.workouts.state.value.journey == Journey.PAUSED && !container.workouts.state.value.serviceAttached }
        assertFalse(context.getSystemService(ActivityManager::class.java).getRunningServices(50).any { it.service.className == WorkoutService::class.java.name })
        compose.onNodeWithText("Resume").performClick(); phase(Phase.HOLD)
        staleStop.send(); phase(Phase.CANCELLED); waitFor { !container.workouts.state.value.serviceAttached }
        compose.onNodeWithText("Repeat workout").performScrollTo().performClick(); phase(Phase.HOLD)
        val next = container.workouts.state.value.workout!!.session!!.sessionId
        staleStop.send(); compose.waitForIdle()
        assertEquals(next, container.workouts.state.value.workout!!.session!!.sessionId)
        assertEquals(Phase.HOLD, container.workouts.state.value.workout!!.phase)
    }
    @Test fun largeDarkLandscapeStillExposesPauseAndRecovery() {
        populate(shortPlan(hold = 20))
        runBlocking { container.preferences.setAppearance(Appearance.DARK) }
        shell("settings put system font_scale 2.0")
        compose.activityRule.scenario.recreate(); start(); phase(Phase.HOLD)
        compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        compose.onNodeWithTag("remainingSeconds").performScrollTo()
        compose.onNodeWithTag("pauseResume").assertIsDisplayed(); capture("hold-dark-large-landscape")
        compose.onNodeWithTag("pauseResume").performClick()
        waitFor { container.workouts.state.value.journey == Journey.PAUSED && !container.workouts.state.value.serviceAttached }
        // Model app reopening with no service; it must discover durable recovery, not start a runner.
        instrumentation.runOnMainSync { container.workouts.refresh() }
        waitFor { container.workouts.state.value.journey == Journey.RECOVERING }
        compose.onNodeWithTag("remainingSeconds").performScrollTo()
        capture("recovery-dark-large-landscape")
        compose.onNodeWithTag("pauseResume").assertIsDisplayed().performClick(); phase(Phase.HOLD)
        assertFalse(container.workouts.state.value.workout!!.storageError)
        compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    @Test fun unavailableVoiceOffersFallbackBeforeAnyRepStarts() {
        populate(shortPlan(hold = 20))
        runBlocking { container.preferences.setPlayback(UserPreferences(voiceEnabled = true)) }
        val original = container.audioFactory
        var closed = 0
        container.audioFactory = AudioFactory { _, _, _, _, _, completed -> object : PreparedCuePlayer {
            override suspend fun prepare(voice: Boolean, preferred: String?, mode: AudioMode): AudioReadiness = if (mode == AudioMode.NORMAL) AudioReadiness.Unavailable("No installed local voice. Choose tones or visual guidance.") else AudioReadiness.Ready
            override fun play(cue: CueRequest, current: () -> WorkoutState, reply: (Command) -> Unit) { reply(Command.CueFinished(cue.id)); if (cue.id.kind == CueKind.COMPLETE) completed() }
            override fun cancel() {}
            override fun haptic() {}
            override fun releaseFocus() {}
            override fun close() { closed++ }
        } }
        try {
            start(); waitFor { container.workouts.state.value.needsAudioChoice && !container.workouts.state.value.serviceAttached }
            assertNull(runBlocking { container.sessions.recoverable() })
            compose.onNodeWithText("Audio unavailable").assertIsDisplayed(); capture("audio-unavailable-light")
            compose.onNodeWithText("Use tones").performClick(); phase(Phase.HOLD)
            assertEquals(0L, container.workouts.state.value.workout!!.counts.reps)
            assertFalse(container.workouts.state.value.workout!!.session!!.guidance.voiceEnabled)
            instrumentation.runOnMainSync { container.workouts.stop() }; phase(Phase.CANCELLED)
            waitFor { !container.workouts.state.value.serviceAttached }; assertTrue(closed >= 2)
        } finally { container.audioFactory = original }
    }

    @Test fun startingWorkoutCancelsNativePreviewWithoutASecondSession() {
        populate(shortPlan(hold = 20))
        instrumentation.runOnMainSync { container.preview.preview("Ready for your workout") }
        start(); phase(Phase.HOLD)
        assertFalse(container.preview.state.value.busy)
        val session = container.workouts.state.value.workout!!.session!!.sessionId
        instrumentation.runOnMainSync { container.workouts.start() }
        compose.waitForIdle()
        assertEquals(session, container.workouts.state.value.workout!!.session!!.sessionId)
        assertEquals(session, runBlocking { container.sessions.recoverable() }!!.state.session!!.sessionId)
    }

    @Test fun cancellingAudioSetupClosesResourcesWithoutCreatingSession() {
        populate(shortPlan())
        val original = container.audioFactory
        var closed = false
        container.audioFactory = AudioFactory { _, _, _, _, _, _ -> object : PreparedCuePlayer {
            override suspend fun prepare(voice: Boolean, preferred: String?, mode: AudioMode): AudioReadiness = awaitCancellation()
            override fun play(cue: CueRequest, current: () -> WorkoutState, reply: (Command) -> Unit) {}
            override fun cancel() {}
            override fun haptic() {}
            override fun releaseFocus() {}
            override fun close() { closed = true }
        } }
        try {
            start(); waitFor { container.workouts.state.value.serviceAttached }
            compose.onNodeWithText("Cancel start").performClick()
            waitFor { !container.workouts.state.value.serviceAttached && closed }
            assertNull(runBlocking { container.sessions.recoverable() })
            assertFalse(container.workouts.state.value.active)
        } finally { container.audioFactory = original }
    }

    @Test fun skipRestStartsNextHoldWithoutAddingARep() {
        val plan = shortPlan(hold = 3, reps = 2).let { it.copy(exercises = it.exercises.map { e -> e.copy(repGapSeconds = 20) }) }
        populate(plan); start(); phase(Phase.REP_GAP)
        assertEquals(1L, container.workouts.state.value.workout!!.counts.reps)
        compose.onNodeWithText("Skip rest").performClick(); phase(Phase.HOLD)
        assertEquals(1L, container.workouts.state.value.workout!!.counts.reps)
        phase(Phase.COMPLETED); assertEquals(2L, container.workouts.state.value.workout!!.counts.reps)
    }
    @Test fun audioFocusInterruptionPausesAndFocusGainDoesNotResume() {
        populate(shortPlan(hold = 20)); start(); phase(Phase.HOLD)
        val manager = context.getSystemService(android.media.AudioManager::class.java)
        val focus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build())
            .setOnAudioFocusChangeListener({}).build()
        try {
            assertEquals(android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED, manager.requestAudioFocus(focus))
            waitFor { container.workouts.state.value.journey == Journey.PAUSED && !container.workouts.state.value.serviceAttached }
            manager.abandonAudioFocusRequest(focus)
            compose.waitForIdle(); assertEquals(Journey.PAUSED, container.workouts.state.value.journey)
        } finally { manager.abandonAudioFocusRequest(focus) }
    }

    @Test fun M4_cancelSnapshotLoadCannotStartAfterItReturns() {
        populate(shortPlan(hold = 20)); val original = container.sessions
        val loaded = CompletableDeferred<Unit>(); var loading = false
        container.sessionOverride = object : SessionRepository by original {
            override suspend fun prepareSnapshot(sessionId: UUID, guidance: Guidance): PreparedSession {
                loading = true
                withContext(NonCancellable) { loaded.await() }
                return original.prepareSnapshot(sessionId, guidance)
            }
        }
        try {
            start(); waitFor { loading }
            compose.onNodeWithText("Cancel start").performClick()
            waitFor { !container.workouts.state.value.serviceAttached }
            loaded.complete(Unit); compose.waitForIdle()
            assertNull(runBlocking { original.recoverable() }); assertFalse(container.workouts.state.value.active)
        } finally { loaded.complete(Unit); container.sessionOverride = null }
    }
    @Test fun M4_cancelInitialPersistenceWaitsForCancellationAndReleasesResources() {
        populate(shortPlan(hold = 20)); val original = container.sessions
        val gate = CompletableDeferred<Unit>(); var writing = false; var held = false; var acquisitions = 0
        val factory = container.resourceFactory
        container.resourceFactory = { object : ExecutionResources {
            override fun acquire() { acquisitions++; held = true }
            override fun release() { held = false }
        } }
        container.sessionOverride = object : SessionRepository by original {
            override suspend fun commit(checkpoints: List<SessionCheckpoint>, expectedPreviousRevision: Long?, prepared: PreparedSession?): CommitResult {
                if (expectedPreviousRevision == null) { writing = true; gate.await() }
                return original.commit(checkpoints, expectedPreviousRevision, prepared)
            }
        }
        try {
            start(); waitFor { writing }
            compose.onNodeWithText("Cancel start").assertIsEnabled().performClick()
            assertFalse(held); assertTrue(container.workouts.state.value.serviceAttached)
            gate.complete(Unit); phase(Phase.CANCELLED); waitFor { !container.workouts.state.value.serviceAttached }
            assertFalse(held); assertEquals(0, acquisitions)
            assertEquals(0L, runBlocking { original.latestSummary() }!!.state.counts.reps)
        } finally { gate.complete(Unit); container.sessionOverride = null; container.resourceFactory = factory }
    }
    @Test fun M4_routeLossPausesExactlyAndLateOwnerCallbackCannotPauseResume() {
        populate(shortPlan(hold = 20)); val original = container.audioFactory
        val interrupts = mutableListOf<(AudioInterruption) -> Unit>()
        container.audioFactory = AudioFactory { _, _, _, interrupted, _, _ ->
            interrupts += interrupted
            object : PreparedCuePlayer {
                override suspend fun prepare(voice: Boolean, preferred: String?, mode: AudioMode) = AudioReadiness.Ready
                override fun play(cue: CueRequest, current: () -> WorkoutState, reply: (Command) -> Unit) { reply(Command.CueFinished(cue.id)) }
                override fun cancel() {}; override fun haptic() {}; override fun releaseFocus() {}; override fun close() {}
            }
        }
        try {
            start(); phase(Phase.HOLD)
            instrumentation.runOnMainSync { interrupts.first()(AudioInterruption.ROUTE_LOST) }
            waitFor { container.workouts.state.value.journey == Journey.PAUSED && !container.workouts.state.value.serviceAttached }
            assertTrue(container.workouts.state.value.message!!.contains("disconnected"))
            val remaining = container.workouts.state.value.workout!!.remainingMs
            assertTrue(remaining in 1..20_000)
            compose.onNodeWithText("Resume").performClick(); phase(Phase.RESUME_COUNTDOWN)
            instrumentation.runOnMainSync { interrupts.first()(AudioInterruption.FOCUS_LOST) }
            assertEquals(Phase.RESUME_COUNTDOWN, container.workouts.state.value.workout!!.phase)
            phase(Phase.HOLD); assertTrue(container.workouts.state.value.workout!!.remainingMs <= remaining)
        } finally { container.audioFactory = original }
    }
    @Test fun M4_notificationStatusIsObservedAfterSettingsChanges() {
        populate(shortPlan(hold = 20)); start(); phase(Phase.HOLD)
        shell("appops set --uid ${context.packageName} POST_NOTIFICATION deny")
        compose.activityRule.scenario.recreate()
        waitFor { container.workouts.notificationStatus.value != NotificationStatus.AVAILABLE }
        shell("appops set --uid ${context.packageName} POST_NOTIFICATION allow")
        compose.activityRule.scenario.recreate()
        waitFor { container.workouts.notificationStatus.value == NotificationStatus.AVAILABLE }
        assertEquals(Phase.HOLD, container.workouts.state.value.workout!!.phase)
    }
    @Test fun M4_resourceFailurePausesAndDoesNotReacquireAfterShutdown() {
        populate(shortPlan(hold = 20)); val original = container.resourceFactory
        var attempts = 0; var released = false
        container.resourceFactory = { object : ExecutionResources {
            override fun acquire() { attempts++; error("unavailable") }
            override fun release() { released = true }
        } }
        try {
            start(); waitFor { container.workouts.state.value.journey == Journey.PAUSED && !container.workouts.state.value.serviceAttached }
            assertTrue(released); assertEquals(1, attempts)
            assertEquals(0L, runBlocking { container.sessions.recoverable() }!!.state.counts.reps)
        } finally { container.resourceFactory = original }
    }

    @Test fun M4_silentGuidanceDoesNotPauseWhenAnotherAppTakesFocus() {
        populate(shortPlan(hold = 20)); val original = container.serviceLauncher
        container.serviceLauncher = ServiceLauncher { original.launch(it.copy(mode = AudioMode.SILENT)) }
        val manager = context.getSystemService(android.media.AudioManager::class.java)
        val focus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build())
            .setOnAudioFocusChangeListener({}).build()
        try {
            start(); phase(Phase.HOLD)
            assertEquals(android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED, manager.requestAudioFocus(focus))
            compose.waitForIdle(); assertEquals(Phase.HOLD, container.workouts.state.value.workout!!.phase)
            manager.abandonAudioFocusRequest(focus)
            assertEquals(Journey.RUNNING, container.workouts.state.value.journey)
        } finally { manager.abandonAudioFocusRequest(focus); container.serviceLauncher = original }
    }
    @Test fun M4_obsoleteNotificationWithNoLiveOwnerPreservesPausedWorkout() {
        populate(shortPlan(hold = 20)); start(); phase(Phase.HOLD)
        val manager = context.getSystemService(NotificationManager::class.java)
        waitFor { manager.activeNotifications.any { it.id == WorkoutService.NOTICE && it.notification.actions?.size == 2 } }
        val obsolete = manager.activeNotifications.single { it.id == WorkoutService.NOTICE }.notification.actions.single { it.title == "Stop" }.actionIntent
        instrumentation.runOnMainSync { container.workouts.stop() }; phase(Phase.CANCELLED); waitFor { !container.workouts.state.value.serviceAttached }
        compose.onNodeWithText("Repeat workout").performScrollTo().performClick(); phase(Phase.HOLD)
        instrumentation.runOnMainSync { container.workouts.pause() }
        waitFor { container.workouts.state.value.journey == Journey.PAUSED && !container.workouts.state.value.serviceAttached }
        val saved = runBlocking { container.sessions.recoverable() }!!
        obsolete.send()
        waitFor { !context.getSystemService(ActivityManager::class.java).getRunningServices(50).any { it.service.className == WorkoutService::class.java.name } }
        assertEquals(saved, runBlocking { container.sessions.recoverable() })
        assertEquals(saved.state.session!!.sessionId, container.workouts.state.value.workout!!.session!!.sessionId)
        assertTrue(manager.activeNotifications.any { it.id == WorkoutService.NOTICE })
    }

    @Test fun M4_missingCompletionCallbackDisposesWithinEightSeconds() {
        populate(shortPlan(hold = 1)); val original = container.audioFactory
        var closed = false
        container.audioFactory = AudioFactory { _, _, _, _, _, _ -> object : PreparedCuePlayer {
            override suspend fun prepare(voice: Boolean, preferred: String?, mode: AudioMode) = AudioReadiness.Ready
            override fun play(cue: CueRequest, current: () -> WorkoutState, reply: (Command) -> Unit) {} // Missing native callbacks.
            override fun cancel() {}; override fun haptic() {}; override fun releaseFocus() {}
            override fun close() { closed = true }
        } }
        try {
            start(); phase(Phase.COMPLETED)
            waitFor(10_000) { !container.workouts.state.value.serviceAttached && closed }
            assertEquals(1L, runBlocking { container.sessions.latestSummary() }!!.state.counts.reps)
        } finally { container.audioFactory = original }
    }
    @Test fun M4_voiceDisappearingBeforeResumePreservesPauseUntilFallbackChoice() {
        populate(shortPlan(hold = 20)); start(); phase(Phase.HOLD)
        instrumentation.runOnMainSync { container.workouts.pause() }
        waitFor { container.workouts.state.value.journey == Journey.PAUSED && !container.workouts.state.value.serviceAttached }
        val saved = runBlocking { container.sessions.recoverable() }
        val original = container.audioFactory
        container.audioFactory = AudioFactory { _, _, _, _, _, _ -> object : PreparedCuePlayer {
            override suspend fun prepare(voice: Boolean, preferred: String?, mode: AudioMode) = AudioReadiness.Unavailable("The selected local voice is unavailable.")
            override fun play(cue: CueRequest, current: () -> WorkoutState, reply: (Command) -> Unit) {}
            override fun cancel() {}; override fun haptic() {}; override fun releaseFocus() {}; override fun close() {}
        } }
        try {
            compose.onNodeWithText("Resume").performClick()
            waitFor { container.workouts.state.value.needsAudioChoice && !container.workouts.state.value.serviceAttached }
            assertEquals(saved, runBlocking { container.sessions.recoverable() })
        } finally { container.audioFactory = original; instrumentation.runOnMainSync { container.workouts.dismissFallback() } }
    }

    @Test fun M4_nativeChannelBlockingIsDetected() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = "m4_blocked_test"
        manager.createNotificationChannel(NotificationChannel(channel, "M4 test only", NotificationManager.IMPORTANCE_NONE))
        try { assertEquals(NotificationStatus.CHANNEL_BLOCKED, com.repflow.app.platform.service.AndroidNotificationStatus(context, channel).read()) }
        finally { manager.deleteNotificationChannel(channel) }
    }

    @Test fun M4_summaryBackRemainsHomeAfterRotation() {
        populate(shortPlan(hold = 1)); start(); phase(Phase.COMPLETED)
        waitFor { !container.workouts.state.value.serviceAttached }
        compose.onNodeWithText("Back to workout").performClick()
        compose.onNodeWithText("Your workout").assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Your workout").assertIsDisplayed()
        assertFalse(context.getSystemService(ActivityManager::class.java).getRunningServices(50).any { it.service.className == WorkoutService::class.java.name })
    }

}

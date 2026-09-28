package com.repflow.app.platform.service

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.net.toUri
import com.repflow.app.*
import com.repflow.app.platform.audio.*
import com.repflow.app.platform.workout.*
import com.repflow.workout.engine.Command
import com.repflow.workout.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.util.UUID

class WorkoutService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val container get() = (application as RepFlowApplication).container
    private val controller get() = container.workouts
    private val notifications get() = getSystemService(NotificationManager::class.java)
    private var runner: WorkoutCoordinator? = null
    private var audio: PreparedCuePlayer? = null
    private val ownership = Ownership()
    private val resources by lazy { container.resourceFactory() }
    private var startup: Job? = null
    private var sessionId: UUID? = null
    private var starting = false
    private var setupInterrupted = false
    private var guidanceSuspended = false
    private var finishing = false
    private var reloadAfterFinish = false
    private var coldActionChecked = false
    private var coldActionJob: Job? = null
    private var terminalJob: Job? = null
    private var lastNotification: Pair<Phase, Long>? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!ownership.acceptsResults) return START_NOT_STICKY
        val id = intent?.getStringExtra(SESSION)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        if (id == null) { if (runner == null && !starting) stopSelfResult(startId); return START_NOT_STICKY }
        if (runner != null || starting) {
            if (id == sessionId) when (intent.action) {
                PAUSE -> handle(Command.Pause(id))
                END -> handle(Command.Stop(id))
            }
            return START_NOT_STICKY
        }
        if (intent.action !in listOf(START, RESUME, END)) { stopSelfResult(startId); return START_NOT_STICKY }
        val generation = intent.getLongExtra(GENERATION, -1)
        // Notification getService intents can arrive in a cold process. Validate before touching
        // the facade or replacing another session's paused notification. No instrumentation runner.
        if (intent.action == END && generation < 0 && !coldActionChecked) {
            coldActionJob?.cancel()
            coldActionJob = scope.launch {
                val matches = try { container.sessions.recoverable()?.state?.session?.sessionId == id }
                    catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                ensureActive()
                if (!starting && runner == null && ownership.acceptsStartup) {
                    if (matches) { coldActionChecked = true; onStartCommand(intent, flags, startId); coldActionChecked = false }
                    else { reloadAfterFinish = true; stopSelfResult(startId) }
                }
            }
            return START_NOT_STICKY
        }
        if (intent.action != END && !controller.requested(id, generation)) { stopSelfResult(startId); return START_NOT_STICKY }
        sessionId = id; starting = true
        try {
            if (!controller.attach(ownership, ::handle)) { finish(false); return START_NOT_STICKY }
            notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Workout guidance", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); enableVibration(false) })
            ServiceCompat.startForeground(this, NOTICE, notification(null), if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        } catch (_: RuntimeException) { controller.failed(ownership, "Foreground execution could not start. Return to the app and retry."); finish(false); return START_NOT_STICKY }
        startup = scope.launch {
            try {
                val action = intent.action
                val mode = runCatching { AudioMode.valueOf(intent.getStringExtra(MODE) ?: "NORMAL") }.getOrDefault(AudioMode.NORMAL)
                val checkpoint = if (action != START) container.sessions.recoverable() else null
                ensureActive()
                if (!ownership.acceptsStartup) return@launch
                if (action != START && checkpoint?.state?.session?.sessionId != id) { reloadAfterFinish = true; finish(false); return@launch }
                val preferences = container.preferences.preferences.first()
                ensureActive()
                if (!ownership.acceptsStartup) return@launch
                val voice = checkpoint?.state?.session?.guidance?.voiceEnabled ?: preferences.voiceEnabled
                val player = container.audioFactory.create(this@WorkoutService, container.clock, scope,
                    interrupted = { reason ->
                        if (ownership.acceptsResults) {
                            audioWarning = reason.message
                            if (runner == null) { setupInterrupted = true; controller.failed(ownership, reason.message); finish(false) }
                            else runner?.submit(Command.Pause(id))
                        }
                    },
                    warning = { message -> if (ownership.acceptsResults) audioWarning = message },
                    completionEnded = { if (ownership.acceptsResults && runner?.current?.phase == Phase.COMPLETED) scope.launch { yield(); finish(false) } })
                audio = player
                if (action != END) {
                    val readiness = player.prepare(voice, preferences.preferredLocalVoice, mode)
                    ensureActive()
                    if (!ownership.acceptsStartup) return@launch
                    if (readiness is AudioReadiness.Unavailable) { controller.audioUnavailable(ownership, readiness.message); finish(false); return@launch }
                }
                val prepared = if (action == START) {
                    val guidance = Guidance(voiceEnabled = voice && mode == AudioMode.NORMAL, holdSecondMode = preferences.holdSecondMode, hapticsEnabled = preferences.hapticsEnabled)
                    container.sessions.prepareSnapshot(id, guidance)
                } else null
                ensureActive()
                if (!ownership.acceptsStartup) return@launch
                if (setupInterrupted && action != END) { controller.failed(ownership, "Audio was interrupted during setup. Try again when ready."); finish(false); return@launch }
                runner = WorkoutCoordinator(container.clock, container.sessions, player, scope, ::publish, ::suspendGuidance,
                    diagnostic = { event -> if (BuildConfig.DEBUG) android.util.Log.d("RepFlowTiming", event) })
                ownership.activate(); starting = false
                if (prepared != null) runner!!.start(prepared)
                else runner!!.recover(requireNotNull(checkpoint), if (action == END) Command.Stop(id) else Command.Resume(id))
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { controller.failed(ownership, "Workout could not be loaded or started. Your saved data is preserved."); finish(false) }
        }
        return START_NOT_STICKY
    }
    private fun handle(command: Command): Boolean {
        if (command.sessionId != sessionId || finishing) return false
        val coordinator = runner
        if (coordinator != null) return coordinator.submit(command)
        if (starting && (command is Command.Stop || command is Command.Pause)) {
            controller.failed(ownership, "Workout stopped before guidance started.")
            finish(false)
            return true
        }
        return false
    }
    private var audioWarning: String? = null
    private fun publish(value: CoordinatorState) {
        if (finishing) return
        controller.publish(ownership, value.copy(warning = value.warning ?: audioWarning))
        val w = value.workout
        if (w.phase.isActive && !guidanceSuspended && !value.stalled && !w.storageError) {
            try { resources.acquire() } catch (_: RuntimeException) {
                audioWarning = "Execution resources are unavailable. Workout paused; please retry."
                suspendGuidance(); w.session?.sessionId?.let { runner?.submit(Command.Pause(it)) }
                return
            }
        } else quiesce()
        val key = w.phase to w.revision
        if (key != lastNotification) { lastNotification = key; runCatching { notifications.notify(NOTICE, notification(w)) } }
        if (value.stalled || w.storageError) { audio?.close(); quiesce(); stopForeground(STOP_FOREGROUND_REMOVE) }
        if (value.saving) return
        when {
            w.phase == Phase.COMPLETED -> if (terminalJob == null) terminalJob = scope.launch { delay(8_000); finish(false) }
            w.phase == Phase.CANCELLED -> scope.launch { yield(); finish(false) }
            w.phase == Phase.PAUSED && !w.storageError -> scope.launch { yield(); finish(true) }
            w.storageError || value.stalled -> stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }
    private fun suspendGuidance() { ownership.suspend(); guidanceSuspended = true; audio?.cancel(); audio?.releaseFocus(); quiesce() }
    private fun quiesce() { resources.release() }
    private fun notification(state: WorkoutState?): Notification {
        val id = sessionId.toString()
        fun pending(action: String): PendingIntent = PendingIntent.getService(this, 0, Intent(this, WorkoutService::class.java).setAction(action).setData("repflow://session/$id/$action".toUri()).putExtra(SESSION, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).setAction("OPEN_WORKOUT").setData("repflow://session/$id/player".toUri()).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_repflow).setContentTitle(state?.currentExercise?.name ?: "Preparing your workout")
            .setContentText(if (state == null) "Setting up guidance" else "${state.phase.name.lowercase().replace('_', ' ')} · Set ${state.position.set + 1} · Rep ${state.currentRepNumber}")
            .setContentIntent(open).setOnlyAlertOnce(true).setSilent(true).setOngoing(state?.phase?.isActive != false)
        if (state?.phase?.isActive == true) builder.addAction(0, "Pause", pending(PAUSE))
        if (state?.phase?.isTerminal != true) builder.addAction(0, "Stop", pending(END))
        return builder.build()
    }
    private fun finish(paused: Boolean) {
        if (finishing) return
        finishing = true; starting = false; ownership.dispose(); startup?.cancel()
        val state = runner?.current
        runner?.close(); runner = null; audio?.close(); audio = null; quiesce(); terminalJob?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (paused && state != null) runCatching { notifications.notify(NOTICE, notification(state)) } else notifications.cancel(NOTICE)
        scope.cancel(); stopSelf() // Keep the facade attached until Android has destroyed this owner.
    }
    override fun onDestroy() {
        ownership.dispose(); runner?.close(); audio?.close(); quiesce(); scope.cancel(); controller.detach(ownership)
        if (reloadAfterFinish || !finishing || controller.state.value.journey == Journey.STARTING) controller.refresh() // No onDestroy save: discover already durable progress.
        super.onDestroy()
    }
    companion object {
        const val START = "com.repflow.START"; const val RESUME = "com.repflow.RESUME"; const val PAUSE = "com.repflow.PAUSE"; const val END = "com.repflow.END"
        const val GENERATION = "ownership_generation"
        const val SESSION = "session"; const val MODE = "audio_mode"
        const val CHANNEL = "workout_guidance"; const val NOTICE = 301
    }
}

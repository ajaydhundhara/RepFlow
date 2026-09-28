package com.repflow.app.platform.audio

import android.content.*
import android.media.*
import android.os.*
import android.speech.tts.*
import com.repflow.app.R
import com.repflow.app.platform.workout.*
import com.repflow.workout.Clock
import com.repflow.workout.engine.*
import com.repflow.workout.model.WorkoutState
import kotlinx.coroutines.*
import java.util.Locale

data class LocalVoice(val id: String, val label: String)
sealed interface AudioReadiness {
    data object Ready : AudioReadiness
    data class Unavailable(val message: String) : AudioReadiness
}
class AndroidCuePlayer(
    private val context: Context,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val interrupted: (AudioInterruption) -> Unit,
    private val warning: (String) -> Unit = {},
    private val completionAudioEnded: () -> Unit = {},
) : PreparedCuePlayer {
    private val main = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var tts: TextToSpeech? = null
    private var pool: SoundPool? = null
    private var tick = 0; private var boundary = 0
    private val streams = mutableListOf<Int>()
    private var focus: AudioFocusRequest? = null
    private var registered = false
    private var disposed = false
    private var silent = false
    private var speechAvailable = false
    private var tonesAvailable = false
    private var active: CueRequest? = null
    private var activeReply: ((Command) -> Unit)? = null
    private var watchdog: Job? = null
    private val gate = CueGate()
    var voices: List<LocalVoice> = emptyList(); private set
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { if (!disposed && focus != null && intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) { cancel(); interrupted(AudioInterruption.ROUTE_LOST) } }
    }
    override suspend fun prepare(voice: Boolean, preferred: String?, mode: AudioMode): AudioReadiness {
        check(!disposed) { "Audio owner was disposed" }
        silent = mode == AudioMode.SILENT
        if (silent) return AudioReadiness.Ready
        if (voice && mode == AudioMode.NORMAL) {
            val initialized = CompletableDeferred<Boolean>()
            tts = TextToSpeech(context) { status -> main.post { if (!disposed) initialized.complete(status == TextToSpeech.SUCCESS) } }
            if (!awaitVoiceReady(initialized)) return AudioReadiness.Unavailable("Voice could not initialize. Use tones or visual guidance, or open speech settings.")
            currentCoroutineContext().ensureActive()
            if (disposed) return AudioReadiness.Unavailable("Audio setup was cancelled.")
            val engine = tts ?: return AudioReadiness.Unavailable("Voice is unavailable.")
            val local = engine.voices.orEmpty().filter { !it.isNetworkConnectionRequired }.sortedBy { it.name }
            voices = local.map { LocalVoice(it.name, "${it.locale.displayName} — ${it.name}") }
            val selectedId = selectOfflineVoice(local.map { VoiceCandidate(it.name, it.locale.language, it.isNetworkConnectionRequired) }, preferred, Locale.getDefault().language)
            val selected = local.find { it.name == selectedId }
                ?: return AudioReadiness.Unavailable("No installed local voice matches the app language. Installing a voice through system settings may need internet.")
            if (engine.setVoice(selected) == TextToSpeech.ERROR) return AudioReadiness.Unavailable("The selected local voice is unavailable.")
            engine.setAudioAttributes(attributes)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { main.post { finished(id, false) } }
                @Deprecated("Platform callback") override fun onError(id: String?) { main.post { finished(id, true) } }
                override fun onError(id: String?, code: Int) { main.post { finished(id, true) } }
            })
            speechAvailable = true
        }
        val loaded = CompletableDeferred<Boolean>()
        val sounds = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attributes).build()
        pool = sounds
        var loadCount = 0
        sounds.setOnLoadCompleteListener { _, _, status -> main.post {
            if (disposed) return@post
            if (status != 0) loaded.complete(false) else if (++loadCount == 2) loaded.complete(true)
        } }
        tick = sounds.load(context, R.raw.workout_tick, 1)
        boundary = sounds.load(context, R.raw.workout_boundary, 1)
        tonesAvailable = withTimeoutOrNull(2_000) { loaded.await() } == true
        currentCoroutineContext().ensureActive()
        if (disposed) return AudioReadiness.Unavailable("Audio setup was cancelled.")
        if (!tonesAvailable && !speechAvailable) return AudioReadiness.Unavailable("Tones could not load. Visual guidance is available.")
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change -> if (change < 0 && !disposed && focus != null) { cancel(); interrupted(AudioInterruption.FOCUS_LOST) } }, main).build()
        if (manager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return AudioReadiness.Unavailable("Audio focus is unavailable. Use visual guidance or try again after other audio stops.")
        focus = request
        androidx.core.content.ContextCompat.registerReceiver(context, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        registered = true
        if (manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) warning("Media volume is muted. The screen remains available.")
        return AudioReadiness.Ready
    }
    override fun play(cue: CueRequest, current: () -> WorkoutState, reply: (Command) -> Unit) {
        if (disposed || (!silent && focus == null) || !gate.accept(cue, current(), clock.nowMs())) return
        if (silent || (cue.speech && !speechAvailable)) {
            if (!silent && tonesAvailable) tone(cue)
            reply(Command.CueFinished(cue.id))
            if (cue.id.kind == CueKind.EXERCISE || cue.id.kind == CueKind.SET) reply(Command.AnnouncementFailed(cue.id.sessionId, cue.id.revision))
            if (cue.id.kind == CueKind.COMPLETE) watchdog = scope.launch { if (!silent && tonesAvailable) delay(250); completionAudioEnded() }
            return
        }
        if (!cue.speech) { tone(cue); if (cue.id.kind == CueKind.COMPLETE) watchdog = scope.launch { delay(250); completionAudioEnded() }; return }
        if (active != null) {
            if (cue.priority <= active!!.priority) { reply(Command.CueFinished(cue.id)); return }
            cancel()
        }
        active = cue; activeReply = reply
        val text = when (cue.id.kind) {
            CueKind.EXERCISE -> cue.exerciseName.orEmpty()
            CueKind.SET -> "Set ${cue.number}. ${cue.total} repetitions."
            CueKind.REP -> "Rep ${cue.number}"
            CueKind.COMPLETE -> "Workout complete"
            else -> cue.number.toString()
        }
        if (runCatching { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, cue.id.toString()) }.getOrNull() != TextToSpeech.SUCCESS) { finished(cue.id.toString(), true); return }
        watchdog = scope.launch {
            val bound = if (cue.id.kind in listOf(CueKind.EXERCISE, CueKind.SET, CueKind.COMPLETE)) (cue.expiresAtMs - clock.nowMs()).coerceAtLeast(1) else 8_000
            delay(bound); finished(cue.id.toString(), true)
        }
    }
    private fun tone(cue: CueRequest) {
        if (!tonesAvailable || focus == null || silent) return
        if (streams.size > 8) streams.clear()
        val stream = runCatching { pool?.play(if (cue.id.kind in listOf(CueKind.BOUNDARY, CueKind.COMPLETE)) boundary else tick, 0.6f, 0.6f, 1, 0, 1f) }.getOrNull()
        if (stream != null && stream != 0) streams += stream else warning("A tone could not play. Visual guidance continues.")
    }
    private fun finished(id: String?, failed: Boolean) {
        if (disposed) return
        val cue = active?.takeIf { it.id.toString() == id } ?: return
        val reply = activeReply
        active = null; activeReply = null; watchdog?.cancel(); watchdog = null
        if (failed) { runCatching { tts?.stop() }; speechAvailable = false; warning("Voice failed. Continuing with available tones and visual guidance.") }
        reply?.invoke(Command.CueFinished(cue.id))
        if (cue.id.kind in listOf(CueKind.EXERCISE, CueKind.SET)) reply?.invoke(if (failed) Command.AnnouncementFailed(cue.id.sessionId, cue.id.revision) else Command.AnnouncementFinished(cue.id.sessionId, cue.id.revision))
        if (cue.id.kind == CueKind.COMPLETE) completionAudioEnded()
    }
    override fun cancel() { active = null; activeReply = null; watchdog?.cancel(); watchdog = null; runCatching { tts?.stop() }; streams.forEach { stream -> runCatching { pool?.stop(stream) } }; streams.clear() }
    override fun releaseFocus() { focus?.let { runCatching { manager.abandonAudioFocusRequest(it) } }; focus = null }
    override fun haptic() { if (!disposed) context.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE)) }
    override fun close() {
        if (disposed) return
        disposed = true; cancel(); releaseFocus()
        if (registered) { runCatching { context.unregisterReceiver(noisy) }; registered = false }
        runCatching { tts?.shutdown() }; tts = null; runCatching { pool?.release() }; pool = null
    }
}

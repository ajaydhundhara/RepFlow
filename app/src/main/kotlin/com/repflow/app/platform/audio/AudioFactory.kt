package com.repflow.app.platform.audio

import android.content.Context
import com.repflow.app.platform.workout.*
import com.repflow.workout.Clock
import kotlinx.coroutines.CoroutineScope

enum class AudioInterruption(val message: String) {
    FOCUS_LOST("Audio focus was lost. Workout paused; tap Resume when ready."),
    ROUTE_LOST("Audio output was disconnected. Workout paused; tap Resume when ready.")
}
interface PreparedCuePlayer : CuePlayer {
    suspend fun prepare(voice: Boolean, preferred: String?, mode: AudioMode): AudioReadiness
    fun releaseFocus()
}
fun interface AudioFactory {
    fun create(context: Context, clock: Clock, scope: CoroutineScope, interrupted: (AudioInterruption) -> Unit, warning: (String) -> Unit, completionEnded: () -> Unit): PreparedCuePlayer
}

package com.repflow.app.platform.audio

import com.repflow.workout.engine.*
import com.repflow.workout.model.WorkoutState

/** Expiry is the latest permitted start, not a speech-duration allowance. */
class CueGate {
    private var revision: Pair<java.util.UUID, Long>? = null
    private val seen = mutableSetOf<CueId>()
    fun accept(cue: CueRequest, state: WorkoutState, now: Long): Boolean {
        if (cue.id.sessionId != state.session?.sessionId || cue.id.revision != state.revision || now < cue.dueMs || now > cue.expiresAtMs) return false
        val key = cue.id.sessionId to cue.id.revision
        if (revision != key) { revision = key; seen.clear() }
        return seen.add(cue.id)
    }
}

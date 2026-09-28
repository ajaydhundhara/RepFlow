package com.repflow.app.platform.audio

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeoutOrNull

data class VoiceCandidate(val id: String, val language: String, val networkRequired: Boolean)
fun selectOfflineVoice(candidates: List<VoiceCandidate>, preferred: String?, language: String): String? {
    val local = candidates.filterNot { it.networkRequired }.sortedBy { it.id }
    return (local.firstOrNull { it.id == preferred } ?: local.firstOrNull { it.language == language })?.id
}
suspend fun awaitVoiceReady(initialized: Deferred<Boolean>): Boolean = withTimeoutOrNull(8_000) { initialized.await() } == true

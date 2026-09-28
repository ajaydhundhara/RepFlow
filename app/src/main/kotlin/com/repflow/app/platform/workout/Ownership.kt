package com.repflow.app.platform.workout

import java.util.UUID

/** A lease is never reused, even for the same session after Resume. Confined to Main. */
enum class OwnershipStage { STARTING, ACTIVE, SUSPENDING, DISPOSED }
class Ownership(val generation: UUID = UUID.randomUUID()) {
    var stage = OwnershipStage.STARTING; private set
    val acceptsResults get() = stage != OwnershipStage.DISPOSED
    val acceptsStartup get() = stage == OwnershipStage.STARTING
    fun activate(): Boolean {
        if (!acceptsStartup) return false
        stage = OwnershipStage.ACTIVE
        return true
    }
    fun suspend() { if (acceptsResults) stage = OwnershipStage.SUSPENDING }
    fun dispose() { stage = OwnershipStage.DISPOSED }
}

data class ServiceRequest(val action: String, val session: UUID, val mode: AudioMode, val generation: Long)
fun interface ServiceLauncher { fun launch(request: ServiceRequest) }
enum class NotificationStatus { AVAILABLE, PERMISSION_DENIED, APP_BLOCKED, CHANNEL_BLOCKED }
fun interface NotificationStatusReader { fun read(): NotificationStatus }
interface ExecutionResources { fun acquire(); fun release() }

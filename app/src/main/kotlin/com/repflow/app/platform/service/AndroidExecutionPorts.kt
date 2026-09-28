package com.repflow.app.platform.service

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.core.content.PermissionChecker
import com.repflow.app.platform.workout.*
import com.repflow.workout.Clock

class AndroidServiceLauncher(private val context: Context) : ServiceLauncher {
    override fun launch(request: ServiceRequest) {
        ContextCompat.startForegroundService(context, Intent(context, WorkoutService::class.java)
            .setAction(request.action).putExtra(WorkoutService.SESSION, request.session.toString())
            .putExtra(WorkoutService.MODE, request.mode.name).putExtra(WorkoutService.GENERATION, request.generation))
    }
}
class AndroidNotificationStatus(private val context: Context, private val channel: String = WorkoutService.CHANNEL) : NotificationStatusReader {
    override fun read(): NotificationStatus {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return NotificationStatus.PERMISSION_DENIED
        if (Build.VERSION.SDK_INT >= 33 && PermissionChecker.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PermissionChecker.PERMISSION_GRANTED) return NotificationStatus.APP_BLOCKED
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return NotificationStatus.APP_BLOCKED
        if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return NotificationStatus.CHANNEL_BLOCKED
        return NotificationStatus.AVAILABLE
    }
}
/** Foreground execution does not itself keep the CPU awake. Each lease is bounded. */
class AndroidExecutionResources(context: Context, private val clock: Clock) : ExecutionResources {
    private val lock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RepFlow:Workout").apply { setReferenceCounted(false) }
    private var until = 0L
    override fun acquire() {
        if (lock.isHeld && clock.nowMs() < until - 10_000) return
        lock.acquire(60_000); until = clock.nowMs() + 60_000
    }
    override fun release() { if (lock.isHeld) lock.release(); until = 0 }
}

package com.repflow.app.di

import android.os.SystemClock
import android.content.Context
import androidx.room.Room
import androidx.datastore.preferences.preferencesDataStore
import com.repflow.app.data.db.RepFlowDatabase
import com.repflow.app.data.preferences.DataStorePreferencesRepository
import com.repflow.app.data.repository.*
import com.repflow.workout.Clock

private val Context.repFlowPreferences by preferencesDataStore(name = "repflow_preferences")

class AppContainer(context: Context) {
    val clock: Clock = Clock { SystemClock.elapsedRealtime() }
    private val appContext = context.applicationContext
    internal var audioFactory = com.repflow.app.platform.audio.AudioFactory { context, clock, scope, interrupted, warning, completion ->
        com.repflow.app.platform.audio.AndroidCuePlayer(context, clock, scope, interrupted, warning, completion)
    }
    val database by lazy { Room.databaseBuilder(appContext, RepFlowDatabase::class.java, "repflow.db").build() }
    val routines: RoutineRepository by lazy { RoomRoutineRepository(database) }
    val preferences by lazy { DataStorePreferencesRepository(appContext.repFlowPreferences) }
    val preview by lazy { com.repflow.app.platform.audio.VoicePreview(appContext, clock, preferences, routines, workouts).also { workouts.cancelPreview = it::cancel } }
    internal var serviceLauncher: com.repflow.app.platform.workout.ServiceLauncher = com.repflow.app.platform.service.AndroidServiceLauncher(appContext)
    internal var resourceFactory: () -> com.repflow.app.platform.workout.ExecutionResources = { com.repflow.app.platform.service.AndroidExecutionResources(appContext, clock) }
    val workouts by lazy { com.repflow.app.platform.workout.AndroidWorkoutController(sessions, { serviceLauncher.launch(it) }, com.repflow.app.platform.service.AndroidNotificationStatus(appContext)) }
    private val roomSessions: SessionRepository by lazy { RoomSessionRepository(database, routines, CheckpointCodec()) }
    internal var sessionOverride: SessionRepository? = null
    val sessions: SessionRepository get() = sessionOverride ?: roomSessions
}

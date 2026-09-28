package com.repflow.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.repflow.app.data.preferences.Appearance
import com.repflow.app.platform.workout.Journey
import com.repflow.app.ui.*
import com.repflow.app.ui.editor.*
import com.repflow.app.ui.home.HomeScreen
import com.repflow.app.ui.player.*
import com.repflow.app.ui.settings.SettingsScreen
import com.repflow.app.ui.theme.RepFlowTheme
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var notificationOpen by mutableIntStateOf(0)
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); if (intent.action == "OPEN_WORKOUT") notificationOpen++ }
    override fun onResume() { super.onResume(); (application as RepFlowApplication).container.workouts.refresh() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as RepFlowApplication).container
        val controller = container.workouts
        val preview = container.preview
        setContent {
            val appearance: AppearanceViewModel = viewModel(factory = viewModelFactory { initializer { AppearanceViewModel(container.preferences) } })
            val theme by appearance.state.collectAsStateWithLifecycle()
            val workout by controller.state.collectAsStateWithLifecycle()
            val preferences = theme.preferences
            var routes by rememberSaveable { mutableStateOf(listOf("home")) }
            var shownTerminal by rememberSaveable { mutableStateOf<String?>(null) }
            var permissionAsked by rememberSaveable { mutableStateOf(false) }
            val notificationStatus by controller.notificationStatus.collectAsStateWithLifecycle()
            val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> controller.refresh(); controller.start(); routes = listOf("home", "player") }
            val start: () -> Unit = {
                if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !permissionAsked) {
                    permissionAsked = true; permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else { controller.start(); routes = listOf("home", "player") }
            }
            val back: () -> Unit = { if (routes.size > 1) routes = routes.dropLast(1) else finish() }
            val speechSettings: () -> Unit = { runCatching { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }.onFailure { runCatching { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } } }
            LaunchedEffect(notificationOpen, workout.workout?.session?.sessionId) {
                if (workout.active && workout.workout?.session != null || notificationOpen > 0 || intent.action == "OPEN_WORKOUT") routes = listOf("home", "player")
            }
            LaunchedEffect(workout.journey, workout.workout?.session?.sessionId) {
                val terminalId = workout.workout?.session?.sessionId?.toString()
                if (workout.journey == Journey.TERMINAL && terminalId != null && shownTerminal != terminalId) {
                    shownTerminal = terminalId
                    routes = listOf("home", "player")
                }
            }
            val dark = when (theme.appearance) { Appearance.SYSTEM -> isSystemInDarkTheme(); Appearance.DARK -> true; Appearance.LIGHT -> false }
            SideEffect { WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
            RepFlowTheme(darkTheme = dark) {
                NavDisplay(backStack = routes, onBack = back,
                    entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
                    entryProvider = { key -> NavEntry(key) {
                        when {
                            key == "home" -> {
                                val model: HomeViewModel = viewModel(factory = viewModelFactory { initializer { HomeViewModel(container.routines) } })
                                HomeScreen(model, onEdit = { id -> if (routes.last() == "home") routes = routes + (if (id == null) "new:${UUID.randomUUID()}" else "edit:$id") }, onSettings = { if (routes.last() == "home") routes = routes + "settings" }, workout = workout, onStart = start, onPlayer = { routes = listOf("home", "player") })
                            }
                            key == "player" -> {
                                val model: PlayerViewModel = viewModel(factory = viewModelFactory { initializer { PlayerViewModel(controller) } })
                                PlayerScreen(model, preferences.keepScreenAwake, onBack = { routes = listOf("home") }, onRepeat = start, openSpeechSettings = speechSettings, notificationDenied = notificationStatus != com.repflow.app.platform.workout.NotificationStatus.AVAILABLE)
                            }
                            key == "settings" -> {
                                val model: SettingsViewModel = viewModel(factory = viewModelFactory { initializer { SettingsViewModel(container.routines, createSavedStateHandle()) } })
                                val playback: PlaybackSettingsViewModel = viewModel(factory = viewModelFactory { initializer { PlaybackSettingsViewModel(container.preferences, container.routines, controller) } })
                                SettingsScreen(model, appearance, back) { PlaybackSettings(playback, preview, speechSettings) }
                            }
                            else -> {
                                val model: EditorViewModel = viewModel(factory = viewModelFactory { initializer { EditorViewModel(container.routines, createSavedStateHandle(), UUID.fromString(key.substringAfter(':')), key.startsWith("new:")) } })
                                DisposableEffect(key) { onDispose { preview.cancel() } }
                                EditorScreen(model, back) { name, enabled ->
                                    val voice by preview.state.collectAsStateWithLifecycle()
                                    TextButton(onClick = { preview.preview(name) }, enabled = enabled && name.isNotBlank() && !workout.active && !voice.busy) { Text("Preview voice") }
                                    voice.message?.let { Text(it) }
                                }
                            }
                        }
                    } })
            }
        }
    }
}

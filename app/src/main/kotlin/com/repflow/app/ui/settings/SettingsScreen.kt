package com.repflow.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.repflow.app.data.preferences.Appearance
import com.repflow.app.ui.*

@Composable fun SettingsScreen(model: SettingsViewModel, appearance: AppearanceViewModel, onBack: () -> Unit, playback: @Composable () -> Unit = {}) {
    val state by model.state.collectAsStateWithLifecycle()
    val theme by appearance.state.collectAsStateWithLifecycle()
    val valid = state.prepare.matches(Regex("[0-9]+")) && state.prepare.toLongOrNull() in 0L..30L
    Scaffold(Modifier.imePadding()) { padding ->
        Column(Modifier.padding(padding).widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            TextButton(onClick = onBack, enabled = !state.saving) { Text("Back") }
            Text("Settings", style = MaterialTheme.typography.headlineMedium)
            if (state.loading) CircularProgressIndicator()
            state.error?.let { ErrorNotice(it, { model.reload() }) }
            NumberField("Preparation before each exercise (seconds)", state.prepare, model::change, 0, 30,
                error = if (valid) null else "Enter a whole number from 0 to 30.", enabled = !state.loading && !state.saving && state.routine?.activeSession == false, tag = "prepare")
            Button(onClick = model::save, enabled = valid && !state.loading && !state.saving && !state.conflict && state.routine?.activeSession == false) { Text("Save preparation") }
            if (state.saved) Text("Preparation saved")
            playback()
            Text("Appearance", style = MaterialTheme.typography.titleLarge)
            theme.error?.let { ErrorNotice(it, appearance::reload) }
            Appearance.entries.forEach { option ->
                Row {
                    RadioButton(theme.appearance == option, onClick = { appearance.change(option) })
                    TextButton(onClick = { appearance.change(option) }) { Text(option.name.lowercase().replaceFirstChar(Char::uppercase)) }
                }
            }
        }
    }
}

package com.repflow.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun NumberField(label: String, value: String, onChange: (String) -> Unit, min: Int, max: Int, error: String? = null, enabled: Boolean = true, tag: String = label, onCommit: () -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    Column {
        OutlinedTextField(value, onChange, Modifier.fillMaxWidth().testTag(tag).onFocusChanged {
            if (focused && !it.isFocused) onCommit()
            focused = it.isFocused
        }, enabled = enabled, label = { Text(label) }, singleLine = true,
            isError = error != null, supportingText = error?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onCommit() }))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val number = value.toIntOrNull()
            OutlinedButton(onClick = { onChange((requireNotNull(number) - 1).toString()); onCommit() }, enabled = enabled && number != null && number in (min + 1)..max,
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Decrease $label" }) { Text("−") }
            OutlinedButton(onClick = { onChange((requireNotNull(number) + 1).toString()); onCommit() }, enabled = enabled && number != null && number in min until max,
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Increase $label" }) { Text("+") }
        }
    }
}

@Composable fun ErrorNotice(message: String, reload: () -> Unit, enabled: Boolean = true) {
    Column {
        Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        TextButton(onClick = reload, enabled = enabled) { Text("Reload") }
    }
}

package com.repflow.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF006B5F), onPrimary = Color.White,
    background = Color(0xFFF7FAF9), surface = Color(0xFFF7FAF9),
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFF5DE0CE), onPrimary = Color(0xFF00382F),
    background = Color(0xFF101416), surface = Color(0xFF1A2226),
)

@Composable
fun RepFlowTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = RepFlowTypography,
        shapes = RepFlowShapes,
        content = content,
    )
}

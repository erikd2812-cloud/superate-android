package com.superate.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val SuperateLightColorScheme = lightColorScheme()

@Composable
fun SuperateTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SuperateLightColorScheme,
        content = content
    )
}

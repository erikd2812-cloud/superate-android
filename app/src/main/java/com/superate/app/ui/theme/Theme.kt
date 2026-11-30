package com.superate.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

@Composable
fun SuperateTheme(
    colorTheme: SuperateColorTheme = SuperateColorTheme.LIGHT,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = colorSchemeFor(colorTheme),
        content = content
    )
}

package com.superate.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.isSystemInDarkTheme

enum class SuperateColorTheme {
    LIGHT,
    DARK,
    SYSTEM,
    PINK,
    MAGENTA,
    VIOLET,
    GREEN,
    YELLOW,
    ORANGE,
    BLUE,
    MIDNIGHT,
    ARCTIC
}

@Composable
fun colorSchemeFor(theme: SuperateColorTheme): ColorScheme {
    val dark = when (theme) {
        SuperateColorTheme.DARK, SuperateColorTheme.MIDNIGHT -> true
        SuperateColorTheme.SYSTEM -> isSystemInDarkTheme()
        else -> false
    }

    return when (theme) {
        SuperateColorTheme.LIGHT -> lightColorScheme()
        SuperateColorTheme.DARK, SuperateColorTheme.SYSTEM -> if (dark) darkColorScheme() else lightColorScheme()
        SuperateColorTheme.PINK -> lightColorScheme(
            primary = Color(0xFFAD4778),
            secondary = Color(0xFF81566C),
            tertiary = Color(0xFF765A92),
            background = Color(0xFFFFF8FA),
            surface = Color(0xFFFFF8FA)
        )
        SuperateColorTheme.MAGENTA -> lightColorScheme(
            primary = Color(0xFF963F82),
            secondary = Color(0xFF76516D),
            tertiary = Color(0xFF655B9A),
            background = Color(0xFFFFF8FC),
            surface = Color(0xFFFFF8FC)
        )
        SuperateColorTheme.VIOLET -> lightColorScheme(
            primary = Color(0xFF6650A4),
            secondary = Color(0xFF625B80),
            tertiary = Color(0xFF80547B),
            background = Color(0xFFFAF8FF),
            surface = Color(0xFFFAF8FF)
        )
        SuperateColorTheme.GREEN -> lightColorScheme(
            primary = Color(0xFF426B55),
            secondary = Color(0xFF566456),
            tertiary = Color(0xFF53677C),
            background = Color(0xFFF7FAF7),
            surface = Color(0xFFF7FAF7)
        )
        SuperateColorTheme.YELLOW -> lightColorScheme(
            primary = Color(0xFF80631B),
            secondary = Color(0xFF6D6044),
            tertiary = Color(0xFF6C5C7E),
            background = Color(0xFFFFFBF1),
            surface = Color(0xFFFFFBF1)
        )
        SuperateColorTheme.ORANGE -> lightColorScheme(
            primary = Color(0xFF96552F),
            secondary = Color(0xFF765A4C),
            tertiary = Color(0xFF6A5E83),
            background = Color(0xFFFFF8F3),
            surface = Color(0xFFFFF8F3)
        )
        SuperateColorTheme.BLUE -> lightColorScheme(
            primary = Color(0xFF3F638F),
            secondary = Color(0xFF586276),
            tertiary = Color(0xFF655C91),
            background = Color(0xFFF7F9FD),
            surface = Color(0xFFF7F9FD)
        )
        SuperateColorTheme.MIDNIGHT -> darkColorScheme(
            primary = Color(0xFFB9A7FF),
            secondary = Color(0xFFD0B8D8),
            tertiary = Color(0xFFA8C7FF),
            background = Color(0xFF000000),
            surface = Color(0xFF080808)
        )
        SuperateColorTheme.ARCTIC -> lightColorScheme(
            primary = Color(0xFF355F83),
            secondary = Color(0xFF536675),
            tertiary = Color(0xFF665D85),
            background = Color(0xFFFFFFFF),
            surface = Color(0xFFFFFFFF)
        )
    }
}

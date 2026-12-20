package com.flexnote.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.flexnote.core.data.preferences.ThemeMode

private val FlexNoteLightColors = lightColorScheme(
    primary = Color(0xFF1A56A0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E4F7),
    onPrimaryContainer = Color(0xFF0A2A52),
    secondary = Color(0xFF475569),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = Color(0xFF1E293B),
    background = Color(0xFFEEF1F5),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE2E8F0),
)

/**
 * Slate chrome around paper-white pages. The background behind the page is the darkest tone, so the
 * page stands out without glaring, as in the dark modes of Flexcil and Goodnotes.
 */
private val FlexNoteDarkColors = darkColorScheme(
    primary = Color(0xFF8DB8F2),
    onPrimary = Color(0xFF0A2A52),
    primaryContainer = Color(0xFF1F3A5E),
    onPrimaryContainer = Color(0xFFD6E4F7),
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF2B3648),
    onSecondaryContainer = Color(0xFFE2E8F0),
    background = Color(0xFF0B1018),
    onBackground = Color(0xFFE2E8F0),
    surface = Color(0xFF151B26),
    onSurface = Color(0xFFE5E9F0),
    surfaceVariant = Color(0xFF1F2733),
    onSurfaceVariant = Color(0xFFA3AEBE),
    outline = Color(0xFF4A5568),
    outlineVariant = Color(0xFF2B3442),
    surfaceContainerLowest = Color(0xFF0B1018),
    surfaceContainerLow = Color(0xFF121822),
    surfaceContainer = Color(0xFF1A212D),
    surfaceContainerHigh = Color(0xFF1F2733),
    surfaceContainerHighest = Color(0xFF2A3341),
)

/** Background of the window before Compose draws, matching [MaterialTheme]'s `background`. */
fun windowBackgroundArgb(darkTheme: Boolean): Int =
    (if (darkTheme) 0xFF0B1018 else 0xFFEEF1F5).toInt()

@Composable
@ReadOnlyComposable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun FlexNoteTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) FlexNoteDarkColors else FlexNoteLightColors,
        content = content,
    )
}

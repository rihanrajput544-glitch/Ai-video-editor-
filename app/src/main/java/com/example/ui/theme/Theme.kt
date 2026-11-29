package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val AutoEditorDarkColorScheme = darkColorScheme(
    primary = AccentBlue,
    onPrimary = TextPrimary,
    primaryContainer = AccentBlueContainer,
    onPrimaryContainer = AccentBlueOnContainer,
    secondary = VoiceoverGreen,
    onSecondary = StudioBg,
    secondaryContainer = VoiceoverGreenMuted,
    onSecondaryContainer = TextPrimary,
    tertiary = MusicViolet,
    onTertiary = TextPrimary,
    tertiaryContainer = MusicVioletMuted,
    onTertiaryContainer = TextPrimary,
    background = StudioBg,
    onBackground = TextPrimary,
    surface = StudioSurface,
    onSurface = TextPrimary,
    surfaceVariant = StudioCard,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLow = StudioSurface,
    surfaceContainer = StudioCard,
    surfaceContainerHigh = StudioCardElevated,
    outline = StudioBorder,
    outlineVariant = StudioBorder,
    error = StatusError,
    onError = TextPrimary,
    errorContainer = StatusErrorContainer,
    onErrorContainer = TextPrimary
)

val AutoEditorShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun AutoEditorTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AutoEditorDarkColorScheme,
        typography = AutoEditorTypography,
        shapes = AutoEditorShapes,
        content = content
    )
}

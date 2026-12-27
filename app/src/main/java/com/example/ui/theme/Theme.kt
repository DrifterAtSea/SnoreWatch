package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val NocturnalColorScheme = darkColorScheme(
    primary = AcousticTeal,
    onPrimary = AcousticTealDeep,
    primaryContainer = AcousticTealContainer,
    onPrimaryContainer = AcousticTealOnContainer,
    secondary = SnoreAmber,
    onSecondary = SnoreAmberDeep,
    secondaryContainer = SnoreAmberContainer,
    onSecondaryContainer = SnoreAmberOnContainer,
    tertiary = MoonlitIndigo,
    onTertiary = MoonlitIndigoDeep,
    tertiaryContainer = MoonlitIndigoContainer,
    onTertiaryContainer = MoonlitIndigoOnContainer,
    background = MidnightVoid,
    onBackground = StarlightText,
    surface = MidnightDeep,
    onSurface = StarlightText,
    surfaceVariant = MidnightSurface,
    onSurfaceVariant = MistText,
    surfaceContainerLowest = MidnightVoid,
    surfaceContainerLow = MidnightDeep,
    surfaceContainer = MidnightSurface,
    surfaceContainerHigh = MidnightElevated,
    surfaceContainerHighest = MidnightHighlight,
    outline = MidnightOutline,
    outlineVariant = MidnightOutlineSubtle,
    error = AlertCoral,
    onError = AlertCoralContainer,
    errorContainer = AlertCoralContainer,
    onErrorContainer = AlertCoralOnContainer,
)

private val SnoreWatchShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun SnoreWatchTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = NocturnalColorScheme,
        typography = SnoreWatchTypography,
        shapes = SnoreWatchShapes,
        content = content,
    )
}

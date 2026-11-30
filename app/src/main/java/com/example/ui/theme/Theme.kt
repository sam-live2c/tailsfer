package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val TailsferLightScheme = lightColorScheme(
    primary = ButtonBlue,
    onPrimary = Color.White,
    primaryContainer = BlueSoftBg,
    onPrimaryContainer = BlueSoftText,
    secondary = SuccessGreen,
    onSecondary = Color.White,
    secondaryContainer = SuccessGreenBg,
    onSecondaryContainer = SuccessGreenText,
    tertiary = PendingYellow,
    onTertiary = Color.White,
    tertiaryContainer = PendingYellowBg,
    onTertiaryContainer = PendingYellowText,
    error = FailRed,
    onError = Color.White,
    errorContainer = FailRedBg,
    onErrorContainer = FailRedText,
    background = LightBackground,
    onBackground = InkPrimary,
    surface = LightSurface,
    onSurface = InkPrimary,
    surfaceVariant = LightSurfaceMuted,
    onSurfaceVariant = InkSecondary,
    outline = LightBorder,
    outlineVariant = LightBorder
)

val TailsferShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun TailsferTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = TailsferLightScheme,
        typography = TailsferTypography,
        shapes = TailsferShapes,
        content = content
    )
}

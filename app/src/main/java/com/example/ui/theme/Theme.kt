package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = LapisPrimaryLight,
    onPrimary = OnLapisPrimaryLight,
    primaryContainer = LapisContainerLight,
    onPrimaryContainer = OnLapisContainerLight,
    secondary = TurquoiseSecondaryLight,
    onSecondary = OnTurquoiseSecondaryLight,
    secondaryContainer = TurquoiseContainerLight,
    onSecondaryContainer = OnTurquoiseContainerLight,
    tertiary = SaffronTertiaryLight,
    onTertiary = OnSaffronTertiaryLight,
    tertiaryContainer = SaffronContainerLight,
    onTertiaryContainer = OnSaffronContainerLight,
    error = PomegranateErrorLight,
    onError = OnPomegranateErrorLight,
    errorContainer = PomegranateContainerLight,
    onErrorContainer = OnPomegranateContainerLight,
    background = AlabasterBackgroundLight,
    onBackground = InkOnBackgroundLight,
    surface = PorcelainSurfaceLight,
    onSurface = InkOnBackgroundLight,
    surfaceVariant = SurfaceContainerLight,
    onSurfaceVariant = SlateVariantLight,
    surfaceContainerLowest = SurfaceContainerLowestLight,
    surfaceContainerLow = SurfaceContainerLowLight,
    surfaceContainer = SurfaceContainerLight,
    surfaceContainerHigh = SurfaceContainerHighLight,
    surfaceContainerHighest = SurfaceContainerHighestLight,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight
)

private val DarkColorScheme = darkColorScheme(
    primary = LapisPrimaryDark,
    onPrimary = OnLapisPrimaryDark,
    primaryContainer = LapisContainerDark,
    onPrimaryContainer = OnLapisContainerDark,
    secondary = TurquoiseSecondaryDark,
    onSecondary = OnTurquoiseSecondaryDark,
    secondaryContainer = TurquoiseContainerDark,
    onSecondaryContainer = OnTurquoiseContainerDark,
    tertiary = SaffronTertiaryDark,
    onTertiary = OnSaffronTertiaryDark,
    tertiaryContainer = SaffronContainerDark,
    onTertiaryContainer = OnSaffronContainerDark,
    error = PomegranateErrorDark,
    onError = OnPomegranateErrorDark,
    errorContainer = PomegranateContainerDark,
    onErrorContainer = OnPomegranateContainerDark,
    background = MidnightBackgroundDark,
    onBackground = IvoryOnBackgroundDark,
    surface = ObsidianSurfaceDark,
    onSurface = IvoryOnBackgroundDark,
    surfaceVariant = SurfaceContainerDark,
    onSurfaceVariant = SlateVariantDark,
    surfaceContainerLowest = SurfaceContainerLowestDark,
    surfaceContainerLow = SurfaceContainerLowDark,
    surfaceContainer = SurfaceContainerDark,
    surfaceContainerHigh = SurfaceContainerHighDark,
    surfaceContainerHighest = SurfaceContainerHighestDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark
)

val AvazShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AvazTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AvazTypography,
        shapes = AvazShapes,
        content = content
    )
}

package app.bacalah.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val BacalahDarkColorScheme = darkColorScheme(
    primary = BacalahColors.Ember,
    onPrimary = BacalahColors.OnEmber,
    primaryContainer = BacalahColors.Ink800,
    onPrimaryContainer = BacalahColors.TextPrimary,
    inversePrimary = BacalahColors.Ember,
    primaryFixed = BacalahColors.Ink800,
    primaryFixedDim = BacalahColors.Ink900,
    onPrimaryFixed = BacalahColors.TextPrimary,
    onPrimaryFixedVariant = BacalahColors.TextSecondary,
    secondary = BacalahColors.EmberBright,
    onSecondary = BacalahColors.OnEmber,
    secondaryContainer = BacalahColors.Ink800,
    onSecondaryContainer = BacalahColors.TextPrimary,
    secondaryFixed = BacalahColors.Ink800,
    secondaryFixedDim = BacalahColors.Ink900,
    onSecondaryFixed = BacalahColors.TextPrimary,
    onSecondaryFixedVariant = BacalahColors.TextSecondary,
    tertiary = BacalahColors.EmberBright,
    onTertiary = BacalahColors.OnEmber,
    tertiaryContainer = BacalahColors.TealBloom,
    onTertiaryContainer = BacalahColors.TextPrimary,
    tertiaryFixed = BacalahColors.Ink800,
    tertiaryFixedDim = BacalahColors.Ink900,
    onTertiaryFixed = BacalahColors.TextPrimary,
    onTertiaryFixedVariant = BacalahColors.TextSecondary,
    background = BacalahColors.Ink950,
    onBackground = BacalahColors.TextPrimary,
    surface = BacalahColors.Ink900,
    onSurface = BacalahColors.TextPrimary,
    surfaceVariant = BacalahColors.Ink800,
    onSurfaceVariant = BacalahColors.TextSecondary,
    surfaceContainerLowest = BacalahColors.Ink950,
    surfaceContainerLow = BacalahColors.Ink900,
    surfaceContainer = BacalahColors.Ink900,
    surfaceContainerHigh = BacalahColors.Ink800,
    surfaceContainerHighest = BacalahColors.Ink800,
    surfaceBright = BacalahColors.Ink800,
    surfaceDim = BacalahColors.Ink950,
    inverseSurface = BacalahColors.Ink800,
    inverseOnSurface = BacalahColors.TextPrimary,
    error = BacalahColors.EmberBright,
    onError = BacalahColors.OnEmber,
    errorContainer = Color(0xFF5C1A10),
    onErrorContainer = BacalahColors.TextPrimary,
    outline = BacalahColors.Hairline,
    outlineVariant = BacalahColors.Hairline,
    scrim = Color.Black,
    surfaceTint = Color.Transparent,
)

@Composable
fun BacalahTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BacalahDarkColorScheme,
        typography = BacalahTypography,
        content = content,
    )
}

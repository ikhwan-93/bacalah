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
    secondary = BacalahColors.EmberBright,
    onSecondary = BacalahColors.OnEmber,
    secondaryContainer = BacalahColors.Ink800,
    onSecondaryContainer = BacalahColors.TextPrimary,
    tertiary = BacalahColors.EmberBright,
    onTertiary = BacalahColors.OnEmber,
    tertiaryContainer = BacalahColors.TealBloom,
    onTertiaryContainer = BacalahColors.TextPrimary,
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
    outline = BacalahColors.Hairline,
    outlineVariant = BacalahColors.Hairline,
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

package fr.galaxie.quarrel.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = QuarrelOlive,
    onPrimary = QuarrelOliveInk,
    primaryContainer = QuarrelOliveContainer,
    onPrimaryContainer = QuarrelOliveOnContainer,
    secondary = QuarrelCyan,
    onSecondary = Color(0xFF071920),
    secondaryContainer = Color(0xFF162830),
    onSecondaryContainer = Color(0xFFA7D4E4),
    tertiary = CyberEmerald,
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    outline = ObsidianCardBorder,
    error = WarmCoral,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E7C8),
    onPrimaryContainer = Color(0xFF1C1E10),
    secondary = LightSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEEF5),
    onSecondaryContainer = Color(0xFF0E3544),
    tertiary = CyberEmeraldDark,
    background = LightBg,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = Color(0xFFD0D5C5),
    error = Color(0xFFDC2626),
    onError = Color.White
)

val QuarrelShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(34.dp)
)

@Composable
fun QuarrelTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = QuarrelTypography,
        shapes = QuarrelShapes,
        content = content
    )
}

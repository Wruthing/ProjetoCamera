package br.com.projetocamera.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Brand amber of the project (D10). */
val Amber = Color(0xFFE8A33D)

/**
 * Fixed scheme derived from amber E8A33D. Used always in Studio, Camera and Photo so the
 * preview is never tinted by wallpaper colors.
 */
val DarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFFFB955),
    onPrimary = Color(0xFF462A00),
    primaryContainer = Color(0xFF643F00),
    onPrimaryContainer = Color(0xFFFFDDB4),
    secondary = Color(0xFF8DD0F5),
    onSecondary = Color(0xFF003549),
    secondaryContainer = Color(0xFF004D68),
    onSecondaryContainer = Color(0xFFC3E8FF),
    tertiary = Color(0xFFFFB4A1),
    onTertiary = Color(0xFF5C1A0B),
    tertiaryContainer = Color(0xFF7B2F1E),
    onTertiaryContainer = Color(0xFFFFDAD1),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F0D0A),
    onBackground = Color(0xFFEDE1D6),
    surface = Color(0xFF0F0D0A),
    onSurface = Color(0xFFEDE1D6),
    surfaceVariant = Color(0xFF4F4539),
    onSurfaceVariant = Color(0xFFD3C4B4),
    surfaceContainerLowest = Color(0xFF0A0806),
    surfaceContainerLow = Color(0xFF181511),
    surfaceContainer = Color(0xFF1D1914),
    surfaceContainerHigh = Color(0xFF28231E),
    surfaceContainerHighest = Color(0xFF332E28),
    surfaceBright = Color(0xFF3B3630),
    surfaceDim = Color(0xFF0F0D0A),
    outline = Color(0xFF9C8F80),
    outlineVariant = Color(0xFF4F4539),
    inverseSurface = Color(0xFFEDE1D6),
    inverseOnSurface = Color(0xFF352F29),
    inversePrimary = Color(0xFF835400),
)

val LightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF835400),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDB4),
    onPrimaryContainer = Color(0xFF2A1800),
    secondary = Color(0xFF00658A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC3E8FF),
    onSecondaryContainer = Color(0xFF001E2C),
    tertiary = Color(0xFF9A4532),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDAD1),
    onTertiaryContainer = Color(0xFF3D0600),
    background = Color(0xFFFFF8F4),
    onBackground = Color(0xFF201B15),
    surface = Color(0xFFFFF8F4),
    onSurface = Color(0xFF201B15),
    surfaceVariant = Color(0xFFF0E0CF),
    onSurfaceVariant = Color(0xFF4F4539),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFBF2EA),
    surfaceContainer = Color(0xFFF5ECE4),
    surfaceContainerHigh = Color(0xFFEFE6DE),
    surfaceContainerHighest = Color(0xFFE9E1D9),
    outline = Color(0xFF817567),
    outlineVariant = Color(0xFFD3C4B4),
)

val Inter: FontFamily = FontFamily(
    listOf(300, 400, 500, 600, 700, 800).map { w ->
        Font(R.font.inter_variable, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    },
)

private fun t(size: Int, line: Int, weight: Int, tracking: Double = 0.0) =
    TextStyle(fontFamily = Inter, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight), letterSpacing = tracking.sp)

val AppTypography = Typography(
    displayLarge = t(57, 64, 400, -0.25),
    displayMedium = t(45, 52, 400),
    displaySmall = t(36, 44, 500),
    headlineLarge = t(32, 40, 600),
    headlineMedium = t(28, 36, 600),
    headlineSmall = t(24, 32, 600),
    titleLarge = t(22, 28, 600),
    titleMedium = t(16, 24, 600, 0.1),
    titleSmall = t(14, 20, 600, 0.1),
    bodyLarge = t(16, 24, 400, 0.2),
    bodyMedium = t(14, 20, 400, 0.15),
    bodySmall = t(12, 16, 400, 0.2),
    labelLarge = t(14, 20, 600, 0.1),
    labelMedium = t(12, 16, 600, 0.3),
    labelSmall = t(11, 16, 500, 0.3),
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

enum class ThemeMode { DARK, SYSTEM }

/**
 * App theme: Material 3 Expressive with the expressive motion scheme (D10).
 * [mode] DARK for immersive screens (Studio, Camera, Photo); SYSTEM elsewhere (Gallery, More, Home).
 * [dynamic] uses wallpaper colors, only allowed outside the color-critical screens.
 */
@Composable
fun ProjetoCameraTheme(mode: ThemeMode = ThemeMode.DARK, dynamic: Boolean = false, content: @Composable () -> Unit) {
    val dark = mode == ThemeMode.DARK || isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        dynamic && mode == ThemeMode.SYSTEM -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> DarkScheme
        else -> LightScheme
    }
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        shapes = AppShapes,
        typography = AppTypography,
        content = content,
    )
}

/** Spacing tokens (4 dp grid). */
object Spacing {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

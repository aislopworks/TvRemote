package io.github.aislopworks.tvremote.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

val Amber = Color(0xFFFFB547)
val Coral = Color(0xFFFF7A59)
val PowerRed = Color(0xFFE5484D)
private val Night = Color(0xFF0E1016)
private val Ink = Color(0xFF161A24)

private val Colors = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF2A1700),
    primaryContainer = Color(0xFF4A3000),
    onPrimaryContainer = Color(0xFFFFDDB0),
    secondary = Color(0xFF8AB4FF),
    onSecondary = Color(0xFF002E6B),
    secondaryContainer = Color(0xFF1F2A40),
    onSecondaryContainer = Color(0xFFD6E3FF),
    background = Night,
    onBackground = Color(0xFFECEEF4),
    surface = Night,
    onSurface = Color(0xFFECEEF4),
    surfaceVariant = Color(0xFF242A36),
    onSurfaceVariant = Color(0xFFA9B0C0),
    surfaceContainerLow = Color(0xFF141821),
    surfaceContainer = Color(0xFF191E29),
    surfaceContainerHigh = Color(0xFF212736),
    surfaceContainerHighest = Color(0xFF2A3142),
    outlineVariant = Color(0xFF2E3546),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF690005),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = t.labelSmall.copy(fontWeight = FontWeight.Medium),
    )
}

/** Soft glow at the top fading into near-black: gives every screen some depth. */
val AppBackground: Brush = Brush.verticalGradient(
    0f to Color(0xFF1C2333),
    0.45f to Ink,
    1f to Night,
)

/** Warm gradient for the main action (the OK button). */
val AccentBrush: Brush = Brush.linearGradient(listOf(Amber, Coral))

/** Faint edge that makes dark buttons read as raised glass. */
val GlassBorder = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun clearTopBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = Color.Transparent,
    scrolledContainerColor = Color.Transparent,
)

/** Always dark: it's mostly used in a dark bedroom. */
@Composable
fun TvRemoteTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, shapes = AppShapes, typography = AppTypography) {
        // Screens draw on a transparent background over the gradient, so set the default text
        // and icon colour here; otherwise anything outside a Surface falls back to black.
        CompositionLocalProvider(LocalContentColor provides Colors.onBackground, content = content)
    }
}

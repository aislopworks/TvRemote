package io.github.aislopworks.tvremote.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Amber = Color(0xFFF4B860)
private val Night = Color(0xFF12141A)
private val Slate = Color(0xFF1E2A3A)

private val Colors = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF2A1C00),
    primaryContainer = Color(0xFF5C4100),
    onPrimaryContainer = Color(0xFFFFDEA8),
    secondary = Color(0xFF9FC4E8),
    onSecondary = Color(0xFF00324F),
    secondaryContainer = Slate,
    onSecondaryContainer = Color(0xFFD4E6F7),
    background = Night,
    onBackground = Color(0xFFE6E2D9),
    surface = Night,
    onSurface = Color(0xFFE6E2D9),
    surfaceVariant = Color(0xFF262A33),
    onSurfaceVariant = Color(0xFFC4C6CF),
    surfaceContainer = Color(0xFF1B1E25),
    surfaceContainerHigh = Color(0xFF242832),
    surfaceContainerHighest = Color(0xFF2E333E),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

/** Always dark: it's mostly used in a dark bedroom. */
@Composable
fun TvRemoteTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}

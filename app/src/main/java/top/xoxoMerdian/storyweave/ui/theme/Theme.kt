package top.xoxoMerdian.storyweave.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFA2D3AF),
    onPrimary = Color(0xFF173D29),
    background = Color.Black,
    onBackground = NightInk,
    surface = Color(0xFF101612),
    onSurface = NightInk,
    surfaceVariant = Color(0xFF222D25),
    onSurfaceVariant = Color(0xFFC1CCBE),
    outlineVariant = Color(0xFF323C33),
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF306046),
    onPrimary = Color.White,
    background = Paper,
    onBackground = Ink,
    surface = Color(0xFFFFFCF6),
    onSurface = Ink,
    surfaceVariant = Color(0xFFE7ECE0),
    onSurfaceVariant = Color(0xFF4C594F),
    outlineVariant = Color(0xFFDADDD3),
)

@Composable
fun StoryWeaveTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        content = content,
    )
}

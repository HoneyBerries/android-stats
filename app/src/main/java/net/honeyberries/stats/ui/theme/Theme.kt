package net.honeyberries.stats.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = Indigo80,
    onPrimary = Color(0xFF1B1A5E),
    secondary = Teal80,
    tertiary = Rose80,
    background = DarkBackground,
    surface = DarkBackground,
    surfaceContainer = DarkCard,
    surfaceContainerHigh = DarkCard,
    surfaceVariant = DarkTrack,
    onSurfaceVariant = Color(0xFFC3C1DE),
    primaryContainer = Color(0xFF3A3994),
    onPrimaryContainer = Color(0xFFE2E0FF),
)

private val LightColorScheme = lightColorScheme(
    primary = Indigo40,
    secondary = Teal40,
    tertiary = Rose40,
    background = LightBackground,
    surface = LightBackground,
    surfaceContainer = LightCard,
    surfaceContainerHigh = LightCard,
    surfaceVariant = LightTrack,
    onSurfaceVariant = Color(0xFF4B4966),
    primaryContainer = Color(0xFFE0DFFF),
    onPrimaryContainer = Color(0xFF1B1A5E),
)

@Composable
fun StatsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Wallpaper-based colour (Android 12+). Off by default: it often gives a plain grey look.
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
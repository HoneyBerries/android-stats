package net.honeyberries.stats.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import net.honeyberries.stats.settings.Palette
import androidx.compose.ui.platform.LocalContext

/**
 * Builds a Material colour scheme from a palette, in light or dark mode.
 *
 * @param palette the palette to build the scheme from.
 * @param dark true for the dark scheme, false for the light one.
 * @return the colour scheme for that palette and mode.
 */
private fun colorSchemeFor(palette: Palette, dark: Boolean): ColorScheme {
    val c = paletteColors(palette)
    return if (dark) {
        darkColorScheme(
            primary = c.primaryDark,
            onPrimary = mix(c.primaryDark, Color.Black, 0.8f),
            secondary = c.secondaryDark,
            tertiary = c.tertiaryDark,
            background = c.darkBackground,
            surface = c.darkBackground,
            surfaceContainer = c.darkCard,
            surfaceContainerHigh = c.darkCard,
            surfaceVariant = c.darkTrack,
            onSurfaceVariant = mix(c.darkTrack, Color.White, 0.75f),
            primaryContainer = mix(c.primaryDark, Color.Black, 0.6f),
            onPrimaryContainer = mix(c.primaryDark, Color.White, 0.6f),
        )
    } else {
        lightColorScheme(
            primary = c.primaryLight,
            secondary = c.secondaryLight,
            tertiary = c.tertiaryLight,
            background = c.lightBackground,
            surface = c.lightBackground,
            surfaceContainer = LightCard,
            surfaceContainerHigh = LightCard,
            surfaceVariant = c.lightTrack,
            onSurfaceVariant = mix(c.lightTrack, Color.Black, 0.72f),
            primaryContainer = mix(c.primaryLight, Color.White, 0.8f),
            onPrimaryContainer = mix(c.primaryLight, Color.Black, 0.6f),
        )
    }
}

/**
 * Wraps the app content in the app's Material theme. On Android 12 and newer,
 * the Wallpaper palette uses the device's dynamic colours.
 *
 * @param darkTheme true to use the dark colour scheme. Defaults to the system setting.
 * @param palette the colour palette the user chose.
 * @param content the app content to draw inside the theme.
 */
@Composable
fun StatsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    palette: Palette = Palette.INDIGO,
    content: @Composable () -> Unit
) {
    val colorScheme = if (palette == Palette.WALLPAPER && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // Wallpaper-based colour (Android 12+).
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        colorSchemeFor(palette, darkTheme)
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}

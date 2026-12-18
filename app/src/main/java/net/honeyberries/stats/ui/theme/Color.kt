package net.honeyberries.stats.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import net.honeyberries.stats.settings.Palette

/**
 * The base colours that define one palette. The rest of the colour scheme
 * (containers, text colours) is derived from these in Theme.kt.
 *
 * @property primaryLight main accent colour in light mode.
 * @property primaryDark main accent colour in dark mode.
 * @property secondaryLight secondary accent colour in light mode.
 * @property secondaryDark secondary accent colour in dark mode.
 * @property tertiaryLight third accent colour in light mode.
 * @property tertiaryDark third accent colour in dark mode.
 * @property lightBackground page background in light mode.
 * @property lightTrack background of gauges and charts in light mode.
 * @property darkBackground page background in dark mode.
 * @property darkCard card colour in dark mode.
 * @property darkTrack background of gauges and charts in dark mode.
 */
class PaletteColors(
    val primaryLight: Color, val primaryDark: Color,
    val secondaryLight: Color, val secondaryDark: Color,
    val tertiaryLight: Color, val tertiaryDark: Color,
    val lightBackground: Color, val lightTrack: Color,
    val darkBackground: Color, val darkCard: Color, val darkTrack: Color,
)

/** The white card colour used in light mode. */
val LightCard = Color(0xFFFFFFFF)

/**
 * Returns the colours for a palette. Wallpaper has no colours of its own,
 * so it falls back to Indigo.
 *
 * @param palette the palette the user chose.
 * @return the base colours for that palette.
 */
fun paletteColors(palette: Palette): PaletteColors = when (palette) {
    Palette.OCEAN -> PaletteColors(
        Color(0xFF0277BD), Color(0xFF8FD0FF), Color(0xFF00897B), Color(0xFF6FDCCB), Color(0xFF5C6BC0), Color(0xFFB4BEFF),
        Color(0xFFECF5FB), Color(0xFFD6E8F4), Color(0xFF07121C), Color(0xFF122434), Color(0xFF223A50),
    )
    Palette.FOREST -> PaletteColors(
        Color(0xFF2E7D32), Color(0xFF95DB9A), Color(0xFF8D6E00), Color(0xFFE6C75A), Color(0xFF00796B), Color(0xFF6FDCCB),
        Color(0xFFEFF6EC), Color(0xFFDCEAD6), Color(0xFF0A130B), Color(0xFF162517), Color(0xFF26402A),
    )
    Palette.SUNSET -> PaletteColors(
        Color(0xFFE65100), Color(0xFFFFB783), Color(0xFFC2185B), Color(0xFFFFB0CB), Color(0xFFF9A825), Color(0xFFFFD866),
        Color(0xFFFFF3EA), Color(0xFFF8DFCC), Color(0xFF17100B), Color(0xFF2A1C14), Color(0xFF45301F),
    )
    Palette.ROSE -> PaletteColors(
        Color(0xFFD6336C), Color(0xFFFFB0CB), Color(0xFF8E24AA), Color(0xFFE6B3F2), Color(0xFFEF6C00), Color(0xFFFFB783),
        Color(0xFFFCEFF4), Color(0xFFF4DAE5), Color(0xFF160A10), Color(0xFF2A1520), Color(0xFF45243A),
    )
    Palette.GRAPHITE -> PaletteColors(
        Color(0xFF455A64), Color(0xFFB0C4CE), Color(0xFF6D6D6D), Color(0xFFC8C8C8), Color(0xFF5D7B89), Color(0xFFA9CBDA),
        Color(0xFFF1F2F3), Color(0xFFDFE2E4), Color(0xFF0F1011), Color(0xFF1C1E20), Color(0xFF303336),
    )
    // Indigo is the default (and the fallback for WALLPAPER).
    else -> PaletteColors(
        Color(0xFF5B5BD6), Color(0xFFB9B8FF), Color(0xFF00897B), Color(0xFF6FDCCB), Color(0xFFD6336C), Color(0xFFFFB0CB),
        Color(0xFFF1F0FB), Color(0xFFE3E1F5), Color(0xFF0D0C18), Color(0xFF1A1930), Color(0xFF2E2C4A),
    )
}

/**
 * Blends two colours together. Used to derive container and text colours.
 *
 * @param base the starting colour.
 * @param c the colour to blend in.
 * @param amount how much of [c] to use, from 0 (only [base]) to 1 (only [c]).
 * @return the blended colour.
 */
fun mix(base: Color, c: Color, amount: Float): Color = lerp(base, c, amount)

package com.voidphantoms.ping.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Ping's "After Hours" palette.
 * A quiet graphite foundation, mineral blue-violet as the signature, and a muted
 * sea-glass secondary. The supplied artwork carries the brighter colour; the UI
 * stays deliberately restrained so conversations remain the visual focus.
 */
object PingThemeColors {
    val Background = Color(0xFF0E1112)       // warm graphite
    val Surface = Color(0xFF171C1E)          // raised panels
    val Surface2 = Color(0xFF20282B)         // input and secondary panels
    val Border = Color(0xFF303A3D)           // low-contrast separators
    val Purple = Color(0xFF929BD2)           // mineral periwinkle; primary accent
    val PurpleBright = Color(0xFFBBC2E8)     // selected labels / high emphasis
    val Blue = Color(0xFF78AEB2)             // sea-glass teal, used sparingly
    val Mint = Color(0xFF83B7A5)             // positive presence / live state
    val Coral = Color(0xFFD18E79)            // destructive / caution state
    val Text = Color(0xFFF0EEE8)             // warm near-white
    val Muted = Color(0xFFA4AAA6)            // secondary copy
    val Outgoing = Color(0xFF263B43)         // slate-teal outgoing bubble
    val OnAccent = Color(0xFF15191B)
}

@Composable
fun PingTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = PingThemeColors.Purple,
        onPrimary = PingThemeColors.OnAccent,
        secondary = PingThemeColors.Blue,
        onSecondary = PingThemeColors.OnAccent,
        background = PingThemeColors.Background,
        onBackground = PingThemeColors.Text,
        surface = PingThemeColors.Surface,
        onSurface = PingThemeColors.Text,
        surfaceVariant = PingThemeColors.Surface2,
        onSurfaceVariant = PingThemeColors.Muted,
        outline = PingThemeColors.Border,
        error = PingThemeColors.Coral
    )
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, content = content)
}

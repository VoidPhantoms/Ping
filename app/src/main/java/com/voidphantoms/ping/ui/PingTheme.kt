package com.voidphantoms.ping.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Ping's Violet Liquid Glass system.
 * Adapted from the visual language in the user's ForgeHouse website:
 * near-black base, white/grey typography, single violet accent, soft liquid light,
 * glass-like cards and pill-shaped controls. No gym content or branding is used.
 */
object PingThemeColors {
    val Background = Color(0xFF0A0A0A)
    val BackgroundRaised = Color(0xFF121214)
    val Surface = Color(0xE6121217)
    val Surface2 = Color(0xF01A1A21)
    val Glass = Color(0xB3111118)
    val Border = Color.White.copy(alpha = 0.14f)
    val Purple = Color(0xFF7C4DFF)
    val PurpleBright = Color(0xFFB9A2FF)
    val Blue = Color(0xFFA78BFF)
    val Mint = Color(0xFF83D4B2)
    val Coral = Color(0xFFFF746E)
    val Text = Color(0xFFFFFFFF)
    val Muted = Color.White.copy(alpha = 0.64f)
    val MutedSoft = Color.White.copy(alpha = 0.43f)
    val Outgoing = Color(0xFF251C3D)
    val OnAccent = Color(0xFFFFFFFF)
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
        surface = PingThemeColors.BackgroundRaised,
        onSurface = PingThemeColors.Text,
        surfaceVariant = PingThemeColors.Surface2,
        onSurfaceVariant = PingThemeColors.Muted,
        outline = PingThemeColors.Border,
        error = PingThemeColors.Coral
    )
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, content = content)
}

/**
 * Native low-cost version of the ForgeHouse liquid backdrop.
 * It uses two slowly drifting radial light fields rather than shipping the web
 * app's WebGL shader/cursor effects into a phone. The background stays subtle
 * behind text and messages and adds no dependency.
 */
@Composable
fun PingAmbientBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val transition = rememberInfiniteTransition(label = "pingLiquidBackdrop")
    val driftA by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(22_000, easing = LinearEasing), repeatMode = androidx.compose.animation.core.RepeatMode.Reverse),
        label = "liquidDriftA"
    )
    val driftB by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(28_000, easing = LinearEasing), repeatMode = androidx.compose.animation.core.RepeatMode.Reverse),
        label = "liquidDriftB"
    )

    Box(modifier.background(PingThemeColors.Background)) {
        Canvas(Modifier.fillMaxSize()) {
            val span = maxOf(size.width, size.height)
            val radiusA = span * 0.78f
            val centerA = Offset(size.width * (0.76f + driftA * 0.10f), size.height * (0.10f + driftA * 0.14f))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(PingThemeColors.Purple.copy(alpha = 0.22f), PingThemeColors.Purple.copy(alpha = 0.07f), Color.Transparent),
                    center = centerA,
                    radius = radiusA
                ),
                radius = radiusA,
                center = centerA
            )

            val radiusB = span * 0.72f
            val centerB = Offset(size.width * (0.14f + driftB * 0.08f), size.height * (0.78f - driftB * 0.12f))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(PingThemeColors.Blue.copy(alpha = 0.13f), PingThemeColors.Purple.copy(alpha = 0.045f), Color.Transparent),
                    center = centerB,
                    radius = radiusB
                ),
                radius = radiusB,
                center = centerB
            )

            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.02f), Color.Transparent, Color.Black.copy(alpha = 0.24f))
                )
            )
        }
        content()
    }
}

/** A reusable translucent panel inspired by the source site's glass cards. */
fun Modifier.pingGlass(
    shape: Shape = RoundedCornerShape(26.dp),
    elevated: Boolean = true
): Modifier {
    val fill = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.095f),
            Color.White.copy(alpha = 0.035f),
            PingThemeColors.Purple.copy(alpha = 0.035f)
        )
    )
    return this
        .then(if (elevated) Modifier.shadow(18.dp, shape, clip = false) else Modifier)
        .clip(shape)
        .background(fill)
        .border(1.dp, PingThemeColors.Border, shape)
}

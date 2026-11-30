package io.github.chinmay28.countroster.phone.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * The web client's design tokens (apps/web/src/styles.css `:root` and its
 * `prefers-color-scheme: dark` block), mirrored so the phone app reads like
 * the web app: the same surfaces, ink, teal primary and 12 px radius.
 */
@Immutable
data class Tokens(
    val bg: Color,
    val surface: Color,
    val text: Color,
    val muted: Color,
    val border: Color,
    val primary: Color = Color(0xFF4ECDC4),
    val primaryInk: Color = Color(0xFF06403B),
    val danger: Color = Color(0xFFEF4444),
    val warnBg: Color,
    val warnInk: Color,
    /** The PWA's theme_color — the brand mark's backdrop. */
    val ink: Color = Color(0xFF1F2933),
)

val LightTokens = Tokens(
    bg = Color(0xFFFAFAFA), surface = Color(0xFFFFFFFF), text = Color(0xFF1A1A1A),
    muted = Color(0xFF6B7280), border = Color(0xFFE5E7EB),
    warnBg = Color(0xFFFEF3C7), warnInk = Color(0xFF92400E),
)

val DarkTokens = Tokens(
    bg = Color(0xFF18181B), surface = Color(0xFF232327), text = Color(0xFFF4F4F5),
    muted = Color(0xFFA1A1AA), border = Color(0xFF3F3F46),
    warnBg = Color(0xFF422006), warnInk = Color(0xFFFCD34D),
)

val LocalTokens = staticCompositionLocalOf { LightTokens }

/** ui-monospace — the web uses it for the version line and other figures. */
val Mono = FontFamily.Monospace
val MonoStyle = TextStyle(fontFamily = Mono)

@Composable
fun CountRosterTheme(content: @Composable () -> Unit) {
    val t = if (isSystemInDarkTheme()) DarkTokens else LightTokens
    val scheme = (if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()).copy(
        primary = t.primary, onPrimary = t.primaryInk,
        primaryContainer = t.primary, onPrimaryContainer = t.primaryInk,
        secondary = t.primary, onSecondary = t.primaryInk,
        secondaryContainer = t.primary.copy(alpha = 0.18f), onSecondaryContainer = t.text,
        background = t.bg, onBackground = t.text,
        surface = t.surface, onSurface = t.text,
        surfaceVariant = t.bg, onSurfaceVariant = t.muted,
        surfaceContainer = t.surface, surfaceContainerHigh = t.surface, surfaceContainerHighest = t.surface,
        surfaceContainerLow = t.surface, surfaceContainerLowest = t.surface,
        outline = t.border, outlineVariant = t.border,
        error = t.danger, onError = Color.White,
    )
    val radius = RoundedCornerShape(12.dp)
    CompositionLocalProvider(LocalTokens provides t) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = Shapes(small = radius, medium = radius, large = radius, extraSmall = RoundedCornerShape(8.dp)),
            typography = Typography(),
            content = content,
        )
    }
}

/** A tracker's own colour, parsed from its hex (#4ECDC4); the default grey otherwise. */
fun hexColor(hex: String?, fallback: Color = Color(0xFF888888)): Color {
    val rgb = io.github.chinmay28.countroster.core.ui.Colors.parseHex(hex ?: return fallback) ?: return fallback
    return Color(rgb[0], rgb[1], rgb[2])
}

/** Readable ink on [hex] — core's readableInk, as a Compose colour. */
fun inkOn(hex: String?): Color = hexColor(io.github.chinmay28.countroster.core.ui.Colors.readableInk(hex ?: "#888888"))

package widder.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import widder.core.HexColor
import widder.core.ResolvedThemeSpec
import widder.core.ThemeResolver
import widder.core.ThemeSettings

/**
 * Default / semantic palette constants.
 * Path colours (`cards`, `chords`, `practice`) are overridden dynamically via [LocalWidderColors],
 * while rating/status colours remain consistent across themes.
 */
object Palette {
    val cards = Color(0xFFF2A541)
    val cardsDark = Color(0xFFB8741A)
    val chords = Color(0xFF3FB8A6)
    val chordsDark = Color(0xFF1F8A7A)
    val practice = Color(0xFF9B6DD6)
    val again = Color(0xFFE5484D)
    val hard = Color(0xFFE8963D)
    val good = Color(0xFF46A758)
    val easy = Color(0xFF3E8ED0)
    val newCount = Color(0xFF3E8ED0)
    val learnCount = Color(0xFFE5484D)
    val reviewCount = Color(0xFF46A758)
}

/**
 * Dynamic Widder colour tokens provided via [LocalWidderColors] to all composables.
 */
@Immutable
data class WidderColors(
    val cards: Color,
    val cardsDark: Color,
    val chords: Color,
    val chordsDark: Color,
    val practice: Color,
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val panelAlpha: Float,
    val panelBorder: Color,
    val isDark: Boolean,
)

private fun ResolvedThemeSpec.toWidderColors(): WidderColors = WidderColors(
    cards = Color(cards),
    cardsDark = Color(cardsDark),
    chords = Color(chords),
    chordsDark = Color(chordsDark),
    practice = Color(practice),
    backgroundTop = Color(backgroundTop),
    backgroundBottom = Color(backgroundBottom),
    panelAlpha = panelAlpha,
    panelBorder = Color(panelBorder),
    isDark = isDark,
)

val LocalWidderColors = staticCompositionLocalOf {
    ThemeResolver.resolve(ThemeSettings(), systemDark = true).toWidderColors()
}

/** Returns crisp white or near-black ink depending on which has higher WCAG contrast over [color]. */
fun contrastOn(color: Color): Color {
    // Convert Compose Color (sRGB) to 32-bit ARGB Long and use HexColor.contrastOn.
    val argb = color.toArgb().toLong() and 0xFFFFFFFFL
    return Color(HexColor.contrastOn(argb))
}

@Composable
fun WidderTheme(theme: ThemeSettings = ThemeSettings(), content: @Composable () -> Unit) {
    val spec = ThemeResolver.resolve(theme, isSystemInDarkTheme())
    val widderColors = spec.toWidderColors()

    // Panel surface carries the configured alpha so translucent themes (like Feuer) let the backdrop shine through.
    val surfaceColor = Color(spec.surface).copy(alpha = spec.panelAlpha)
    val scheme = if (spec.isDark) {
        darkColorScheme(
            primary = widderColors.cards,
            onPrimary = Color(spec.onPrimary),
            secondary = widderColors.chords,
            onSecondary = Color(spec.onSecondary),
            background = Color(spec.background),
            onBackground = Color(spec.onBackground),
            surface = surfaceColor,
            onSurface = Color(spec.onSurface),
            surfaceVariant = Color(spec.surfaceVariant),
            onSurfaceVariant = Color(spec.onSurfaceVariant),
            surfaceContainer = Color(spec.surfaceContainer),
            surfaceContainerHigh = Color(spec.surfaceContainerHigh),
            surfaceContainerHighest = Color(spec.surfaceContainerHighest),
            outline = Color(spec.outline),
            outlineVariant = Color(spec.outlineVariant),
            error = Color(spec.error),
        )
    } else {
        lightColorScheme(
            primary = widderColors.cards,
            onPrimary = Color(spec.onPrimary),
            secondary = widderColors.chords,
            onSecondary = Color(spec.onSecondary),
            background = Color(spec.background),
            onBackground = Color(spec.onBackground),
            surface = surfaceColor,
            onSurface = Color(spec.onSurface),
            surfaceVariant = Color(spec.surfaceVariant),
            onSurfaceVariant = Color(spec.onSurfaceVariant),
            surfaceContainer = Color(spec.surfaceContainer),
            surfaceContainerHigh = Color(spec.surfaceContainerHigh),
            surfaceContainerHighest = Color(spec.surfaceContainerHighest),
            outline = Color(spec.outline),
            outlineVariant = Color(spec.outlineVariant),
            error = Color(spec.error),
        )
    }

    CompositionLocalProvider(LocalWidderColors provides widderColors) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/**
 * Deep night-sky theme used by the hands-on play path and its stations so switching to the play
 * path visibly dims the mood regardless of the user's global theme (including Light or Fire).
 */
@Composable
fun NightPlayTheme(content: @Composable () -> Unit) {
    val bg = Color(0xFF080B16)
    val bgTop = Color(0xFF0A0F24)
    val bgBottom = Color(0xFF050710)
    val surface = Color(0xFF111629)
    val onSurface = Color(0xFFF2F5FC)
    val widderColors = WidderColors(
        cards = Color(0xFFF4B956),
        cardsDark = Color(0xFFBA8425),
        chords = Color(0xFF4FD1C5),
        chordsDark = Color(0xFF28968C),
        practice = Color(0xFF9C82F2),
        backgroundTop = bgTop,
        backgroundBottom = bgBottom,
        panelAlpha = 1f,
        panelBorder = Color(0x334B5A87),
        isDark = true,
    )
    val scheme = darkColorScheme(
        primary = widderColors.cards,
        onPrimary = contrastOn(widderColors.cards),
        secondary = widderColors.chords,
        onSecondary = contrastOn(widderColors.chords),
        background = bg,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = Color(0xFF182038),
        onSurfaceVariant = Color(0xFFA5B1CC),
        surfaceContainer = Color(0xFF12182D),
        surfaceContainerHigh = Color(0xFF19213C),
        surfaceContainerHighest = Color(0xFF242E50),
        outline = Color(0xFF435075),
        outlineVariant = Color(0xFF283252),
        error = Palette.again,
    )
    CompositionLocalProvider(
        LocalWidderColors provides widderColors,
        LocalContentColor provides onSurface,
    ) {
        MaterialTheme(colorScheme = scheme) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(bgTop, Color(0xFF0D1122), bgBottom)),
                ),
            ) { content() }
        }
    }
}

/**
 * Warm twilight-cosmos theme for the third Notenlesen path (ear-only listening game),
 * clearly distinct from both the bright quiz path and the deep-blue night play path.
 */
@Composable
fun EarPlayTheme(content: @Composable () -> Unit) {
    val bg = Color(0xFF12091E)
    val bgTop = Color(0xFF1A0E2C)
    val bgBottom = Color(0xFF090412)
    val surface = Color(0xFF1F1233)
    val onSurface = Color(0xFFF7F3FC)
    val widderColors = WidderColors(
        cards = Color(0xFFF5B84B),
        cardsDark = Color(0xFFB88424),
        chords = Color(0xFFE57BA6),
        chordsDark = Color(0xFFB24E79),
        practice = Color(0xFFA78BFA),
        backgroundTop = bgTop,
        backgroundBottom = bgBottom,
        panelAlpha = 1f,
        panelBorder = Color(0x338A5DA8),
        isDark = true,
    )
    val scheme = darkColorScheme(
        primary = widderColors.cards,
        onPrimary = contrastOn(widderColors.cards),
        secondary = widderColors.chords,
        onSecondary = contrastOn(widderColors.chords),
        background = bg,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = Color(0xFF281840),
        onSurfaceVariant = Color(0xFFBFB4D4),
        surfaceContainer = Color(0xFF190F2B),
        surfaceContainerHigh = Color(0xFF25173B),
        surfaceContainerHighest = Color(0xFF342252),
        outline = Color(0xFF5D457E),
        outlineVariant = Color(0xFF3A2856),
        error = Palette.again,
    )
    CompositionLocalProvider(
        LocalWidderColors provides widderColors,
        LocalContentColor provides onSurface,
    ) {
        MaterialTheme(colorScheme = scheme) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(bgTop, Color(0xFF160B26), bgBottom)),
                ),
            ) { content() }
        }
    }
}

/**
 * Full-screen vertical gradient backdrop drawn behind all screens so translucent panels
 * (e.g. the Feuer theme) reveal the warm background consistently everywhere in the app.
 */
@Composable
fun AppBackdrop(modifier: Modifier = Modifier) {
    val colors = LocalWidderColors.current
    val bg = MaterialTheme.colorScheme.background
    Canvas(modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(colors.backgroundTop, bg, colors.backgroundBottom)))
    }
}

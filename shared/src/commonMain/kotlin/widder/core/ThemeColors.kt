package widder.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure Kotlin hex colour parsing, formatting, and WCAG contrast / alpha-compositing utilities.
 * Keeping this in `widder.core` avoids Compose dependencies so it can be unit-tested in `commonTest`.
 */
object HexColor {

    /**
     * Parses a hex colour string into a 32-bit ARGB [Long] (`0xAARRGGBB`).
     * Supports `#RGB`, `#ARGB`, `#RRGGBB`, `#AARRGGBB`, with optional `#` or `0x` prefix.
     * Returns `null` if the input is not a valid hex colour.
     */
    fun parse(input: String): Long? {
        val trimmed = input.trim()
        val raw = when {
            trimmed.startsWith("#") -> trimmed.substring(1)
            trimmed.startsWith("0x", ignoreCase = true) -> trimmed.substring(2)
            else -> trimmed
        }
        if (raw.isEmpty() || raw.any { it.digitToIntOrNull(16) == null }) return null
        return when (raw.length) {
            3 -> {
                val r = raw[0].digitToInt(16) * 17L
                val g = raw[1].digitToInt(16) * 17L
                val b = raw[2].digitToInt(16) * 17L
                (0xFFL shl 24) or (r shl 16) or (g shl 8) or b
            }
            4 -> {
                val a = raw[0].digitToInt(16) * 17L
                val r = raw[1].digitToInt(16) * 17L
                val g = raw[2].digitToInt(16) * 17L
                val b = raw[3].digitToInt(16) * 17L
                (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            6 -> 0xFF000000L or raw.toLong(16)
            8 -> raw.toLong(16)
            else -> null
        }
    }

    /** Formats a 32-bit ARGB [Long] as uppercase `#RRGGBB` or `#AARRGGBB`. */
    fun format(argb: Long, includeAlphaIfOpaque: Boolean = false): String {
        val a = alpha(argb)
        val r = red(argb)
        val g = green(argb)
        val b = blue(argb)
        fun hex2(v: Int): String = v.toString(16).uppercase().padStart(2, '0')
        return if (a == 255 && !includeAlphaIfOpaque) {
            "#${hex2(r)}${hex2(g)}${hex2(b)}"
        } else {
            "#${hex2(a)}${hex2(r)}${hex2(g)}${hex2(b)}"
        }
    }

    /** Parses [input] and returns its canonical uppercase hex string, or `null` if invalid. */
    fun normalize(input: String): String? = parse(input)?.let { format(it) }

    fun alpha(argb: Long): Int = ((argb ushr 24) and 0xFFL).toInt()
    fun red(argb: Long): Int = ((argb ushr 16) and 0xFFL).toInt()
    fun green(argb: Long): Int = ((argb ushr 8) and 0xFFL).toInt()
    fun blue(argb: Long): Int = (argb and 0xFFL).toInt()

    fun argb(a: Int, r: Int, g: Int, b: Int): Long =
        ((a.coerceIn(0, 255).toLong() shl 24) or
            (r.coerceIn(0, 255).toLong() shl 16) or
            (g.coerceIn(0, 255).toLong() shl 8) or
            b.coerceIn(0, 255).toLong())

    fun withAlpha(argb: Long, alphaFloat: Float): Long {
        val a = (alphaFloat.coerceIn(0f, 1f) * 255f).roundToInt()
        return (argb and 0x00FFFFFFL) or (a.toLong() shl 24)
    }

    fun opaque(argb: Long): Long = argb or 0xFF000000L

    /** Linear RGB channel interpolation between [a] and [b] at fraction [t] (0..1), returning an opaque colour. */
    fun mix(a: Long, b: Long, t: Float): Long {
        val k = t.coerceIn(0f, 1f)
        val r = (red(a) + (red(b) - red(a)) * k).roundToInt()
        val g = (green(a) + (green(b) - green(a)) * k).roundToInt()
        val bl = (blue(a) + (blue(b) - blue(a)) * k).roundToInt()
        return argb(255, r, g, bl)
    }

    /**
     * Porter-Duff source-over composite of [fg] onto opaque [bg].
     * Essential for computing accurate text contrast on translucent surfaces.
     */
    fun alphaComposite(fg: Long, bg: Long): Long {
        val a = alpha(fg) / 255f
        val r = (red(fg) * a + red(bg) * (1f - a)).roundToInt()
        val g = (green(fg) * a + green(bg) * (1f - a)).roundToInt()
        val b = (blue(fg) * a + blue(bg) * (1f - a)).roundToInt()
        return argb(255, r, g, b)
    }

    /** WCAG 2.1 relative luminance in 0.0..1.0. */
    fun relativeLuminance(argb: Long): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(red(argb)) + 0.7152 * channel(green(argb)) + 0.0722 * channel(blue(argb))
    }

    /** WCAG 2.1 contrast ratio between two opaque colours (1.0..21.0). */
    fun contrastRatio(a: Long, b: Long): Double {
        val l1 = relativeLuminance(a)
        val l2 = relativeLuminance(b)
        val hi = max(l1, l2)
        val lo = min(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    private const val LIGHT_TEXT = 0xFFFFFFFFL
    private const val DARK_TEXT = 0xFF1E1410L

    /** Returns true when [argb] is dark enough that white text has better contrast than dark text. */
    fun isDark(argb: Long): Boolean =
        contrastRatio(argb, LIGHT_TEXT) >= contrastRatio(argb, DARK_TEXT)

    /** Picks white or near-black espresso ink, whichever gives higher WCAG contrast against [bgArgb]. */
    fun contrastOn(bgArgb: Long): Long =
        if (contrastRatio(bgArgb, LIGHT_TEXT) >= contrastRatio(bgArgb, DARK_TEXT)) LIGHT_TEXT else DARK_TEXT
}

/**
 * Complete resolved colour specification for the app's Material3 scheme and Widder-specific accents.
 * All colour values are 32-bit ARGB [Long]s (`0xAARRGGBB`).
 */
data class ResolvedThemeSpec(
    val isDark: Boolean,
    val background: Long,
    val backgroundTop: Long,
    val backgroundBottom: Long,
    val onBackground: Long,
    val surface: Long,
    val effectiveSurface: Long,
    val onSurface: Long,
    val onSurfaceVariant: Long,
    val surfaceVariant: Long,
    val surfaceContainer: Long,
    val surfaceContainerHigh: Long,
    val surfaceContainerHighest: Long,
    val outline: Long,
    val outlineVariant: Long,
    val panelAlpha: Float,
    val panelBorder: Long,
    val cards: Long,
    val cardsDark: Long,
    val onPrimary: Long,
    val chords: Long,
    val chordsDark: Long,
    val onSecondary: Long,
    val practice: Long,
    val error: Long,
)

/**
 * Resolves a [ThemeSettings] configuration and system dark-mode flag into a [ResolvedThemeSpec].
 * Handles preset palettes, arbitrary hex overrides (with optional alpha), translucency,
 * and automatic contrast calculation for text and buttons.
 */
object ThemeResolver {

    private data class PresetBase(
        val background: Long,
        val backgroundTop: Long,
        val backgroundBottom: Long,
        val surface: Long,
        val panelAlpha: Float,
        val panelBorder: Long,
        val cards: Long,
        val cardsDark: Long,
        val chords: Long,
        val chordsDark: Long,
        val practice: Long,
    )

    private val DARK_BASE = PresetBase(
        background = 0xFF16141AL,
        backgroundTop = 0xFF28201CL,
        backgroundBottom = 0xFF162223L,
        surface = 0xFF211E26L,
        panelAlpha = 1.0f,
        panelBorder = 0x00000000L,
        cards = 0xFFF2A541L,
        cardsDark = 0xFFB8741AL,
        chords = 0xFF3FB8A6L,
        chordsDark = 0xFF1F8A7AL,
        practice = 0xFF9B6DD6L,
    )

    private val LIGHT_BASE = PresetBase(
        background = 0xFFF8F5F0L,
        backgroundTop = 0xFFFDF6ECL,
        backgroundBottom = 0xFFEEF6F4L,
        surface = 0xFFFFFFFFL,
        panelAlpha = 1.0f,
        panelBorder = 0x00000000L,
        cards = 0xFFB8741AL,
        cardsDark = 0xFF8C560EL,
        chords = 0xFF1F8A7AL,
        chordsDark = 0xFF14665AL,
        practice = 0xFF7E52BDL,
    )

    private val BORDEAUX_BASE = PresetBase(
        background = 0xFF2A0B14L,
        backgroundTop = 0xFF4E1324L,
        backgroundBottom = 0xFF19050BL,
        surface = 0xFF3E1321L,
        panelAlpha = 0.88f,
        panelBorder = 0x55B84B69L,
        cards = 0xFFBF2C4EL,
        cardsDark = 0xFF941C38L,
        chords = 0xFFE6AC6EL,
        chordsDark = 0xFFB57E42L,
        practice = 0xFFC87FA8L,
    )

    private val FIRE_BASE = PresetBase(
        background = 0xFFEB6E1FL,
        backgroundTop = 0xFFFFA147L,
        backgroundBottom = 0xFFC2450AL,
        surface = 0xFFFFF2E4L,
        panelAlpha = 0.40f,
        panelBorder = 0x66FFF4E6L,
        cards = 0xFFB03600L,
        cardsDark = 0xFF8A2800L,
        chords = 0xFF9C1F1BL,
        chordsDark = 0xFF7A1411L,
        practice = 0xFF7D3308L,
    )

    private val OCEAN_BASE = PresetBase(
        background = 0xFF0E1726L,
        backgroundTop = 0xFF182C4AL,
        backgroundBottom = 0xFF080F1AL,
        surface = 0xFF16243AL,
        panelAlpha = 0.90f,
        panelBorder = 0x444B82C4L,
        cards = 0xFF3B98F0L,
        cardsDark = 0xFF1F6EC0L,
        chords = 0xFF35C4B5L,
        chordsDark = 0xFF1E8F83L,
        practice = 0xFF9280EDL,
    )

    private val FOREST_BASE = PresetBase(
        background = 0xFF0E1D17L,
        backgroundTop = 0xFF1A382BL,
        backgroundBottom = 0xFF08120EL,
        surface = 0xFF182D24L,
        panelAlpha = 0.90f,
        panelBorder = 0x444C9973L,
        cards = 0xFF3FA86CL,
        cardsDark = 0xFF287D4CL,
        chords = 0xFFDBA644L,
        chordsDark = 0xFFA67822L,
        practice = 0xFF5DA9C7L,
    )

    fun resolve(settings: ThemeSettings, systemDark: Boolean): ResolvedThemeSpec {
        val base = when (settings.preset) {
            ThemePreset.SYSTEM -> if (systemDark) DARK_BASE else LIGHT_BASE
            ThemePreset.DARK -> DARK_BASE
            ThemePreset.LIGHT -> LIGHT_BASE
            ThemePreset.BORDEAUX -> BORDEAUX_BASE
            ThemePreset.FIRE -> FIRE_BASE
            ThemePreset.OCEAN -> OCEAN_BASE
            ThemePreset.FOREST -> FOREST_BASE
        }

        val parsedBg = settings.backgroundHex?.let(HexColor::parse)
        val parsedSurface = settings.surfaceHex?.let(HexColor::parse)
        val parsedAccent = settings.accentHex?.let(HexColor::parse)?.let(HexColor::opaque)
        val parsedSecondary = settings.secondaryHex?.let(HexColor::parse)?.let(HexColor::opaque)
        val parsedPractice = settings.practiceHex?.let(HexColor::parse)?.let(HexColor::opaque)

        // Resolve background (compositing translucent hex over preset background so the window remains opaque).
        val bg: Long
        val bgTop: Long
        val bgBottom: Long
        var panelAlpha = base.panelAlpha

        if (parsedBg != null) {
            val bgAlpha = HexColor.alpha(parsedBg)
            bg = if (bgAlpha < 255) HexColor.alphaComposite(parsedBg, base.background) else parsedBg
            bgTop = if (HexColor.isDark(bg)) HexColor.mix(bg, 0xFFFFFFFFL, 0.08f) else HexColor.mix(bg, 0xFFFFFFFFL, 0.14f)
            bgBottom = HexColor.mix(bg, 0xFF000000L, 0.16f)
            // If user entered a translucent background hex (e.g. #80FF7A1A) and didn't set surfaceAlpha,
            // make panels softly translucent too so the layered look appears immediately.
            if (bgAlpha < 255 && settings.surfaceAlpha == null) {
                panelAlpha = (0.35f + 0.57f * (bgAlpha / 255f)).coerceIn(0.35f, 0.92f)
            }
        } else {
            bg = base.background
            bgTop = base.backgroundTop
            bgBottom = base.backgroundBottom
        }

        // Resolve surface colour.
        val surface = when {
            parsedSurface != null -> {
                val sAlpha = HexColor.alpha(parsedSurface)
                if (sAlpha < 255 && settings.surfaceAlpha == null) {
                    panelAlpha = (sAlpha / 255f).coerceIn(0.2f, 1.0f)
                }
                HexColor.opaque(parsedSurface)
            }
            parsedBg != null -> {
                // Automatically derive a harmonious card surface from the custom background.
                if (HexColor.isDark(bg)) {
                    HexColor.mix(bg, 0xFFFFFFFFL, 0.10f)
                } else {
                    val lum = HexColor.relativeLuminance(bg)
                    if (lum > 0.72) HexColor.mix(bg, 0xFFFFFFFFL, 0.85f) else HexColor.mix(bg, 0xFFFFFFFFL, 0.55f)
                }
            }
            else -> base.surface
        }

        if (settings.surfaceAlpha != null) {
            panelAlpha = settings.surfaceAlpha.coerceIn(0.2f, 1.0f)
        }

        val cards = parsedAccent ?: base.cards
        val cardsDark = if (parsedAccent != null) HexColor.mix(cards, 0xFF000000L, 0.25f) else base.cardsDark
        val chords = parsedSecondary ?: base.chords
        val chordsDark = if (parsedSecondary != null) HexColor.mix(chords, 0xFF000000L, 0.25f) else base.chordsDark
        val practice = parsedPractice ?: base.practice

        // Compute effective visible surface colour (blended over background) for accurate contrast.
        val effectiveSurface = if (panelAlpha < 0.999f) {
            HexColor.alphaComposite(HexColor.withAlpha(surface, panelAlpha), bg)
        } else {
            surface
        }

        val isDark = HexColor.isDark(bg)
        val onBackground = HexColor.contrastOn(bg)
        val onSurface = HexColor.contrastOn(effectiveSurface)
        val onSurfaceVariant = HexColor.mix(onSurface, effectiveSurface, 0.30f)

        val surfaceVariant = if (HexColor.isDark(effectiveSurface)) {
            HexColor.mix(effectiveSurface, 0xFFFFFFFFL, 0.08f)
        } else {
            HexColor.mix(effectiveSurface, 0xFF000000L, 0.06f)
        }
        val surfaceContainer = HexColor.mix(effectiveSurface, bg, 0.25f)
        // Keep surfaceContainerHigh opaque so Material3 AlertDialogs remain crisp and legible.
        val surfaceContainerHigh = if (HexColor.isDark(effectiveSurface)) {
            HexColor.mix(effectiveSurface, 0xFFFFFFFFL, 0.05f)
        } else {
            HexColor.mix(effectiveSurface, 0xFFFFFFFFL, 0.35f)
        }
        val surfaceContainerHighest = if (HexColor.isDark(effectiveSurface)) {
            HexColor.mix(effectiveSurface, 0xFFFFFFFFL, 0.10f)
        } else {
            HexColor.mix(effectiveSurface, 0xFF000000L, 0.08f)
        }

        val outline = HexColor.mix(onSurface, effectiveSurface, 0.55f)
        val outlineVariant = HexColor.mix(onSurface, effectiveSurface, 0.78f)

        val panelBorder = when {
            base.panelBorder != 0L && parsedSurface == null && parsedBg == null -> base.panelBorder
            panelAlpha < 0.99f -> HexColor.withAlpha(onSurface, 0.20f)
            else -> 0x00000000L
        }

        val error = if (HexColor.isDark(effectiveSurface)) 0xFFE5484DL else 0xFFC62E33L

        return ResolvedThemeSpec(
            isDark = isDark,
            background = bg,
            backgroundTop = bgTop,
            backgroundBottom = bgBottom,
            onBackground = onBackground,
            surface = surface,
            effectiveSurface = effectiveSurface,
            onSurface = onSurface,
            onSurfaceVariant = onSurfaceVariant,
            surfaceVariant = surfaceVariant,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            surfaceContainerHighest = surfaceContainerHighest,
            outline = outline,
            outlineVariant = outlineVariant,
            panelAlpha = panelAlpha,
            panelBorder = panelBorder,
            cards = cards,
            cardsDark = cardsDark,
            onPrimary = HexColor.contrastOn(cards),
            chords = chords,
            chordsDark = chordsDark,
            onSecondary = HexColor.contrastOn(chords),
            practice = practice,
            error = error,
        )
    }
}

package widder

import kotlinx.serialization.json.Json
import widder.core.HexColor
import widder.core.Settings
import widder.core.ThemePreset
import widder.core.ThemeResolver
import widder.core.ThemeSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThemeTest {

    @Test
    fun parsesValidHexVariantsAndRejectsInvalidOnes() {
        assertEquals(0xFFF2A541L, HexColor.parse("#F2A541"))
        assertEquals(0xFFF2A541L, HexColor.parse("  f2a541 "))
        assertEquals(0xFFF2A541L, HexColor.parse("0xF2A541"))
        assertEquals(0xFFFFFFFFL, HexColor.parse("#fff"))
        assertEquals(0x80FF7A1AL, HexColor.parse("#80FF7A1A"))
        assertEquals(0x88FF8800L, HexColor.parse("#8F80"))

        assertEquals("#FFFFFF", HexColor.normalize("fff"))
        assertEquals("#80FF7A1A", HexColor.normalize("#80ff7a1a"))

        assertNull(HexColor.parse(""))
        assertNull(HexColor.parse("#12"))
        assertNull(HexColor.parse("#GGGGGG"))
        assertNull(HexColor.parse("#12345"))
        assertNull(HexColor.parse("#123456789"))
    }

    @Test
    fun alphaCompositeAndContrastSelectionRespectTranslucentLayers() {
        // Dark background gets white text; light background gets dark text.
        assertEquals(0xFFFFFFFFL, HexColor.contrastOn(0xFF16141AL))
        assertNotEquals(0xFFFFFFFFL, HexColor.contrastOn(0xFFF8F5F0L))

        // Translucent white (#33FFFFFF) over dark (#101010) stays dark -> white text.
        val darkGlass = HexColor.alphaComposite(0x33FFFFFFL, 0xFF101010L)
        assertTrue(HexColor.isDark(darkGlass))
        assertEquals(0xFFFFFFFFL, HexColor.contrastOn(darkGlass))

        // Translucent cream (#66FFF2E4) over bright orange (#EB6E1F) yields warm peach -> dark text.
        val fireGlass = HexColor.alphaComposite(0x66FFF2E4L, 0xFFEB6E1FL)
        assertFalse(HexColor.isDark(fireGlass))
        assertNotEquals(0xFFFFFFFFL, HexColor.contrastOn(fireGlass))
    }

    @Test
    fun presetsResolveWithExpectedPaletteAndReadableContrast() {
        val sysDark = ThemeResolver.resolve(ThemeSettings(ThemePreset.SYSTEM), systemDark = true)
        val sysLight = ThemeResolver.resolve(ThemeSettings(ThemePreset.SYSTEM), systemDark = false)
        assertTrue(sysDark.isDark)
        assertFalse(sysLight.isDark)

        val bordeaux = ThemeResolver.resolve(ThemeSettings(ThemePreset.BORDEAUX), systemDark = false)
        assertTrue(bordeaux.isDark)
        assertEquals(0xFF2A0B14L, bordeaux.background)
        assertEquals(0xFFBF2C4EL, bordeaux.cards)
        assertTrue(HexColor.contrastRatio(bordeaux.effectiveSurface, bordeaux.onSurface) >= 4.5)
        assertTrue(HexColor.contrastRatio(bordeaux.cards, bordeaux.onPrimary) >= 4.5)

        val fire = ThemeResolver.resolve(ThemeSettings(ThemePreset.FIRE), systemDark = true)
        assertFalse(fire.isDark)
        assertEquals(0xFFEB6E1FL, fire.background)
        assertTrue(fire.panelAlpha < 0.6f)
        assertEquals(0xFFB03600L, fire.cards)
        assertTrue(HexColor.contrastRatio(fire.effectiveSurface, fire.onSurface) >= 4.5)
        assertTrue(HexColor.contrastRatio(fire.cards, fire.onPrimary) >= 4.5)
    }

    @Test
    fun customHexAndAlphaOverridesApplyCleanly() {
        val custom = ThemeResolver.resolve(
            ThemeSettings(
                preset = ThemePreset.DARK,
                backgroundHex = "#102030",
                accentHex = "#FFD166",
                surfaceHex = "#80FFFFFF",
            ),
            systemDark = true,
        )
        assertEquals(0xFF102030L, custom.background)
        assertEquals(0xFFFFD166L, custom.cards)
        assertEquals(128f / 255f, custom.panelAlpha, 0.02f)
        // Bright yellow button should automatically receive dark text for high contrast.
        assertNotEquals(0xFFFFFFFFL, custom.onPrimary)
        assertTrue(HexColor.contrastRatio(custom.cards, custom.onPrimary) >= 4.5)

        // Explicit surfaceAlpha overrides hex alpha.
        val overriddenAlpha = ThemeResolver.resolve(
            ThemeSettings(
                preset = ThemePreset.DARK,
                surfaceHex = "#80FFFFFF",
                surfaceAlpha = 0.95f,
            ),
            systemDark = true,
        )
        assertEquals(0.95f, overriddenAlpha.panelAlpha, 0.001f)
    }

    @Test
    fun settingsSerializationRoundTripAndBackwardCompatibility() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        val original = Settings(
            theme = ThemeSettings(
                preset = ThemePreset.FIRE,
                backgroundHex = "#FF7722",
                accentHex = "#992200",
                surfaceAlpha = 0.45f,
            ),
        )
        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<Settings>(encoded)
        assertEquals(original, decoded)

        // Existing collections without a "theme" field must deserialize with defaults cleanly.
        val legacy = json.decodeFromString<Settings>("""{"autoplay":false}""")
        assertFalse(legacy.autoplay)
        assertEquals(ThemeSettings(), legacy.theme)
    }
}

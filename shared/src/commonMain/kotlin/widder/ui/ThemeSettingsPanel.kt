package widder.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import widder.core.HexColor
import widder.core.ThemePreset
import widder.core.ThemeResolver
import widder.core.ThemeSettings
import kotlin.math.roundToInt

/**
 * Settings section for selecting built-in colour themes (System, Dunkel, Hell, Bordeauxrot,
 * Feuer, Mitternacht, Wald) and customizing background, card surface, button/accent colours,
 * and panel translucency via hex colour codes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeSettingsPanel(vm: AppViewModel) {
    val theme = vm.settings.theme
    val systemDark = isSystemInDarkTheme()
    val resolved = ThemeResolver.resolve(theme, systemDark)
    val colors = LocalWidderColors.current
    var showMoreColors by remember { mutableStateOf(theme.secondaryHex != null || theme.practiceHex != null) }

    SectionTitle("Design & Farben")
    Panel {
        Text("Thema", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (preset in ThemePreset.entries) {
                val spec = ThemeResolver.resolve(ThemeSettings(preset = preset), systemDark)
                PresetChip(
                    label = preset.label,
                    bgColor = Color(spec.background),
                    accentColor = Color(spec.cards),
                    selected = theme.preset == preset,
                    onClick = {
                        // Picking a preset resets custom hex overrides so the preset renders as designed.
                        vm.updateSettings { it.copy(theme = ThemeSettings(preset = preset)) }
                    },
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        ThemePreviewStrip(colors)

        Spacer(Modifier.height(16.dp))
        HexColorRow(
            title = "Hintergrund",
            subtitle = "App-Hintergrund (auch mit Transparenz, z. B. #80FF7A1A)",
            storedHex = theme.backgroundHex,
            resolvedArgb = resolved.background,
            swatches = listOf("#16141A", "#F8F5F0", "#2A0B14", "#EB6E1F", "#0E1726", "#0E1D17", "#1F1B24"),
            onCommit = { hex -> vm.updateSettings { it.copy(theme = it.theme.copy(backgroundHex = hex)) } },
        )

        Spacer(Modifier.height(14.dp))
        HexColorRow(
            title = "Buttons & gelbe Felder",
            subtitle = "Hauptfarbe für Knöpfe, Kacheln und Flash Cards",
            storedHex = theme.accentHex,
            resolvedArgb = resolved.cards,
            swatches = listOf("#F2A541", "#BF2C4E", "#B03600", "#E05A1E", "#3B98F0", "#3FA86C", "#C9972C"),
            onCommit = { hex -> vm.updateSettings { it.copy(theme = it.theme.copy(accentHex = hex)) } },
        )

        Spacer(Modifier.height(14.dp))
        HexColorRow(
            title = "Flächen & Karten",
            subtitle = "Karten- und Panel-Hintergrund (leer = automatisch)",
            storedHex = theme.surfaceHex,
            resolvedArgb = resolved.surface,
            swatches = listOf("#211E26", "#FFFFFF", "#3E1321", "#FFF2E4", "#16243A", "#182D24"),
            onCommit = { hex -> vm.updateSettings { it.copy(theme = it.theme.copy(surfaceHex = hex)) } },
        )

        Spacer(Modifier.height(14.dp))
        val alphaPct = (resolved.panelAlpha * 100).roundToInt()
        LabeledSlider(
            label = "Deckkraft der Felder",
            value = if (alphaPct < 85) "Durchsichtig ($alphaPct %)" else "$alphaPct %",
            position = resolved.panelAlpha,
            range = 0.20f..1.00f,
            color = colors.cards,
        ) { next ->
            val rounded = (next * 20f).roundToInt() / 20f
            vm.updateSettings { it.copy(theme = it.theme.copy(surfaceAlpha = rounded.coerceIn(0.20f, 1.00f))) }
        }

        Spacer(Modifier.height(6.dp))
        SmallButton(
            text = if (showMoreColors) "Weitere Bereichsfarben ausblenden" else "Weitere Bereichsfarben …",
            onClick = { showMoreColors = !showMoreColors },
            color = colors.cards,
        )

        if (showMoreColors) {
            Spacer(Modifier.height(10.dp))
            HexColorRow(
                title = "Multiple Choice (Akkorde)",
                subtitle = "Akzentfarbe für Gehör- und Akkordtraining",
                storedHex = theme.secondaryHex,
                resolvedArgb = resolved.chords,
                swatches = listOf("#3FB8A6", "#E6AC6E", "#9C1F1B", "#35C4B5", "#DBA644", "#5B8DEF"),
                onCommit = { hex -> vm.updateSettings { it.copy(theme = it.theme.copy(secondaryHex = hex)) } },
            )
            Spacer(Modifier.height(14.dp))
            HexColorRow(
                title = "Üben",
                subtitle = "Akzentfarbe für Stimmgerät, Drone, Drums & Looper",
                storedHex = theme.practiceHex,
                resolvedArgb = resolved.practice,
                swatches = listOf("#9B6DD6", "#C87FA8", "#7D3308", "#9280ED", "#5DA9C7", "#E8963D"),
                onCommit = { hex -> vm.updateSettings { it.copy(theme = it.theme.copy(practiceHex = hex)) } },
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Akzeptiert 6- oder 8-stellige Hex-Codes (#RRGGBB oder #AARRGGBB mit Transparenz).",
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (theme != ThemeSettings()) {
                SmallButton("Standard", { vm.updateSettings { it.copy(theme = ThemeSettings()) } }, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun PresetChip(
    label: String,
    bgColor: Color,
    accentColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val borderColor = if (selected) activeColor else MaterialTheme.colorScheme.outlineVariant
    val container = if (selected) activeColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(container)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Dual-tone mini swatch: outer circle shows theme background, inner dot shows primary accent.
        Box(
            Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(bgColor)
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(accentColor))
        }
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) activeColor else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Compact live preview strip showing how buttons, chips, and progress bars look in the active theme. */
@Composable
private fun ThemePreviewStrip(colors: WidderColors) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Button(
            onClick = {},
            colors = ButtonDefaults.buttonColors(containerColor = colors.cards, contentColor = contrastOn(colors.cards)),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            shape = RoundedCornerShape(10.dp),
        ) {
            Text("Lernen", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
        Chip("I (A)", colors.chords, filled = true)
        Column(Modifier.weight(1f)) {
            ProgressBar(0.68f, colors.cards, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun HexColorRow(
    title: String,
    subtitle: String,
    storedHex: String?,
    resolvedArgb: Long,
    swatches: List<String>,
    onCommit: (String?) -> Unit,
) {
    // Sync local text when preset or reset changes storedHex externally, without clobbering mid-edit typing.
    var text by remember(storedHex) { mutableStateOf(storedHex ?: "") }
    val parsed = HexColor.parse(text)
    val invalid = text.isNotBlank() && parsed == null
    val previewColor = Color(parsed ?: resolvedArgb)

    Column {
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ColorSwatchPreview(previewColor, Modifier.size(34.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { next ->
                    text = next
                    if (next.isBlank()) {
                        onCommit(null)
                    } else {
                        HexColor.normalize(next)?.let(onCommit)
                    }
                },
                modifier = Modifier.weight(1f),
                singleLine = true,
                isError = invalid,
                placeholder = { Text(HexColor.format(resolvedArgb, includeAlphaIfOpaque = false)) },
                supportingText = if (invalid) {
                    { Text("Format: #RRGGBB oder #AARRGGBB") }
                } else {
                    null
                },
            )
            if (storedHex != null || text.isNotBlank()) {
                SmallButton("Auto", {
                    text = ""
                    onCommit(null)
                }, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (hex in swatches) {
                val swatchArgb = HexColor.parse(hex) ?: continue
                val isSelected = storedHex != null && storedHex.equals(hex, ignoreCase = true)
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color(swatchArgb))
                        .border(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                            shape = CircleShape,
                        )
                        .clickable {
                            text = hex
                            onCommit(hex)
                        },
                )
            }
        }
    }
}

/** Draws a circular colour preview over a subtle checkerboard so alpha values are visible. */
@Composable
private fun ColorSwatchPreview(color: Color, modifier: Modifier = Modifier) {
    val light = Color(0xFFD8D8D8)
    val dark = Color(0xFF9E9E9E)
    Box(
        modifier
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val halfW = size.width / 2f
            val halfH = size.height / 2f
            drawRect(light, size = size)
            drawRect(dark, topLeft = androidx.compose.ui.geometry.Offset(halfW, 0f), size = androidx.compose.ui.geometry.Size(halfW, halfH))
            drawRect(dark, topLeft = androidx.compose.ui.geometry.Offset(0f, halfH), size = androidx.compose.ui.geometry.Size(halfW, halfH))
            drawRect(color, size = size)
        }
    }
}

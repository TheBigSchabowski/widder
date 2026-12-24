package widder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import widder.core.ChordRhythm
import widder.core.ChordSound
import widder.music.Chord
import widder.music.ChordColor
import widder.music.ChordStep
import widder.music.Harmony
import widder.music.Progressions
import widder.music.chordName
import widder.music.scaleHint
import widder.music.toneNames
import kotlin.math.roundToInt

private val accent: Color @Composable get() = LocalWidderColors.current.practice

private const val OWN = "Eigene"

/** A chord progression to play along with: ready-made, thrown together at random or the user's own. */
@Composable
fun ProgressionPanel(vm: AppViewModel) {
    val c = vm.practice.chords
    val notation = vm.chordNotation
    val steps = c.steps
    val keyName = c.key.name(notation)
    var editing by remember { mutableStateOf(vm.pickedStep != null) }
    val playing = playingChord(vm)
    SectionTitle("Akkordfolge")
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayButton(vm.chordsOn, vm::toggleChords, accent, 56.dp, enabled = steps.isNotEmpty())
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                val now = steps.getOrNull(playing)
                Text(
                    now?.let { c.key.chordName(it.chord(c.tonic), notation) } ?: c.progression.name.ifEmpty { "Eigene Folge" },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (now != null) {
                        val next = steps[(playing + 1) % steps.size].chord(c.tonic)
                        "Töne ${c.key.toneNames(now.chord(c.tonic), notation).joinToString(" ")} · danach ${c.key.chordName(next, notation)}"
                    } else {
                        listOfNotNull(keyName, barsLabel(c.progression.bars), "${vm.practice.bpm} BPM").joinToString(" · ")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            steps.forEachIndexed { i, step ->
                StepTile(vm, step, playing = i == playing, picked = i == vm.pickedStep) {
                    vm.pickStep(i)
                    editing = true
                }
            }
        }
        c.progression.scaleHint(c.tonic, notation)?.let {
            Text("Zum Solieren: $it", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = accent)
        }
        FlowRow(Modifier.padding(top = 4.dp)) {
            SmallButton(if (editing) "Fertig" else "Bearbeiten", {
                editing = !editing
                vm.pickedStep?.let(vm::pickStep)
            }, color = accent)
            SmallButton("Zufall", vm::randomProgression, color = accent)
            LengthMenus(vm)
        }
        if (editing) Editor(vm)
        Templates(vm)
        ChordLabel("Tonart · $keyName")
        Choices((0 until 12).toList(), c.tonic, { Chord.noteName(it, vm.notation) }, accent) { t -> vm.updateChords { it.copy(tonic = t) } }
        ChordLabel("Akkorde")
        Choices(ChordColor.entries, c.color, { it.label }, accent) { v -> vm.updateChords { it.copy(color = v) } }
        ChordLabel("Rhythmus")
        Choices(ChordRhythm.entries, c.rhythm, { it.label }, accent) { v -> vm.updateChords { it.copy(rhythm = v) } }
        ChordLabel("Klang")
        Choices(ChordSound.entries, c.sound, { it.label }, accent) { v -> vm.updateChords { it.copy(sound = v) } }
        Spacer(Modifier.height(6.dp))
        SwitchRow("Bass dazu", "Aus, wenn du selbst den Bass spielst", c.bass, accent) { on -> vm.updateChords { it.copy(bass = on) } }
        LabeledSlider("Lautstärke", "${(c.volume * 100).roundToInt()} %", c.volume, 0f..1f, accent) { v ->
            vm.updateChords { it.copy(volume = (v * 100).roundToInt() / 100f) }
        }
        Text(
            "Tempo und Taktart gelten wie bei den Drums. Drums, Looper und Akkorde laufen auf derselben Uhr.",
            Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** How many bars "Zufall" fills, and how long each chord of the progression lasts. */
@Composable
private fun LengthMenus(vm: AppViewModel) {
    val c = vm.practice.chords
    val p = c.progression
    PickMenu(barsLabel(c.randomBars.toDouble()), "Zufall mit", Progressions.RANDOM_BARS, c.randomBars, { barsLabel(it.toDouble()) }, onPick = vm::setRandomBars)
    if (p.steps.isEmpty()) return
    val each = p.stepLength
    if (each != null) {
        PickMenu("${barsLabel(each)} je Akkord", "Jeder Akkord klingt", ChordStep.LENGTHS, each, ::barsLabel) { vm.stretchSteps(it / each) }
    } else {
        // A blues keeps its form: all of it gets faster or slower.
        PickMenu("Akkorde verschieden lang", "Alle Akkorde", listOf(0.5, 2.0), null, { if (it < 1) "halb so lang" else "doppelt so lang" }, { p.stretched(it) != null }, vm::stretchSteps)
    }
}

@Composable
private fun <T> PickMenu(label: String, title: String, options: List<T>, selected: T?, name: (T) -> String, enabled: (T) -> Boolean = { true }, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SmallButton("$label ▾", { open = true }, color = accent)
        DropdownMenu(open, { open = false }) {
            Text(
                title,
                Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (option in options) {
                val on = option == selected
                DropdownMenuItem(
                    text = { Text(name(option), fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) accent else Color.Unspecified) },
                    onClick = {
                        open = false
                        onPick(option)
                    },
                    enabled = enabled(option),
                )
            }
        }
    }
}

/** The chord being heard, -1 while the progression is off. */
@Composable
private fun playingChord(vm: AppViewModel): Int {
    var index by remember { mutableIntStateOf(-1) }
    LaunchedEffect(vm.chordsOn) {
        if (!vm.chordsOn) {
            index = -1
            return@LaunchedEffect
        }
        while (true) withFrameNanos { index = vm.practiceEngine.chord }
    }
    return index
}

/** The families of ready-made progressions and the user's own. */
@Composable
private fun Templates(vm: AppViewModel) {
    val c = vm.practice.chords
    val current = Progressions.groups.firstOrNull { g -> g.all.any(c.progression::sameChords) }?.label ?: OWN.takeIf { c.custom.any(c.progression::sameChords) }
    // Saving one shows it among the user's own.
    var group by remember(c.custom.size) { mutableStateOf(current ?: Progressions.groups.first().label) }
    ChordLabel("Vorlagen")
    Choices(Progressions.groups.map { it.label } + listOfNotNull(OWN.takeIf { c.custom.isNotEmpty() }), group, { it }, accent) { group = it }
    val shown = if (group == OWN) c.custom else Progressions.groups.firstOrNull { it.label == group }?.all.orEmpty()
    Box(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.06f)).padding(10.dp)) {
        Column {
            for (p in shown) {
                val on = p.sameChords(c.progression)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (on) accent.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable(onClickLabel = "Laden") { vm.chooseProgression(p) }.padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                        Text(
                            p.steps.joinToString(" – ") { Harmony.numeral(it.chord(c.tonic), p.key(c.tonic)) },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (group == OWN) SmallButton("Löschen", { vm.deleteProgression(p) }, color = Palette.again)
                }
            }
            if (shown.isEmpty()) Text("Noch keine eigenen", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Length, place and kind of the picked chord, chords to add, and the chart as text. */
@Composable
private fun Editor(vm: AppViewModel) {
    val c = vm.practice.chords
    val picked = vm.pickedStep?.takeIf { it < c.progression.steps.size }
    Column(Modifier.padding(top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.06f)).padding(12.dp)) {
        if (picked != null) {
            val step = c.progression.steps[picked]
            Text("${c.key.chordName(c.steps[picked].chord(c.tonic), vm.notation)} ändern", fontWeight = FontWeight.SemiBold)
            ChordLabel("Takte")
            Choices((ChordStep.LENGTHS + step.bars).distinct().sorted(), step.bars, ::lengthLabel, accent, vm::setStepLength)
            FlowRow {
                SmallButton("← früher", { vm.moveStep(-1) }, enabled = picked > 0, color = accent)
                SmallButton("später →", { vm.moveStep(1) }, enabled = picked < c.progression.steps.lastIndex, color = accent)
                SmallButton("Entfernen", vm::removeStep, color = Palette.again)
            }
        } else {
            Text(
                "Oben einen Akkord antippen, um ihn zu ändern – oder hier einen anhängen.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ChordLabel(if (picked != null) "Ersetzen · in der Tonart" else "Anhängen · in der Tonart")
        Suggestions(vm, Progressions.diatonic(c.key))
        ChordLabel("Farbtupfer von außerhalb")
        Suggestions(vm, Progressions.colourful(c.key))
        Chart(vm)
    }
}

@Composable
private fun Suggestions(vm: AppViewModel, chords: List<ChordStep>) {
    val c = vm.practice.chords
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (chord in chords) StepTile(vm, c.color.apply(chord, c.key)) { vm.placeChord(chord) }
    }
}

/** The whole progression as text to type over, and a name to keep it under. */
@Composable
private fun Chart(vm: AppViewModel) {
    val c = vm.practice.chords
    val focus = LocalFocusManager.current
    val chart = c.progression.chart(c.tonic, vm.notation)
    var text by remember(chart) { mutableStateOf(chart) }
    val valid = text.isBlank() || Progressions.parse(text, vm.settings.germanNotation) != null
    fun apply() {
        if (vm.typeProgression(text)) focus.clearFocus()
    }
    ChordLabel("Eintippen")
    OutlinedTextField(
        text,
        { text = it },
        Modifier.fillMaxWidth().noShortcuts(vm),
        placeholder = { Text("Am | F G | C | %") },
        isError = !valid,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { apply() }),
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Ein Strich | trennt Takte, % hält den Akkord noch einen Takt. Die Tonart erkennt Widder selbst.",
            Modifier.weight(1f).padding(top = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SmallButton("Übernehmen", ::apply, enabled = valid && text.isNotBlank() && text != chart, color = accent)
    }
    var name by remember(c.progression.name) { mutableStateOf(c.progression.name) }
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(name, { name = it }, Modifier.weight(1f).noShortcuts(vm), singleLine = true, placeholder = { Text("Name der Folge") })
        SmallButton("Speichern", {
            vm.saveProgression(name)
            focus.clearFocus()
        }, enabled = name.isNotBlank() && c.progression.steps.isNotEmpty(), color = accent)
    }
    if (c.progression.steps.isNotEmpty()) SmallButton("Alle Akkorde entfernen", vm::clearSteps, color = Palette.again)
}

/** A chord with its degree above; the one being played is filled. */
@Composable
private fun StepTile(vm: AppViewModel, step: ChordStep, playing: Boolean = false, picked: Boolean = false, onClick: () -> Unit) {
    val c = vm.practice.chords
    val chord = step.chord(c.tonic)
    val shape = RoundedCornerShape(10.dp)
    val color = if (playing) contrastOn(accent) else MaterialTheme.colorScheme.onSurface
    Column(
        Modifier.clip(shape).background(if (playing) accent else accent.copy(alpha = 0.12f))
            .border(if (picked) 2.dp else 1.dp, accent.copy(alpha = if (picked) 1f else 0.35f), shape)
            .clickable(onClick = onClick).widthIn(min = 54.dp).padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            Harmony.numeral(chord, c.key) + if (step.bars != 1.0) "  ${lengthLabel(step.bars)} T." else "",
            color = color.copy(alpha = 0.75f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
        Text(c.key.chordName(chord, vm.notation), color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
    }
}

@Composable
private fun ChordLabel(text: String) {
    Text(text, Modifier.padding(top = 12.dp, bottom = 6.dp), style = MaterialTheme.typography.bodyMedium)
}

/** "½ Takt", "1 Takt", "4 Takte". */
internal fun barsLabel(bars: Double) = "${lengthLabel(bars)} ${if (bars <= 1.0) "Takt" else "Takte"}"

/** 0.5 as "½", 1.5 as "1½", 4.0 as "4". */
internal fun lengthLabel(bars: Double): String {
    val whole = (bars + 1e-6).toInt()
    val part = when (((bars - whole) * 4).roundToInt()) {
        1 -> "¼"
        2 -> "½"
        3 -> "¾"
        else -> ""
    }
    return if (whole == 0 && part.isNotEmpty()) part else "$whole$part"
}

/** For text fields on a screen with single-key shortcuts: while it has the focus, letters are only text. */
@Composable
fun Modifier.noShortcuts(vm: AppViewModel): Modifier {
    val focused = remember { booleanArrayOf(false) }
    fun set(on: Boolean) {
        if (focused[0] == on) return
        focused[0] = on
        vm.typingFields += if (on) 1 else -1
    }
    DisposableEffect(vm) { onDispose { set(false) } }
    return onFocusChanged { set(it.isFocused) }
}

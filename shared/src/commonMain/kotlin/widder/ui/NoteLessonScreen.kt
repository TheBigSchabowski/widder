package widder.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import widder.core.LessonKind
import widder.core.NoteCourse
import widder.core.NoteExercise
import widder.core.NoteItems
import widder.core.OwnNotes
import widder.core.PickOption
import widder.music.Clef
import widder.music.NoteValue
import widder.music.Score
import widder.music.ScoreEvent
import widder.music.StaffNote
import kotlin.math.ceil

/** One lesson: progress on top, the exercise, and what came of it at the bottom. */
@Composable
fun NoteLessonScreen(vm: AppViewModel) {
    val notes = vm.notes
    val s = notes.session ?: return
    if (s.done) {
        LessonEnd(vm, s)
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 18.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Glyph.CLOSE, "Lektion beenden", { vm.back() })
            val fraction by animateFloatAsState(if (s.total == 0) 0f else s.solved.toFloat() / s.total)
            ProgressBar(fraction, Palette.good, Modifier.weight(1f).padding(horizontal = 8.dp), height = 14.dp)
            if (s.combo >= 3) Text("${s.combo}er-Serie", color = LocalWidderColors.current.cards, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        }
        s.looking?.let { at ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallButton("‹ davor", { notes.look(-1) }, enabled = at > 0, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Rückblick ${at + 1} von ${s.index} · nur zum Üben", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SmallButton("danach ›", { notes.look(1) }, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Box(Modifier.weight(1f).swipeSideways(notes::look)) {
            Centered(maxWidth = 720.dp) {
                key(s.index, s.looking) {
                    // While playing, the keys stay in reach and only the music above them scrolls.
                    val playing = s.exercise is NoteExercise.Play
                    Column(
                        Modifier.fillMaxSize().then(if (playing) Modifier else Modifier.verticalScroll(rememberScrollState())).padding(horizontal = 18.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Prompt(vm, s)
                        when (val e = s.exercise) {
                            is NoteExercise.Info -> InfoView(vm, e)
                            is NoteExercise.Pick -> PickView(vm, s, e)
                            is NoteExercise.Play -> PlayView(vm, s, e)
                            is NoteExercise.Place -> PlaceView(vm, s, e)
                            is NoteExercise.Pairs -> PairsView(vm, s, e)
                            is NoteExercise.Tap -> TapView(vm, s, e)
                        }
                        if (!playing) Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
        Bottom(vm, s)
    }
}

@Composable
private fun Prompt(vm: AppViewModel, s: NoteSession) {
    val mood = when (s.verdict?.right) { true -> RamMood.HAPPY; false -> RamMood.SAD; null -> RamMood.CALM }
    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Ram(mood, Modifier.size(72.dp))
        Spacer(Modifier.width(12.dp))
        Text(s.exercise.prompt, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        val e = s.exercise
        val sounds = e is NoteExercise.Info && e.score?.events?.any { !it.isRest } == true || e is NoteExercise.Pick && (e.ear || s.verdict != null && e.sound != null) || e is NoteExercise.Play && (e.song || s.verdict != null)
        if (sounds) PlayButton(vm.notes.playing, { if (vm.notes.playing) vm.notes.stopSound() else vm.notes.replay() }, LocalWidderColors.current.chords, size = 52.dp)
    }
}

/** The sheet of paper the music stands on. */
@Composable
internal fun Sheet(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(18.dp)).background(Paper.sheet).padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

private fun guitarClef(vm: AppViewModel, score: Score) = vm.notes.onGuitar(score.clef)

@Composable
private fun InfoView(vm: AppViewModel, e: NoteExercise.Info) {
    Text(e.text, Modifier.fillMaxWidth().padding(bottom = 16.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Normal, lineHeight = 26.sp)
    e.score?.let { Sheet(Modifier.fillMaxWidth()) { StaffView(it, space = 13.dp, labels = e.labels, guitar = guitarClef(vm, it)) } }
}

// region choosing

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickView(vm: AppViewModel, s: NoteSession, e: NoteExercise.Pick) {
    e.score?.let { score ->
        val color = s.verdict?.let { if (it.right) Paper.right else Paper.wrong }
        Sheet(Modifier.fillMaxWidth()) { StaffView(score, space = 14.dp, colors = { color }, minWidth = 11f, guitar = guitarClef(vm, score)) }
        Spacer(Modifier.height(18.dp))
    }
    if (e.options.any { it.score != null }) {
        val wide = e.options.any { (it.score?.beats ?: 0.0) > 3 && it.score?.meter != null }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Whole bars need the width; single notes and chords stand side by side.
            if (wide || maxWidth < 420.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    e.options.forEachIndexed { i, o -> OptionCard(vm, s, e, i, o, Modifier.fillMaxWidth()) }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    e.options.forEachIndexed { i, o -> OptionCard(vm, s, e, i, o, Modifier.weight(1f)) }
                }
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        e.options.indices.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (i in row) OptionCard(vm, s, e, i, e.options[i], Modifier.weight(1f))
                if (row.size == 1 && e.options.size > 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun OptionCard(vm: AppViewModel, s: NoteSession, e: NoteExercise.Pick, index: Int, option: PickOption, modifier: Modifier) {
    val answered = s.verdict != null
    val state = when {
        answered && index == e.right -> Palette.good
        s.picked == index -> Palette.again
        else -> null
    }
    val base = if (option.score != null) Paper.sheet else MaterialTheme.colorScheme.surfaceContainerHigh
    val color = state?.let { if (option.score != null) lerp(Paper.sheet, it, 0.3f) else it } ?: base
    BlockButton(
        { vm.notes.pick(index) }, color, modifier, enabled = !answered, edge = state?.let { lerp(it, Color.Black, 0.25f) } ?: lerp(base, Color.Black, 0.25f),
        padding = if (option.score != null) PaddingValues(horizontal = 10.dp, vertical = 6.dp) else PaddingValues(horizontal = 14.dp, vertical = 18.dp),
    ) {
        if (option.score != null) {
            StaffView(option.score, space = 10.dp, minWidth = 8f, guitar = guitarClef(vm, option.score))
        } else {
            Text(
                option.text.orEmpty(), color = if (state != null) Color.White else MaterialTheme.colorScheme.onSurface,
                style = if ((option.text?.length ?: 0) > 8) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            )
        }
        if (vm.platform.keyboard && !answered) KeyHint("${index + 1}", Modifier.align(Alignment.CenterStart))
    }
}

// endregion

// region playing

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.PlayView(vm: AppViewModel, s: NoteSession, e: NoteExercise.Play) {
    val events = e.score.events
    val verdict = s.verdict
    // Chords cannot be heard apart by the pitch tracker.
    val single = events.all { it.notes.size <= 1 }
    // The keys can be away only while the microphone takes the answer.
    val keys = vm.settings.lessonKeys || !vm.notes.listening || !single
    val scroll = rememberScrollState()
    Box(Modifier.weight(1f).verticalScroll(scroll)) { Sheet(Modifier.fillMaxWidth()) {
        StaffView(
            e.score, onRow = { scroll.showRow(it) }, space = if (events.size > 8) 10.dp else 13.dp, minWidth = 11f, guitar = guitarClef(vm, e.score),
            colors = { i -> if (verdict != null && events.size == 1) (if (verdict.right) Paper.right else Paper.wrong) else if (i < s.position) Paper.right else null },
            cursor = s.position.takeIf { verdict == null && events.size > 1 },
        )
    } }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val heard = vm.notes.heard
        Text(
            s.hint ?: when {
                vm.notes.listening && heard != null -> "Ich höre ${noteName(heard, vm.notation)}"
                vm.notes.listening -> "Ich höre zu – spiel auf deinem Instrument"
                else -> ""
            },
            Modifier.heightIn(min = 24.dp), color = if (s.hint != null) LocalWidderColors.current.cards else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
        )
        FlowRow(horizontalArrangement = Arrangement.Center) {
            if (keys) SmallButton(if (vm.settings.noteLabels) "Namen aus" else "Namen an", { vm.updateSettings { it.copy(noteLabels = !it.noteLabels) } }, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (single) {
                SmallButton(if (vm.notes.listening) "Mikro aus" else "Echtes Instrument", vm.notes::toggleListening)
                SmallButton(
                    (if (vm.notes.onGuitar(e.score.clef)) "Griffbrett" else "Klaviatur") + if (keys) " aus" else " an",
                    {
                        vm.updateSettings { it.copy(lessonKeys = !keys) }
                        // Something has to take the answer.
                        if (keys && !vm.notes.listening) vm.notes.toggleListening()
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    val pitches = events.flatMap { ev -> ev.notes.map { it.pitch } }
    val marks = buildMap {
        s.wrongKey?.let { put(it, Palette.again) }
        val wanted = events.getOrNull(s.position)?.notes.orEmpty()
        // Shown once it is over, or when the same place went wrong again and again.
        if (verdict?.right == false && events.size == 1) wanted.forEach { put(it.pitch, Palette.good) }
        s.struck.forEach { put(it, Palette.good) }
        if (verdict?.right == true && events.size == 1) events[0].notes.forEach { put(it.pitch, Palette.good) }
    }
    if (!keys) return
    if (vm.notes.onGuitar(e.score.clef)) {
        Fretboard(fretsFor(pitches), vm.settings.noteLabels, vm.notation, marks, onPress = { vm.notes.press(it) })
    } else {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            PianoKeys(keyRange(pitches, wide = maxWidth > 520.dp), vm.settings.noteLabels, vm.notation, marks, onPress = { vm.notes.press(it) })
        }
    }
}

// endregion

// region placing

@Composable
private fun PlaceView(vm: AppViewModel, s: NoteSession, e: NoteExercise.Place) {
    val verdict = s.verdict
    val placed = s.placed.sorted().map { StaffNote(it) }
    // After a wrong answer the right one stands next to it.
    val events = buildList {
        if (placed.isNotEmpty()) add(ScoreEvent(placed, NoteValue.WHOLE))
        if (verdict?.right == false) add(ScoreEvent(e.targets, NoteValue.WHOLE))
    }
    val color = when (verdict?.right) { true -> Paper.right; false -> Paper.wrong; null -> LocalWidderColors.current.chordsDark }
    Sheet(Modifier.fillMaxWidth()) {
        StaffView(
            Score(events, e.clef), space = 19.dp, minWidth = 13f, guitar = vm.notes.onGuitar(e.clef),
            colors = { i -> if (verdict?.right == false && i == events.lastIndex) Paper.right else color },
            onPlace = if (verdict == null) vm.notes::place else null,
        )
    }
    Text(
        if (e.targets.size == 1) "Tippe auf eine Linie oder in einen Zwischenraum." else "Tippe die ${e.targets.size} Töne übereinander (${s.placed.size} von ${e.targets.size}).",
        Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// endregion

// region pairs

@Composable
private fun PairsView(vm: AppViewModel, s: NoteSession, e: NoteExercise.Pairs) {
    if (s.mismatch != null) LaunchedEffect(s.mismatch) {
        delay(600)
        s.mismatch = null
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            e.pairs.forEachIndexed { i, (_, score, _) ->
                PairTile({ vm.notes.pairLeft(i) }, i in s.matched, s.left == i, s.mismatch?.first == i, paper = true) { StaffView(score, space = 8.dp, minWidth = 8f, guitar = guitarClef(vm, score)) }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (i in e.order) {
                PairTile({ vm.notes.pairRight(i) }, i in s.matched, s.right == i, s.mismatch?.second == i, paper = false) {
                    Text(e.pairs[i].third, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
private fun PairTile(onClick: () -> Unit, matched: Boolean, chosen: Boolean, wrong: Boolean, paper: Boolean, content: @Composable () -> Unit) {
    val base = if (paper) Paper.sheet else MaterialTheme.colorScheme.surfaceContainerHigh
    val color = when {
        matched -> lerp(base, Palette.good, 0.45f)
        wrong -> lerp(base, Palette.again, 0.5f)
        chosen -> lerp(base, LocalWidderColors.current.cards, 0.45f)
        else -> base
    }
    BlockButton(onClick, color, Modifier.fillMaxWidth(), enabled = !matched, padding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        Box(Modifier.height(80.dp), contentAlignment = Alignment.Center) { content() }
    }
}

// endregion

// region tapping

@Composable
private fun TapView(vm: AppViewModel, s: NoteSession, e: NoteExercise.Tap) {
    val time = s.tapTime
    val beat = 60.0 / e.bpm
    val starts = e.score.starts
    val current = if (time != null && time >= -0.02) starts.indexOfLast { it * beat <= time + 0.02 } else null
    val result = s.tapResult
    val soundOf = e.score.events.indices.filter { !e.score.events[it].isRest }
    Sheet(Modifier.fillMaxWidth()) {
        StaffView(
            e.score, space = 13.dp, cursor = current, guitar = false,
            colors = { i -> result?.hits?.getOrNull(soundOf.indexOf(i))?.let { if (it) Paper.right else Paper.wrong } },
        )
    }
    Spacer(Modifier.height(16.dp))
    val color = LocalWidderColors.current.practice
    val counting = time != null && time < 0
    Box(
        Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(26.dp)).background(if (time == null) color.copy(alpha = 0.25f) else color)
            .pointerInput(s.index) {
                // On the way down, not on release: that is when the beat is felt.
                awaitEachGesture {
                    awaitFirstDown().consume()
                    if (s.verdict == null) if (s.tapTime == null) vm.notes.startTapping() else vm.notes.tap()
                    do { val event = awaitPointerEvent() } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (time == null) MaterialTheme.colorScheme.onSurface else contrastOn(color)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                when {
                    s.verdict != null -> "Fertig"
                    time == null -> "Tippen zum Start"
                    counting -> "${(e.score.meter ?: 4) + 1 - ceil(-time / beat).toInt().coerceIn(1, e.score.meter ?: 4)}"
                    else -> "Jetzt!"
                },
                color = ink, style = if (counting) MaterialTheme.typography.displayMedium else MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black,
            )
            Text(
                if (time == null && s.verdict == null) "Ein Takt wird vorgezählt, dann bei jeder Note einmal tippen" + (if (vm.platform.keyboard) " – oder Leertaste" else "") else "${s.taps.size} getippt",
                Modifier.padding(horizontal = 20.dp), color = ink.copy(alpha = 0.8f), textAlign = TextAlign.Center,
            )
        }
    }
}

// endregion

@Composable
private fun Bottom(vm: AppViewModel, s: NoteSession) {
    val notes = vm.notes
    val e = s.exercise
    val verdict = s.verdict
    val color = when (verdict?.right) { true -> Palette.good; false -> Palette.again; null -> LocalWidderColors.current.chords }
    val background = if (verdict != null) color.copy(alpha = 0.2f) else Color.Transparent
    Box(Modifier.fillMaxWidth().background(background).padding(horizontal = 18.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 684.dp).fillMaxWidth()) {
            if (verdict != null) {
                Text(verdict.title, color = if (LocalWidderColors.current.isDark) lerp(color, Color.White, 0.35f) else lerp(color, Color.Black, 0.25f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                if (verdict.detail.isNotEmpty()) Text(verdict.detail, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyLarge)
                // Where one thing was asked, there is one thing to note down.
                e.items.singleOrNull()?.let { OwnNote(vm, OwnNotes.ofItem(it), NoteItems.label(it, vm.notation), MaterialTheme.colorScheme.onSurface) }
                SmallButton("Zurücksetzen", notes::reset, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(4.dp))
            }
            when {
                verdict != null || e is NoteExercise.Info -> Wide(if (e is NoteExercise.Info) "Alles klar" else "Weiter", color, onClick = notes::next)
                e is NoteExercise.Place -> {
                    Wide("Prüfen", color, enabled = s.placed.size == e.targets.size, onClick = notes::checkPlaced)
                    if (s.practice) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { SmallButton("Weiter", notes::next, color = color) }
                }
                else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    SmallButton("Weiß ich nicht", notes::skip, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (s.practice) SmallButton("Weiter", notes::next, color = color)
                }
            }
        }
    }
}

@Composable
internal fun Wide(text: String, color: Color, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shown = if (enabled) color else MaterialTheme.colorScheme.surfaceContainerHighest
    BlockButton(onClick, shown, modifier.fillMaxWidth(), enabled = enabled) {
        Text(text, color = if (enabled) contrastOn(shown) else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
    }
}

// region end

@Composable
private fun LessonEnd(vm: AppViewModel, s: NoteSession) {
    val passed = s.stars > 0
    Box(Modifier.fillMaxSize()) {
        Centered(maxWidth = 520.dp) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Ram(if (passed) RamMood.HAPPY else RamMood.SAD, Modifier.size(170.dp))
                Spacer(Modifier.height(14.dp))
                Text(
                    when {
                        !passed -> "Knapp daneben"
                        s.lesson.kind == LessonKind.TEST -> "Einheit geschafft!"
                        s.mistakes == 0 -> "Fehlerfrei!"
                        else -> "Lektion geschafft!"
                    },
                    style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
                )
                if (passed) Row(Modifier.padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { repeat(3) { StarIcon(it < s.stars, 46.dp) } }
                else Text("Im Test sind ${NoteCourse.TEST_MISTAKES} Fehler erlaubt, es waren ${s.mistakes}. Die Wackelkandidaten kommen beim Auffrischen wieder.", Modifier.padding(vertical = 14.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val asked = s.total + if (s.lesson.kind == LessonKind.TEST) 0 else s.mistakes
                    EndStat("+${s.gained}", "XP", LocalWidderColors.current.cards, Modifier.weight(1f))
                    EndStat("${if (asked == 0) 100 else 100 * (asked - s.mistakes) / asked} %", "richtig", Palette.good, Modifier.weight(1f))
                    EndStat("${s.bestCombo}", "Serie", LocalWidderColors.current.practice, Modifier.weight(1f))
                    EndStat("${s.seconds / 60}:${(s.seconds % 60).toString().padStart(2, '0')}", "Zeit", Palette.easy, Modifier.weight(1f))
                }
                Spacer(Modifier.height(16.dp))
                ClimbStrip(vm.notes.state.climbed, if (passed) RamMood.HAPPY else RamMood.CALM)
                val shaky = s.results.filter { !it.value }.keys.toList()
                if (shaky.isNotEmpty()) Text("Kommt bald wieder: " + shaky.take(6).joinToString(", ") { NoteItems.label(it, vm.notation) }, Modifier.padding(top = 16.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(26.dp))
                Wide("Weiter", LocalWidderColors.current.chords) { vm.back() }
                if (!passed) SmallButton("Nochmal versuchen", {
                    vm.back()
                    vm.notes.start(s.lesson)
                })
            }
        }
        if (passed) Confetti()
    }
}

@Composable
internal fun EndStat(value: String, label: String, color: Color, modifier: Modifier) {
    Column(modifier.border(2.dp, color, RoundedCornerShape(14.dp)).padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// endregion

/** A minute of naming notes, as fast as it goes. */
@Composable
fun NoteSprintScreen(vm: AppViewModel) {
    val s = vm.notes.sprint ?: return
    val accent = LocalWidderColors.current.cards
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 18.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Glyph.CLOSE, "Beenden", { vm.back() })
            ProgressBar(s.left / (NoteSprint.SECONDS * 1000f), if (s.left < 10_000) Palette.again else accent, Modifier.weight(1f).padding(horizontal = 8.dp), height = 14.dp)
            Text("${(s.left + 999) / 1000} s", fontWeight = FontWeight.Bold)
        }
        Centered(maxWidth = 620.dp) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (s.done) {
                    SprintEnd(vm, s)
                    return@Column
                }
                Text("${s.score}", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black, color = accent)
                Spacer(Modifier.height(10.dp))
                val note = NoteItems.noteOf(s.item)!!
                val score = Score.of(note, clef = NoteItems.clefOf(s.item))
                Sheet(Modifier.fillMaxWidth()) { StaffView(score, space = 16.dp, minWidth = 11f, guitar = guitarClef(vm, score)) }
                Spacer(Modifier.height(20.dp))
                if (s.flash != null) LaunchedEffect(s.flash, s.right, s.wrong) {
                    delay(350)
                    s.flash = null
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (row in listOf(0..3, 4..6)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (letter in row) {
                            val flash = s.flash?.takeIf { it.first == letter }
                            val base = when (flash?.second) { true -> Palette.good; false -> Palette.again; null -> MaterialTheme.colorScheme.surfaceContainerHigh }
                            BlockButton({ vm.notes.sprintAnswer(letter) }, base, Modifier.weight(1f)) {
                                Text(StaffNote(letter).name(vm.notation), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = if (flash != null) Color.White else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
                Text("Ein Fehler kostet einen Punkt." + if (vm.platform.keyboard) " Du kannst die Buchstaben auch tippen." else "", Modifier.padding(top = 14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SprintEnd(vm: AppViewModel, s: NoteSprint) {
    Ram(if (s.score > 0) RamMood.HAPPY else RamMood.CALM, Modifier.size(150.dp))
    Text("${s.score}", style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Black, color = LocalWidderColors.current.cards)
    Text(if (s.record) "Neuer Rekord!" else "Noten in einer Minute · Rekord ${vm.notes.state.sprintBest}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    Text(
        "${s.right} richtig, ${s.wrong} daneben" + s.slips.entries.sortedByDescending { it.value }.take(3).let { list -> if (list.isEmpty()) "" else " · am wackligsten: " + list.joinToString(", ") { NoteItems.label(it.key, vm.notation) } },
        Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
    )
    Wide("Nochmal", LocalWidderColors.current.cards, onClick = vm.notes::startSprint)
    SmallButton("Zurück zum Pfad", { vm.back() })
}

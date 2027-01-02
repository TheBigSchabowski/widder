package widder.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.delay
import widder.core.Climb
import widder.core.LessonKind
import widder.core.NoteInstrument
import widder.core.ReadingHelp
import widder.core.ReadingMode
import widder.core.ReadingPiece
import widder.core.currentTimeMillis

private val accent: Color @Composable get() = LocalWidderColors.current.practice

/** Played in the end, but not at once. */
private val Shaky = Color(0xFFC46A00)

/** Playing from the page or by ear on a real instrument: what to play, the playing itself, and how it went. */
@Composable
fun NoteReaderScreen(vm: AppViewModel) {
    val r = vm.notes.reader.reading
    val content: @Composable () -> Unit = {
        when {
            r == null -> Pieces(vm)
            r.done -> ReadingEnd(vm, r)
            else -> ReadingView(vm, r)
        }
    }
    when {
        r?.earOnly == true -> EarPlayTheme(content)
        r?.station != null -> NightPlayTheme(content)
        else -> content()
    }
}

// region choosing

@Composable
private fun Pieces(vm: AppViewModel) {
    val s = vm.settings
    val piano = vm.notes.reader.onPiano
    Column(Modifier.fillMaxSize()) {
        TopBar("Mitspielen", vm::back, subtitle = "Widder hört dir über das Mikrofon zu") {
            SmallButton(s.readingInstrument.label, { vm.updateSettings { it.copy(readingInstrument = NoteInstrument.entries[1 - it.readingInstrument.ordinal]) } }, color = accent)
        }
        Centered(maxWidth = 620.dp) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 40.dp)) {
                ClimbStrip(vm.notes.reader.height, RamMood.CALM, Modifier.padding(top = 6.dp))
                SectionTitle("Wie willst du spielen?")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { for (m in ReadingMode.entries) ModeCard(vm, m) }
                if (s.readingMode != ReadingMode.EAR) {
                    SectionTitle(if (piano) "Hilfe zeigen" else "Griff zeigen")
                    Choices(ReadingHelp.entries, s.readingHelp, { it.label }, accent) { help -> vm.updateSettings { it.copy(readingHelp = help) } }
                }
                SectionTitle(if (s.readingMode == ReadingMode.EAR) "Echo – immer neue Melodien, drei Leben" else "Immer neue Noten")
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { for (p in if (piano) ReadingPiece.pianoExercises else ReadingPiece.exercises) PieceCard(vm, p) }
                SectionTitle("Stücke")
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { for (p in ReadingPiece.songs) PieceCard(vm, p) }
                Spacer(Modifier.height(10.dp))
                AudioDevicesLine(vm)
            }
        }
    }
}

@Composable
private fun ModeCard(vm: AppViewModel, mode: ReadingMode) {
    val on = vm.settings.readingMode == mode
    val base = if (on) accent else MaterialTheme.colorScheme.surfaceContainerHigh
    val ink = if (on) contrastOn(base) else MaterialTheme.colorScheme.onSurface
    BlockButton({ vm.updateSettings { it.copy(readingMode = mode) } }, base, Modifier.fillMaxWidth(), edge = lerp(base, Color.Black, 0.25f), padding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        Column(Modifier.fillMaxWidth()) {
            Text(mode.label, color = ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(mode.text, color = ink.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PieceCard(vm: AppViewModel, piece: ReadingPiece) {
    val mode = vm.settings.readingMode
    val best = vm.notes.reader.best(piece, mode)
    BlockButton({ vm.notes.reader.start(piece) }, MaterialTheme.colorScheme.surfaceContainerHigh, Modifier.fillMaxWidth(), edge = lerp(MaterialTheme.colorScheme.surfaceContainerHigh, Color.Black, 0.25f)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(piece.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                if (piece.text.isNotEmpty()) Text(piece.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (best != null) Text(
                if (mode == ReadingMode.EAR && piece.song == null) "Rekord $best" else "Serie $best",
                Modifier.padding(start = 10.dp), color = accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

// endregion

// region playing

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingView(vm: AppViewModel, r: Reading) {
    val notes = vm.notes
    val reader = notes.reader
    val s = vm.settings
    val byEar = r.phase == ReadingPhase.EAR
    val piano = reader.onPiano
    val mood = when {
        r.ghost != null -> RamMood.SAD
        r.phase == ReadingPhase.SOLVED || r.cheer != null || r.streak >= 5 -> RamMood.HAPPY
        else -> RamMood.CALM
    }
    // Both hands are on the instrument: nobody touches the screen to keep it awake.
    Box(Modifier.fillMaxSize().keepScreenOn()) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Glyph.CLOSE, "Beenden", { vm.back() })
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(r.piece.title, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(
                        when {
                            r.earOnly -> "Runde ${r.part + 1} von ${r.parts.size} · ${r.played} ${if (r.played == 1) "Note" else "Noten"}"
                            r.echo -> "Melodie ${r.page + 1} · ${r.melodies} geschafft"
                            else -> "${r.played} ${if (r.played == 1) "Note" else "Noten"}" + (if (r.parts.size > 1) " · Teil ${r.part + 1} von ${r.parts.size}" else "")
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
                if (r.streak >= 3 && !r.echo) Text(
                    "${r.streak}er-Serie" + if (r.streak >= Climb.DOUBLE_FROM) " ×2" else "", Modifier.padding(end = 4.dp),
                    color = LocalWidderColors.current.cards, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                )
                if (r.echo) Row(Modifier.padding(horizontal = 4.dp)) { repeat(Reading.LIVES) { Heart(it < r.lives) } }
                SmallButton("Fertig", { if (r.played == 0) vm.back() else reader.finish() }, color = accent)
            }
            val sky = when {
                r.earOnly -> ClimbSky.TWILIGHT
                r.station != null -> ClimbSky.NIGHT
                else -> ClimbSky.DAY
            }
            Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp).widthIn(max = 900.dp)) { ClimbStrip(reader.height, mood, sky = sky) }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                if (byEar) Stones(vm, r) else Page(vm, r)
            }
            val help = s.readingHelp
            // By ear only the first note is given away: the rest is the task.
            val waits = !notes.playing && notes.listening && r.phase != ReadingPhase.SOLVED && if (byEar) r.position == reader.firstOf(r) else help == ReadingHelp.LATER
            if (waits) LaunchedEffect(r.page, r.part, r.phase, r.position) {
                // At the very start one still reaches for the guitar.
                delay(NoteReader.HELP_AFTER * if (r.played == 0) 3 else 1)
                reader.reveal()
            }
            val shown = r.revealed || (!byEar && help == ReadingHelp.ALWAYS)
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (r.earOnly && r.phase == ReadingPhase.SOLVED) {
                    val title = when {
                        r.slips == 0 -> "Perfekt rausgehört!"
                        r.slips == 1 -> "Richtig – 1 Wackler"
                        else -> "Geschafft – ${r.slips} Fehlgriffe"
                    }
                    Text(
                        title,
                        Modifier.padding(vertical = 4.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        color = if (r.slips == 0) Palette.good else LocalWidderColors.current.cards,
                    )
                    Row(
                        Modifier.fillMaxWidth().widthIn(max = 520.dp).padding(bottom = 12.dp, top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlayButton(notes.playing, { if (notes.playing) notes.stopSound() else reader.playPart() }, LocalWidderColors.current.chords, size = 48.dp)
                        Wide(
                            if (r.part < r.parts.lastIndex) "Weiter" else "Ergebnis",
                            LocalWidderColors.current.chords,
                            Modifier.weight(1f),
                            onClick = reader::proceed,
                        )
                    }
                } else {
                    if (r.strictRhythm && r.phase == ReadingPhase.NOTES) StrictRhythmStrip(vm, r)
                    Heard(vm)
                    val note = r.note
                    Text(
                        r.hint ?: when {
                            r.phase == ReadingPhase.SOLVED -> if (r.slips <= 1) "Sauber! So sieht das aus." else "Durch! So sieht das aus."
                            shown && note != null -> "${note.name(vm.notation)} – ${reader.placeOf(note)}"
                            byEar -> if (notes.playing) "Hör zu …" else "Jetzt du!"
                            r.mode == ReadingMode.BOTH && r.position == reader.firstOf(r) -> "Und jetzt dasselbe nach Noten"
                            r.played == 0 -> "Spiel die gelb markierte Note"
                            else -> ""
                        },
                        Modifier.heightIn(min = 28.dp).padding(vertical = 2.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        color = if (r.hint != null) LocalWidderColors.current.cards else MaterialTheme.colorScheme.onBackground,
                    )
                    FlowRow(horizontalArrangement = Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) {
                        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                        if (r.station != null) {
                            PlayButton(notes.playing, { if (notes.playing) notes.stopSound() else reader.playPart() }, LocalWidderColors.current.chords, size = 38.dp)
                        }
                        SmallButton(
                            if (notes.playing) "Stopp" else if (byEar) "Nochmal hören" else "Anhören",
                            { if (notes.playing) notes.stopSound() else reader.playPart() },
                            color = LocalWidderColors.current.chords,
                        )
                        r.station?.takeIf { !r.earOnly }?.let { station ->
                            // Inline one-click strict rhythm checkbox directly inside the station.
                            Row(
                                Modifier.clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        vm.updateSettings { it.copy(playPathStrictRhythm = !it.playPathStrictRhythm) }
                                        reader.startStation(station)
                                    }
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = s.playPathStrictRhythm,
                                    onCheckedChange = { checked ->
                                        vm.updateSettings { it.copy(playPathStrictRhythm = checked) }
                                        reader.startStation(station)
                                    },
                                    modifier = Modifier.size(32.dp),
                                    colors = CheckboxDefaults.colors(checkedColor = LocalWidderColors.current.chords, checkmarkColor = contrastOn(LocalWidderColors.current.chords)),
                                )
                                Text("Streng", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = if (s.playPathStrictRhythm) LocalWidderColors.current.chords else quiet)
                            }
                            SmallButton(
                                if (s.playPathListenFirst) "Erst hören: an" else "Erst hören: aus",
                                {
                                    vm.updateSettings { it.copy(playPathListenFirst = !it.playPathListenFirst) }
                                    reader.startStation(station)
                                },
                                color = accent,
                            )
                        }
                        if (!shown && note != null) SmallButton(if (byEar) (if (r.position == reader.firstOf(r)) "Startton zeigen" else "Ton zeigen") else "Hilfe", reader::reveal)
                        if (r.played > 0) SmallButton("Von vorn", reader::restart, color = quiet)
                        SmallButton(if (notes.listening) "Mikro aus" else "Mikro an", notes::toggleListening, color = if (notes.listening) quiet else Palette.again)
                        SmallButton((if (piano) "Klaviatur" else "Griffbrett") + if (s.readingKeys) " aus" else " an", { vm.updateSettings { it.copy(readingKeys = !it.readingKeys) } }, color = quiet)
                        if (s.readingKeys) SmallButton(if (s.noteLabels) "Namen aus" else "Namen an", { vm.updateSettings { it.copy(noteLabels = !it.noteLabels) } }, color = quiet)
                    }
                }
            }
            if (s.readingKeys) {
                val marks = buildMap {
                    r.ghost?.let { put(it.pitch, Palette.again) }
                    if (shown) r.note?.let { put(it.pitch, Palette.good) }
                }
                val pitches = r.piece.notes.map { it.pitch }
                Box(Modifier.widthIn(max = 900.dp).padding(start = 8.dp, end = 8.dp, bottom = 6.dp)) {
                    if (piano) PianoKeys(keyRange(pitches, wide = false), s.noteLabels, vm.notation, marks, onPress = reader::press)
                    else Fretboard(fretsFor(pitches), s.noteLabels, vm.notation, marks, onPress = reader::press)
                }
            } else {
                Spacer(Modifier.height(10.dp))
            }
        }
        r.cheer?.let { cheer ->
            LaunchedEffect(cheer) {
                delay(if (cheer.big) 2600 else 1600)
                if (r.cheer === cheer) r.cheer = null
            }
            if (cheer.big) key(cheer) { Confetti() }
            Box(Modifier.align(Alignment.TopCenter).padding(top = 176.dp).clip(RoundedCornerShape(16.dp)).background(LocalWidderColors.current.cards).padding(horizontal = 20.dp, vertical = 10.dp)) {
                Text(cheer.text, color = contrastOn(LocalWidderColors.current.cards), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
            }
        }
    }
    // In the ear-only game path the user decides when to move on after inspecting the revealed notes.
    if (r.phase == ReadingPhase.SOLVED && !r.earOnly) LaunchedEffect(r.page, r.part) {
        // Long enough to see what one has just heard.
        delay(if (r.mode == ReadingMode.EAR) 2600 else 1200)
        reader.proceed()
    }
}

/** Visual metronome beat pulse, next expected note value, timing feedback and count-in button for strict rhythm mode. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StrictRhythmStrip(vm: AppViewModel, r: Reading) {
    val meter = r.score.meter ?: 4
    val beatMs = (60_000.0 / r.bpm)
    var activeBeat by remember(r.rhythmBeatStartMs, r.bpm) { mutableIntStateOf(0) }
    val startMs = r.rhythmBeatStartMs
    if (startMs != null) {
        LaunchedEffect(startMs, r.bpm, meter) {
            while (true) {
                withFrameMillis { }
                val elapsed = (currentTimeMillis() - startMs).coerceAtLeast(0L)
                activeBeat = ((elapsed / beatMs).toInt()) % meter
            }
        }
    }
    val nextEvent = r.score.events.getOrNull(r.position)
    val durationText = nextEvent?.let {
        val beats = if (it.beats % 1.0 == 0.0) "${it.beats.toInt()}" else "${it.beats}"
        val shortName = it.value.label.removeSuffix(" Note")
        "${if (it.dotted) "pkt. " else ""}$shortName ($beats)"
    }
    val feedback = r.rhythmFeedback
    val feedbackColor = when {
        feedback == null -> MaterialTheme.colorScheme.onSurfaceVariant
        feedback.startsWith("Zu ") -> Palette.hard
        else -> Palette.good
    }
    // FlowRow keeps beats/BPM/feedback/Einzählen on one line on desktop and wraps cleanly on narrow phones.
    FlowRow(
        Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(meter) { i ->
                val lit = startMs != null && i == activeBeat
                val color = when {
                    lit && i == 0 -> LocalWidderColors.current.cards
                    lit -> LocalWidderColors.current.chords
                    else -> MaterialTheme.colorScheme.onBackground.copy(alpha = 0.22f)
                }
                Box(Modifier.size(if (i == 0) 11.dp else 9.dp).background(color, CircleShape))
            }
        }
        Text("${r.bpm.toInt()} BPM", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (durationText != null) {
            Text(durationText, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = LocalWidderColors.current.chords)
        }
        if (feedback != null) {
            Text(feedback, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = feedbackColor, maxLines = 1)
        }
        SmallButton("Einzählen", { vm.notes.countIn(meter, r.bpm) }, color = LocalWidderColors.current.cards)
    }
}

/** The written music: all of it, or the part at hand. */
@Composable
private fun Page(vm: AppViewModel, r: Reading) {
    val score = r.shown
    val from = if (r.parts.size == 1) 0 else r.range.first
    val solved = r.phase == ReadingPhase.SOLVED
    val at = r.position - from
    val sounding = r.sounding?.takeIf { vm.notes.playing }
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // Big enough to read with the guitar on one's lap: on a phone a bar per line.
        val space = ((maxWidth - 28.dp) / 19f).coerceIn(12.dp, 18.dp)
        Box(Modifier.verticalScroll(scroll)) {
            Sheet(Modifier.fillMaxWidth()) {
                StaffView(
                    score, onRow = { scroll.showRow(it) }, space = space, guitar = !vm.notes.reader.onPiano, cursor = sounding ?: at.takeIf { !solved }, ghost = r.ghost.takeIf { sounding == null },
                    labels = if (solved) score.events.map { e -> e.notes.firstOrNull()?.name(vm.notation).orEmpty() } else emptyList(),
                    colors = { i -> if (i >= at && !solved) null else if (i + from in r.missed) Shaky else Paper.right },
                )
            }
        }
    }
}

/** The melody to repeat: a stone in the water for each note. They light up as it sounds and turn green when played. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Stones(vm: AppViewModel, r: Reading) {
    val events = r.shown.events
    val from = if (r.parts.size == 1) 0 else r.range.first
    val sounding = r.sounding?.takeIf { vm.notes.playing }
    Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        PlayButton(vm.notes.playing, { if (vm.notes.playing) vm.notes.stopSound() else vm.notes.reader.playPart() }, LocalWidderColors.current.chords, size = 76.dp)
        Spacer(Modifier.height(18.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            events.forEachIndexed { i, e ->
                val note = e.notes.firstOrNull() ?: return@forEachIndexed
                val place = i + from
                val done = place < r.position
                val now = place == r.position && !vm.notes.playing
                val color = when {
                    sounding == i -> LocalWidderColors.current.chords
                    done -> if (place in r.missed) Shaky else Palette.good
                    now -> if (r.ghost != null) Palette.again else LocalWidderColors.current.cards
                    else -> MaterialTheme.colorScheme.surfaceContainerHighest
                }
                val size by animateDpAsState(if (sounding == i || now) 62.dp else 50.dp)
                Box(Modifier.size(62.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(size).background(color, CircleShape), contentAlignment = Alignment.Center) {
                        val text = if (done || (now && r.revealed)) note.name(vm.notation) else if (now) "?" else ""
                        Text(text, color = contrastOn(color), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                    }
                }
            }
        }
    }
}

@Composable
private fun Heart(full: Boolean) {
    val color = if (full) Palette.again else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
    Canvas(Modifier.size(22.dp).padding(2.dp)) {
        val w = size.width
        val h = size.height
        drawPath(
            Path().apply {
                moveTo(w * 0.5f, h * 0.95f)
                cubicTo(-w * 0.35f, h * 0.35f, w * 0.2f, -h * 0.2f, w * 0.5f, h * 0.28f)
                cubicTo(w * 0.8f, -h * 0.2f, w * 1.35f, h * 0.35f, w * 0.5f, h * 0.95f)
            },
            color,
        )
    }
}

/** What the microphone hears, with a needle like a tuner's. */
@Composable
private fun Heard(vm: AppViewModel) {
    val pitch = vm.notes.heard
    val cents = vm.notes.heardCents
    val color = if (abs(cents) <= 12) Palette.good else Palette.hard
    Row(Modifier.width(300.dp).height(34.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            when {
                !vm.notes.listening -> "Mikro ist aus"
                pitch != null -> noteName(pitch, vm.notation)
                else -> "Ich höre zu …"
            },
            Modifier.width(if (pitch != null && vm.notes.listening) 64.dp else 130.dp), maxLines = 1, fontWeight = FontWeight.Bold,
            style = if (pitch != null && vm.notes.listening) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyMedium,
            color = if (pitch != null) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BoxWithConstraints(Modifier.weight(1f).height(18.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().height(4.dp).background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.12f), CircleShape))
            Box(Modifier.width(2.dp).fillMaxHeight().background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f)))
            if (vm.notes.listening && pitch != null) Box(Modifier.offset(x = (maxWidth / 2 - 7.dp) * (cents / 50f)).size(14.dp).background(color, CircleShape))
        }
    }
}

// endregion

@Composable
private fun ReadingEnd(vm: AppViewModel, r: Reading) {
    val station = r.station
    val passed = if (station != null) r.completed && r.earnedStars > 0 else r.share >= 80
    val good = if (station != null) passed else r.share >= 80
    val reader = vm.notes.reader
    val nextStation = if (station != null && passed) vm.notes.playCourse.nextAfter(station.id) else null
    Box(Modifier.fillMaxSize()) {
        Centered(maxWidth = 520.dp) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Ram(if (good) RamMood.HAPPY else RamMood.CALM, Modifier.size(120.dp))
                Text(
                    when {
                        station != null && r.completed && !passed -> "Knapp daneben"
                        station != null && passed && station.kind == LessonKind.TEST -> "Einheit geschafft!"
                        station != null && passed && r.share == 100 -> "Fehlerfrei!"
                        station != null && passed -> "Station geschafft!"
                        r.echo -> if (r.melodies == 1) "1 Melodie gemerkt!" else "${r.melodies} Melodien gemerkt!"
                        r.share == 100 -> "Fehlerfrei!"
                        good -> "Stark gespielt!"
                        else -> "Dranbleiben!"
                    },
                    Modifier.padding(top = 12.dp, bottom = if (station != null && r.completed) 6.dp else 16.dp),
                    style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
                )
                if (station != null && r.completed) {
                    if (passed) {
                        Row(Modifier.padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            repeat(3) { StarIcon(it < r.earnedStars, 42.dp) }
                        }
                    } else {
                        Text(
                            "Im Test brauchst du mindestens 80 % auf Anhieb – du hattest ${r.share} %.",
                            Modifier.padding(bottom = 14.dp),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EndStat("${r.played}", if (r.played == 1) "Note" else "Noten", LocalWidderColors.current.chords, Modifier.weight(1f))
                    EndStat("${r.share} %", "auf Anhieb", Palette.good, Modifier.weight(1f))
                    EndStat("${r.bestStreak}", "Serie", accent, Modifier.weight(1f))
                    EndStat("${r.perMinute}", "pro Minute", Palette.easy, Modifier.weight(1f))
                }
                val shaky = r.wrong.entries.sortedByDescending { it.value }.take(4)
                val rhythmSummary = if (r.strictRhythm) {
                    if (r.rhythmSlips == 0) " · Alles im Takt!" else " · ${r.rhythmSlips}× aus dem Takt"
                } else ""
                Text(
                    "+${r.gained} XP · ${r.meters} m geklettert$rhythmSummary" + if (shaky.isEmpty()) "" else " · am wackligsten: " + shaky.joinToString(", ") { "${it.key.name(vm.notation)} (${reader.placeOf(it.key)})" },
                    Modifier.padding(vertical = 14.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ClimbStrip(
                    reader.height,
                    if (good) RamMood.HAPPY else RamMood.CALM,
                    sky = when {
                        r.earOnly -> ClimbSky.TWILIGHT
                        station != null -> ClimbSky.NIGHT
                        else -> ClimbSky.DAY
                    },
                )
                r.detuned?.let { cents ->
                    Column(
                        Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.hard.copy(alpha = 0.18f)).padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("${if (reader.onPiano) "Dein Klavier" else "Deine Gitarre"} klingt etwa ${abs(cents)} Cent zu ${if (cents > 0) "hoch" else "tief"}.", textAlign = TextAlign.Center)
                        SmallButton("Zum Stimmgerät", { vm.back(); vm.open(Screen.Practice) }, color = accent)
                    }
                }
                Spacer(Modifier.height(24.dp))
                if (station != null) {
                    val backLabel = if (r.earOnly) "Zurück zum Gehör-Pfad" else "Zurück zum Spiel-Pfad"
                    val launch: (widder.core.PlayStation) -> Unit = { target ->
                        if (r.earOnly) reader.startEarStation(target) else reader.startStation(target)
                    }
                    if (nextStation != null) {
                        Wide("Nächste Station", LocalWidderColors.current.chords) { launch(nextStation) }
                        Spacer(Modifier.height(8.dp))
                        Row {
                            SmallButton("Nochmal", { launch(station) }, color = accent)
                            SmallButton(backLabel, { vm.back() }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Wide("Nochmal", accent) { launch(station) }
                        SmallButton(backLabel, { vm.back() }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Wide("Nochmal", accent) { reader.start(r.piece) }
                    Row {
                        SmallButton("Was anderes spielen", reader::choose)
                        SmallButton("Zurück", { vm.back() }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (good) Confetti()
    }
}

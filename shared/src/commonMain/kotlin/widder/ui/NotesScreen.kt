package widder.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import widder.core.LessonKind
import widder.core.NoteInstrument
import widder.core.NoteLesson
import widder.core.NotePathMode
import widder.core.NoteUnit
import widder.core.PlayStation
import widder.core.PlayUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A chunky button standing on a darker edge that sinks in when pressed. */
@Composable
fun BlockButton(
    onClick: () -> Unit, color: Color, modifier: Modifier = Modifier, enabled: Boolean = true, edge: Color = lerp(color, Color.Black, 0.28f),
    shape: Shape = RoundedCornerShape(16.dp), padding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 14.dp), content: @Composable BoxScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val sink = if (pressed) 4.dp else 0.dp
    Box(modifier.clickable(source, null, enabled = enabled, onClick = onClick)) {
        Box(Modifier.matchParentSize().padding(top = 4.dp).background(edge, shape))
        Box(Modifier.fillMaxWidth().padding(top = sink, bottom = 4.dp - sink).background(color, shape).padding(padding), contentAlignment = Alignment.Center, content = content)
    }
}

@Composable
private fun unitColor(index: Int): Color {
    val c = LocalWidderColors.current
    return listOf(c.chords, c.cards, c.practice, Palette.easy, Palette.good, Palette.again)[index % 6]
}

/** Muted, luminous unit accents that read crisply on the deep night background of the play path. */
private fun playUnitColor(index: Int): Color = listOf(
    Color(0xFF3E8F98),
    Color(0xFF6B59B5),
    Color(0xFF4772B8),
    Color(0xFF9E6B3B),
    Color(0xFF3F8A68),
    Color(0xFF8C5278),
)[index % 6]

/**
 * The Notenlesen hub hosts three parallel paths: the bright learning path ([NotePathMode.QUIZ]),
 * the night-blue hands-on play path ([NotePathMode.PLAY]), and the twilight ear-only listening
 * game ([NotePathMode.EAR]), cycled with left/right arrows, a sideways swipe or the tab switch.
 */
@Composable
fun NotesScreen(vm: AppViewModel) {
    Box(Modifier.fillMaxSize().swipeSideways(vm.notes::stepPathMode)) {
        Crossfade(vm.notes.pathMode, animationSpec = tween(350)) { mode ->
            when (mode) {
                NotePathMode.QUIZ -> QuizPathScreen(vm)
                NotePathMode.PLAY -> NightPlayTheme { PlayPathScreen(vm) }
                NotePathMode.EAR -> EarPlayTheme { EarPathScreen(vm) }
            }
        }
    }
}

/** Compact 3-way switch between the learning path, the dark play path and the twilight ear-only path. */
@Composable
private fun PathModeSwitch(vm: AppViewModel, current: NotePathMode, modifier: Modifier = Modifier) {
    val track = when (current) {
        NotePathMode.QUIZ -> MaterialTheme.colorScheme.surfaceContainerHigh
        NotePathMode.PLAY -> Color(0xFF141B33)
        NotePathMode.EAR -> Color(0xFF211336)
    }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val tabs = listOf(
        Triple(NotePathMode.QUIZ, "Lernpfad", LocalWidderColors.current.cards),
        Triple(NotePathMode.PLAY, "☾ Spiel", Color(0xFF4FD1C5)),
        Triple(NotePathMode.EAR, "♪ Gehör", Color(0xFFE57BA6)),
    )
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(track).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((mode, label, active) in tabs) {
            val on = mode == current
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (on) active else Color.Transparent)
                    .clickable { vm.notes.selectPathMode(mode) }
                    .padding(vertical = 9.dp, horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = if (on) contrastOn(active) else quiet,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The way through the course: units one below the other, their lessons as stones on a winding path. */
@Composable
private fun QuizPathScreen(vm: AppViewModel) {
    val notes = vm.notes
    val course = notes.course
    val state = notes.state
    val next = course.next(state)
    val here = next?.let { n -> course.units.indexOfFirst { u -> n in u.lessons } } ?: 0
    // The first item is the top panel, which one wants to see at the very start.
    val list = rememberLazyListState(initialFirstVisibleItemIndex = if (here == 0) 0 else here + 1)
    Column(Modifier.fillMaxSize()) {
        TopBar("Notenlesen", vm::back, subtitle = "${state.stars.size} von ${course.lessons.size} Lektionen · ${state.stars.values.sum()} Sterne") {
            SmallButton(if (vm.settings.noteInstrument == NoteInstrument.PIANO) "Klavier" else "Gitarre", {
                vm.updateSettings { it.copy(noteInstrument = NoteInstrument.entries[1 - it.noteInstrument.ordinal]) }
                vm.toast(if (vm.settings.noteInstrument == NoteInstrument.GUITAR) "Du antwortest jetzt auf dem Griffbrett" else "Du antwortest jetzt auf der Klaviatur")
            })
            SmallButton("☾ ›", vm.notes::togglePathMode, color = LocalWidderColors.current.practice)
        }
        Centered(maxWidth = 620.dp) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 60.dp)) {
                item { Today(vm) }
                items(course.units.size) { i -> UnitPath(vm, i, course.units[i], next) }
                item {
                    Column(Modifier.fillMaxWidth().padding(top = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Ram(if (next == null) RamMood.HAPPY else RamMood.CALM, Modifier.size(96.dp))
                        Text(
                            if (next == null) "Durch! Du liest Noten in zwei Schlüsseln." else "Hier oben wartet dein Ziel: Akkorde, Tonarten und zwei Schlüssel vom Blatt.",
                            Modifier.padding(top = 8.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** What keeps the notes alive besides the path: playing from the page, the review and the sprint. */
@Composable
private fun Today(vm: AppViewModel) {
    val notes = vm.notes
    val due = notes.course.dueCount(notes.state)
    ClimbStrip(vm.notes.state.climbed, RamMood.CALM, Modifier.padding(top = 4.dp, bottom = 10.dp))
    PathModeSwitch(vm, current = NotePathMode.QUIZ, Modifier.padding(bottom = 8.dp))
    if (vm.platform.keyboard) {
        Text(
            "← → wechselt zwischen Lernpfad, dunklem Spiel-Pfad und Gehör-Pfad",
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    SideCard(
        "Mitspielen", "Auf deinem Instrument: nach Noten oder nach Gehör", LocalWidderColors.current.practice,
        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp),
    ) { vm.open(Screen.NoteReader) }
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val muted = MaterialTheme.colorScheme.surfaceContainerHighest
        SideCard("Auffrischen", if (due > 0) "$due fällig" else if (notes.state.items.isEmpty()) "Nach Lektion 1" else "Alles frisch", if (due > 0) Palette.good else muted, Modifier.weight(1f), notes::startReview)
        SideCard("Blitzrunde", if (notes.state.sprintBest > 0) "Rekord: ${notes.state.sprintBest}" else "60 Sekunden", LocalWidderColors.current.cards, Modifier.weight(1f), notes::startSprint)
    }
}

/** Dark moonlit winding path where every station is played directly on the real instrument. */
@Composable
private fun PlayPathScreen(vm: AppViewModel) {
    val notes = vm.notes
    val course = notes.playCourse
    val state = notes.state
    val next = course.next(state)
    val here = next?.let { n -> course.units.indexOfFirst { u -> n in u.stations } } ?: 0
    val list = rememberLazyListState(initialFirstVisibleItemIndex = if (here == 0) 0 else here + 1)
    val instrument = vm.settings.readingInstrument
    Column(Modifier.fillMaxSize()) {
        TopBar(
            "Spiel-Pfad", vm::back,
            subtitle = "${state.playStars.size} von ${course.stations.size} Stationen · ${state.playStars.values.sum()} Sterne",
        ) {
            SmallButton(instrument.label, {
                vm.updateSettings { it.copy(readingInstrument = NoteInstrument.entries[1 - it.readingInstrument.ordinal]) }
                vm.toast(if (vm.settings.readingInstrument == NoteInstrument.GUITAR) "Du spielst jetzt auf der Gitarre" else "Du spielst jetzt auf dem Klavier")
            }, color = LocalWidderColors.current.chords)
            SmallButton("‹ Pfad", notes::togglePathMode, color = LocalWidderColors.current.cards)
        }
        Centered(maxWidth = 620.dp) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 60.dp)) {
                item { PlayToday(vm) }
                items(course.units.size) { i -> PlayUnitPath(vm, i, course.units[i], next) }
                item {
                    Column(Modifier.fillMaxWidth().padding(top = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Ram(if (next == null) RamMood.HAPPY else RamMood.CALM, Modifier.size(96.dp))
                        Text(
                            if (next == null) "Geschafft! Du spielst vom Blatt bis zum 12. Bund." else "Hier wartet dein Ziel: frei vom Blatt auf deiner Gitarre.",
                            Modifier.padding(top = 8.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** Header of the dark play path: moonlit climb strip, path switch, strict-rhythm checkbox and listening controls. */
@Composable
private fun PlayToday(vm: AppViewModel) {
    val listenFirst = vm.settings.playPathListenFirst
    val strict = vm.settings.playPathStrictRhythm
    val bpm = vm.settings.playPathBpm
    val accent = LocalWidderColors.current.chords
    ClimbStrip(vm.notes.reader.height, RamMood.CALM, Modifier.padding(top = 4.dp, bottom = 10.dp), sky = ClimbSky.NIGHT)
    PathModeSwitch(vm, current = NotePathMode.PLAY, Modifier.padding(bottom = 10.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, LocalWidderColors.current.panelBorder, RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Text(
            "Direkt auf deinem Instrument nachspielen – ab C, D, E bis zum 12. Bund. Mit Anhören-Knopf oder Leertaste jederzeit vorhören.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Choices(
            options = listOf(false, true),
            selected = listenFirst,
            label = { if (it) "Erst hören, dann spielen" else "Nach Noten" },
            color = accent,
        ) { value -> vm.updateSettings { it.copy(playPathListenFirst = value) } }
        Spacer(Modifier.height(10.dp))
        // One-click strict rhythm toggle checking written durations (quarters, halves, eighths, rests).
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .clickable { vm.updateSettings { it.copy(playPathStrictRhythm = !it.playPathStrictRhythm) } }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = strict,
                onCheckedChange = { checked -> vm.updateSettings { it.copy(playPathStrictRhythm = checked) } },
                colors = CheckboxDefaults.colors(checkedColor = accent, checkmarkColor = contrastOn(accent)),
            )
            Column(Modifier.weight(1f)) {
                Text("Streng (Notenwerte prüfen)", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Halbe, Viertel, Achtel und Pausen im Takt spielen",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (strict) {
            Spacer(Modifier.height(6.dp))
            Choices(
                options = listOf(null, 60, 75, 90, 110),
                selected = bpm,
                label = { it?.let { "$it BPM" } ?: "Standard" },
                color = accent,
            ) { chosen -> vm.updateSettings { it.copy(playPathBpm = chosen) } }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            SmallButton("Freies Mitspielen & Echo ›", { vm.open(Screen.NoteReader) }, color = accent)
        }
    }
}

/** Luminous twilight unit accents for the third (ear-only) game path. */
private fun earUnitColor(index: Int): Color = listOf(
    Color(0xFFC85D8E),
    Color(0xFF9161BF),
    Color(0xFFC97852),
    Color(0xFF7B6DC8),
    Color(0xFFB55D7B),
    Color(0xFF8C5CA8),
)[index % 6]

/** Third Notenlesen path: listen first without notation, play back on the instrument, then reveal the score and result. */
@Composable
private fun EarPathScreen(vm: AppViewModel) {
    val notes = vm.notes
    val course = notes.playCourse
    val state = notes.state
    val next = course.nextEar(state)
    val here = next?.let { n -> course.units.indexOfFirst { u -> n in u.stations } } ?: 0
    val list = rememberLazyListState(initialFirstVisibleItemIndex = if (here == 0) 0 else here + 1)
    val instrument = vm.settings.readingInstrument
    Column(Modifier.fillMaxSize()) {
        TopBar(
            "Gehör-Pfad", vm::back,
            subtitle = "${state.earStars.size} von ${course.stations.size} Stationen · ${state.earStars.values.sum()} Sterne",
        ) {
            SmallButton(instrument.label, {
                vm.updateSettings { it.copy(readingInstrument = NoteInstrument.entries[1 - it.readingInstrument.ordinal]) }
                vm.toast(if (vm.settings.readingInstrument == NoteInstrument.GUITAR) "Du spielst jetzt auf der Gitarre" else "Du spielst jetzt auf dem Klavier")
            }, color = LocalWidderColors.current.chords)
            SmallButton("‹ Spiel", { notes.stepPathMode(-1) }, color = LocalWidderColors.current.cards)
        }
        Centered(maxWidth = 620.dp) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 60.dp)) {
                item { EarToday(vm) }
                items(course.units.size) { i -> EarUnitPath(vm, i, course.units[i], next) }
                item {
                    Column(Modifier.fillMaxWidth().padding(top = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Ram(if (next == null) RamMood.HAPPY else RamMood.CALM, Modifier.size(96.dp))
                        Text(
                            if (next == null) "Geschafft! Dein Gehör trifft jede Lage auf Anhieb." else "Hier wartet dein Ziel: Melodien blind raushören und direkt spielen.",
                            Modifier.padding(top = 8.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EarToday(vm: AppViewModel) {
    val accent = LocalWidderColors.current.chords
    ClimbStrip(vm.notes.reader.height, RamMood.CALM, Modifier.padding(top = 4.dp, bottom = 10.dp), sky = ClimbSky.TWILIGHT)
    PathModeSwitch(vm, current = NotePathMode.EAR, Modifier.padding(bottom = 10.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, LocalWidderColors.current.panelBorder, RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Text(
            "Nur raushören & nachspielen: Erst hörst du eine Phrase ohne Noten, danach siehst du die Noten und ob es richtig war. Erst auf „Weiter“ geht es zur nächsten Runde.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            SmallButton("Freies Mitspielen & Echo ›", { vm.open(Screen.NoteReader) }, color = accent)
        }
    }
}

@Composable
private fun EarUnitPath(vm: AppViewModel, index: Int, unit: PlayUnit, next: PlayStation?) {
    val state = vm.notes.state
    val color = earUnitColor(index)
    val reached = unit.stations.any { vm.notes.playCourse.isOpenEar(it.id, state) }
    val banner = if (reached) color else MaterialTheme.colorScheme.surfaceContainerHighest
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 26.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(banner)
                .border(1.dp, if (reached) Color.White.copy(alpha = 0.14f) else Color.Transparent, RoundedCornerShape(18.dp))
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            val ink = contrastOn(banner)
            Column {
                Text("EINHEIT ${index + 1}", color = ink.copy(alpha = 0.78f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text(unit.title, color = ink, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(unit.subtitle, color = ink.copy(alpha = 0.86f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        unit.stations.forEachIndexed { i, station ->
            val swing = sin(i * PI / 2.6).toFloat() * (if (index % 2 == 0) 78 else -78)
            EarStone(vm, station, color, current = station == next, Modifier.offset(x = swing.dp))
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun EarStone(vm: AppViewModel, station: PlayStation, color: Color, current: Boolean, modifier: Modifier) {
    val state = vm.notes.state
    val open = vm.notes.playCourse.isOpenEar(station.id, state)
    val stars = state.earStars[station.id]
    val fill = if (open) color else MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = if (open) contrastOn(fill) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    Column(modifier.width(176.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (current) {
            val bounce by rememberInfiniteTransition().animateFloat(0f, 6f, infiniteRepeatable(tween(650), RepeatMode.Reverse))
            Text(
                "START",
                Modifier.offset(y = (-bounce).dp).padding(bottom = 6.dp).clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFFFE1A8)).padding(horizontal = 14.dp, vertical = 6.dp),
                color = Color(0xFF1D0E2B), fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelLarge,
            )
        }
        BlockButton(
            {
                if (open) vm.notes.startEarStation(station)
                else vm.toast("Erst die Stationen davor – oder direkt den Test dieser Einheit spielen")
            },
            fill, Modifier.size(78.dp, 74.dp), shape = CircleShape, padding = PaddingValues(0.dp),
        ) {
            Canvas(Modifier.size(78.dp, 70.dp)) { lessonSign(station.kind, ink) }
        }
        Row(Modifier.padding(top = 4.dp)) {
            if (stars != null) repeat(3) { i -> StarIcon(i < stars, 16.dp) }
        }
        Text(
            station.title, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (open) 0.94f else 0.48f),
        )
    }
}

@Composable
private fun PlayUnitPath(vm: AppViewModel, index: Int, unit: PlayUnit, next: PlayStation?) {
    val state = vm.notes.state
    val color = playUnitColor(index)
    val reached = unit.stations.any { vm.notes.playCourse.isOpen(it.id, state) }
    val banner = if (reached) color else MaterialTheme.colorScheme.surfaceContainerHighest
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 26.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(banner)
                .border(1.dp, if (reached) Color.White.copy(alpha = 0.14f) else Color.Transparent, RoundedCornerShape(18.dp))
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            val ink = contrastOn(banner)
            Column {
                Text("EINHEIT ${index + 1}", color = ink.copy(alpha = 0.78f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text(unit.title, color = ink, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(unit.subtitle, color = ink.copy(alpha = 0.86f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        unit.stations.forEachIndexed { i, station ->
            val swing = sin(i * PI / 2.6).toFloat() * (if (index % 2 == 0) 78 else -78)
            PlayStone(vm, station, color, current = station == next, Modifier.offset(x = swing.dp))
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PlayStone(vm: AppViewModel, station: PlayStation, color: Color, current: Boolean, modifier: Modifier) {
    val state = vm.notes.state
    val open = vm.notes.playCourse.isOpen(station.id, state)
    val stars = state.playStars[station.id]
    val fill = if (open) color else MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = if (open) contrastOn(fill) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    Column(modifier.width(176.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (current) {
            val bounce by rememberInfiniteTransition().animateFloat(0f, 6f, infiniteRepeatable(tween(650), RepeatMode.Reverse))
            Text(
                "START",
                Modifier.offset(y = (-bounce).dp).padding(bottom = 6.dp).clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFF7E8B5)).padding(horizontal = 14.dp, vertical = 6.dp),
                color = Color(0xFF0C1226), fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelLarge,
            )
        }
        BlockButton(
            {
                if (open) vm.notes.startPlayStation(station)
                else vm.toast("Erst die Stationen davor – oder direkt den Test dieser Einheit spielen")
            },
            fill, Modifier.size(78.dp, 74.dp), shape = CircleShape, padding = PaddingValues(0.dp),
        ) {
            Canvas(Modifier.size(78.dp, 70.dp)) { lessonSign(station.kind, ink) }
        }
        Row(Modifier.padding(top = 4.dp)) {
            if (stars != null) repeat(3) { i -> StarIcon(i < stars, 16.dp) }
        }
        Text(
            station.title, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (open) 0.94f else 0.48f),
        )
    }
}

@Composable
private fun SideCard(title: String, text: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    BlockButton(onClick, color, modifier) {
        Column(Modifier.fillMaxWidth()) {
            val ink = contrastOn(color)
            Text(title, color = ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(text, color = ink.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
    }
}

@Composable
private fun UnitPath(vm: AppViewModel, index: Int, unit: NoteUnit, next: NoteLesson?) {
    val state = vm.notes.state
    val color = unitColor(index)
    val reached = unit.lessons.any { vm.notes.course.isOpen(it.id, state) }
    val banner = if (reached) color else MaterialTheme.colorScheme.surfaceContainerHighest
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 26.dp).clip(RoundedCornerShape(18.dp)).background(banner).padding(horizontal = 18.dp, vertical = 14.dp)) {
            val ink = contrastOn(banner)
            Column {
                Text("EINHEIT ${index + 1}", color = ink.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text(unit.title, color = ink, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(unit.subtitle, color = ink.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        unit.lessons.forEachIndexed { i, lesson ->
            // Every other unit swings the other way round.
            val swing = sin(i * PI / 2.6).toFloat() * (if (index % 2 == 0) 78 else -78)
            Stone(vm, lesson, color, current = lesson == next, Modifier.offset(x = swing.dp))
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun Stone(vm: AppViewModel, lesson: NoteLesson, color: Color, current: Boolean, modifier: Modifier) {
    val state = vm.notes.state
    val open = vm.notes.course.isOpen(lesson.id, state)
    val stars = state.stars[lesson.id]
    val fill = if (open) color else MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = if (open) contrastOn(fill) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    Column(modifier.width(170.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (current) {
            val bounce by rememberInfiniteTransition().animateFloat(0f, 6f, infiniteRepeatable(tween(650), RepeatMode.Reverse))
            Text(
                "START",
                Modifier.offset(y = (-bounce).dp).padding(bottom = 6.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.onBackground).padding(horizontal = 14.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.background, fontWeight = FontWeight.Black, style = MaterialTheme.typography.labelLarge,
            )
        }
        BlockButton(
            {
                if (open) vm.notes.start(lesson) else vm.toast("Erst die Lektionen davor – oder direkt den Test der aktuellen Einheit machen")
            },
            fill, Modifier.size(78.dp, 74.dp), shape = CircleShape, padding = PaddingValues(0.dp),
        ) {
            Canvas(Modifier.size(78.dp, 70.dp)) { lessonSign(lesson.kind, ink) }
        }
        Row(Modifier.padding(top = 4.dp)) {
            if (stars != null) repeat(3) { i -> StarIcon(i < stars, 16.dp) }
        }
        Text(
            lesson.title, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge, fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (open) 0.9f else 0.5f),
        )
    }
}

@Composable
fun StarIcon(on: Boolean, size: Dp) {
    val off = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    Canvas(Modifier.size(size)) { star(Offset(this.size.width / 2, this.size.height / 2), this.size.width * 0.48f, if (on) Color(0xFFFFC53D) else off) }
}

private fun DrawScope.star(c: Offset, r: Float, color: Color) {
    drawPath(
        Path().apply {
            for (i in 0 until 10) {
                val a = -PI / 2 + i * PI / 5
                val d = if (i % 2 == 0) r else r * 0.48f
                val x = c.x + d * cos(a).toFloat()
                val y = c.y + d * sin(a).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        },
        color,
    )
}

/** A quarter note for a lesson, two beamed eighths for a song, a star for the test. */
private fun DrawScope.lessonSign(kind: LessonKind, color: Color) {
    val s = size.height / 7.2f
    val c = Offset(size.width / 2, size.height / 2)
    fun head(x: Float, y: Float) = withTransform({
        translate(x, y)
        scale(s, s, Offset.Zero)
    }) { drawPath(MusicGlyph.HEAD_BLACK.path, color) }
    when (kind) {
        LessonKind.TEST, LessonKind.REVIEW -> star(c, s * 2.3f, color)
        LessonKind.LESSON -> {
            head(c.x - 0.6f * s, c.y + 1.4f * s)
            drawRect(color, Offset(c.x + 0.4f * s, c.y - 2.1f * s), Size(0.18f * s, 3.4f * s))
        }
        LessonKind.SONG -> {
            head(c.x - 1.9f * s, c.y + 1.5f * s)
            head(c.x + 0.7f * s, c.y + 1.5f * s)
            drawRect(color, Offset(c.x - 0.9f * s, c.y - 1.8f * s), Size(0.18f * s, 3.2f * s))
            drawRect(color, Offset(c.x + 1.7f * s, c.y - 1.8f * s), Size(0.18f * s, 3.2f * s))
            drawRect(color, Offset(c.x - 0.9f * s, c.y - 1.8f * s), Size(2.78f * s, 0.6f * s))
        }
    }
}

package widder.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import widder.core.NoteUnit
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

/** The way through the course: units one below the other, their lessons as stones on a winding path. */
@Composable
fun NotesScreen(vm: AppViewModel) {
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
    SideCard(
        "Mitspielen", "Auf deinem Instrument: nach Noten oder nach Gehör", LocalWidderColors.current.practice,
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
    ) { vm.open(Screen.NoteReader) }
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val muted = MaterialTheme.colorScheme.surfaceContainerHighest
        SideCard("Auffrischen", if (due > 0) "$due fällig" else if (notes.state.items.isEmpty()) "Nach Lektion 1" else "Alles frisch", if (due > 0) Palette.good else muted, Modifier.weight(1f), notes::startReview)
        SideCard("Blitzrunde", if (notes.state.sprintBest > 0) "Rekord: ${notes.state.sprintBest}" else "60 Sekunden", LocalWidderColors.current.cards, Modifier.weight(1f), notes::startSprint)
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

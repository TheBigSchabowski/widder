package widder.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import widder.core.MapDegree
import widder.core.MindMap
import widder.core.MindMapSet
import widder.music.Chord
import widder.music.Key

/** Where the bubbles lie, in shares of the square's side. */
object MindMapLayout {
    const val TONIC_RADIUS = 0.1f
    const val RADIUS = 0.08f
    private const val RING = 0.385f

    /** The I in the middle, the others clockwise from the top. */
    fun center(degree: MapDegree): Offset {
        val i = MapDegree.around.indexOf(degree)
        if (i < 0) return Offset(0.5f, 0.5f)
        val angle = -PI / 2 + 2 * PI * i / MapDegree.around.size
        return Offset(0.5f + RING * cos(angle).toFloat(), 0.5f + RING * sin(angle).toFloat())
    }

    fun radius(degree: MapDegree): Float = if (degree == MapDegree.I) TONIC_RADIUS else RADIUS

    /** The bubble around the I at [at]; a little generous, so a near miss still lands. */
    fun hit(at: Offset): MapDegree? = MapDegree.around.firstOrNull { (at - center(it)).getDistance() <= RADIUS * 1.35f }
}

private fun keyName(vm: AppViewModel, tonic: Int) = Key(tonic % 12, minor = false).name(vm.notation)

private fun recorded(set: MindMapSet) = "${set.clips.size} von ${MapDegree.entries.size} eingespielt"

/** What the quiz sounds like - built in or played in oneself - and the start. */
@Composable
fun MindMapScreen(vm: AppViewModel) {
    val color = LocalWidderColors.current.chords
    val chosen = vm.chosenMindMapSet
    Column(Modifier.fillMaxSize()) {
        TopBar("Mind Map", vm::back, subtitle = "Von der I aus: Welche Stufe klingt?")
        Centered {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Panel {
                    Text(
                        "Du hörst zwei Akkorde: erst die I, dann einen zweiten. Zieh die Linie von der I zur richtigen Stufe – oder tippe sie an. " +
                            "Zum Vergleichen hörst du dann I → deine Wahl; umentscheiden geht, bis du prüfst.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SectionTitle("Klang")
                Source("Eingebauter Klang", "Klavier, jede Runde in einer anderen Tonart", chosen == null, color, { vm.chooseMindMapSet(null) })
                for (set in vm.collection.mindMaps) {
                    Spacer(Modifier.height(10.dp))
                    Source(set.name, "${keyName(vm, set.key)} · ${recorded(set)}", chosen?.id == set.id, color, { vm.chooseMindMapSet(set.id) }) {
                        SmallButton("Bearbeiten", { vm.open(Screen.MindMapEdit(set.id)) }, color = color)
                    }
                }
                SmallButton("+ Eigene Akkorde einspielen", vm::newMindMapSet, color = color)
                Spacer(Modifier.height(16.dp))
                val ready = chosen == null || chosen.playable
                Button(
                    vm::startMindMap,
                    Modifier.fillMaxWidth().height(54.dp),
                    enabled = ready,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = contrastOn(color)),
                ) { Text("${MindMap.ROUNDS} Runden starten", fontWeight = FontWeight.SemiBold) }
                if (!ready) Hint("In „${chosen.name}“ fehlen noch Aufnahmen: Es braucht die I und mindestens zwei weitere Stufen.")
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        Modifier.padding(top = 8.dp, start = 4.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** One sound to choose from. */
@Composable
private fun Source(title: String, text: String, selected: Boolean, color: Color, onPick: () -> Unit, action: @Composable () -> Unit = {}) {
    Box(
        Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClickLabel = "Auswählen", onClick = onPick)
            .border(BorderStroke(2.dp, if (selected) color else Color.Transparent), RoundedCornerShape(18.dp)),
    ) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(18.dp).border(2.dp, color, CircleShape).padding(5.dp).background(if (selected) color else Color.Transparent, CircleShape))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                action()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MindMapQuizScreen(vm: AppViewModel) {
    val session = vm.mindMap ?: return
    val color = LocalWidderColors.current.chords
    Column(Modifier.fillMaxSize()) {
        TopBar("Mind Map", vm::back, subtitle = "Richtig ${session.correct} von ${session.answered}") {
            if (session.combo >= 2) Chip("Serie ×${session.combo}", Palette.hard, filled = true)
            Chip("+${session.gained} XP", color)
            Spacer(Modifier.width(8.dp))
        }
        if (session.done) {
            Result(vm, session, color)
            return@Column
        }
        var dragging by remember(session.round) { mutableStateOf(false) }
        Centered {
            Column(
                Modifier.verticalScroll(rememberScrollState(), enabled = !dragging).padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ProgressBar((session.round + if (session.checked) 1f else 0f) / MindMap.ROUNDS, color, Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    val small = MaterialTheme.typography.bodySmall
                    Text("Tonart ${keyName(vm, session.tonic)}", style = small, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${session.round + 1} / ${MindMap.ROUNDS}", style = small, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(10.dp))
                Text("Wohin geht es von der I aus?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                FlowRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) {
                    PlayButton(vm.mindMapPlaying, vm::replayMindMap, color, 44.dp)
                    SmallButton("I → ? anhören", vm::replayMindMap, color = color)
                    if (!session.checked) {
                        SmallButton(if (session.peek) "Verstecken" else "Nachschauen", { session.peek = !session.peek }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Map(vm, session, color) { dragging = it }
                Spacer(Modifier.height(12.dp))
                if (session.checked) {
                    Verdict(vm, session, color)
                } else {
                    Button(
                        vm::checkMindMap,
                        Modifier.widthIn(max = 460.dp).fillMaxWidth().height(52.dp),
                        enabled = session.choice != null,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = contrastOn(color)),
                    ) { Text("Prüfen", fontWeight = FontWeight.SemiBold) }
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

/** The bubbles and the line from the I, drawn by dragging or by tapping a bubble. */
@Composable
private fun Map(vm: AppViewModel, session: MindMapSession, color: Color, onDragging: (Boolean) -> Unit) {
    val tonicColor = LocalWidderColors.current.cards
    val outline = MaterialTheme.colorScheme.outline
    // Where the line being dragged ends, in shares of the side.
    var pull by remember(session.round) { mutableStateOf<Offset?>(null) }
    val hover = pull?.let(MindMapLayout::hit)?.takeIf { it in session.targets }
    val onDrag by rememberUpdatedState(onDragging)
    BoxWithConstraints(Modifier.widthIn(max = 460.dp).fillMaxWidth().aspectRatio(1f)) {
        val side = maxWidth
        val sidePx = with(LocalDensity.current) { side.toPx() }
        Canvas(Modifier.fillMaxSize()) {
            fun at(d: MapDegree) = MindMapLayout.center(d) * size.width
            val middle = at(MapDegree.I)
            for (d in session.targets) {
                drawLine(outline.copy(alpha = 0.6f), middle, at(d), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 6.dp.toPx())))
            }
            if (session.checked && !session.right) {
                drawLine(Palette.good, middle, at(session.target), 4.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 9.dp.toPx())))
            }
            val pulled = pull
            session.choice?.takeIf { pulled == null }?.let {
                drawLine(if (!session.checked) color else if (session.right) Palette.good else Palette.again, middle, at(it), 5.dp.toPx(), StrokeCap.Round)
            }
            if (pulled != null) drawLine(color.copy(alpha = 0.7f), middle, hover?.let(::at) ?: (pulled * size.width), 5.dp.toPx(), StrokeCap.Round)
        }
        for (d in MapDegree.entries) {
            val radius = MindMapLayout.radius(d)
            val topLeft = MindMapLayout.center(d) - Offset(radius, radius)
            val tint = when {
                d == MapDegree.I -> tonicColor
                session.checked && d == session.target -> Palette.good
                session.checked && d == session.choice -> Palette.again
                d == hover || (hover == null && d == session.choice) -> color
                else -> null
            }
            val available = d == MapDegree.I || d in session.targets
            Box(
                Modifier.offset(side * topLeft.x, side * topLeft.y).size(side * (2 * radius)).alpha(if (available) 1f else 0.3f).clip(CircleShape)
                    .background((tint?.copy(alpha = 0.28f) ?: MaterialTheme.colorScheme.surfaceVariant).compositeOver(MaterialTheme.colorScheme.background))
                    .border(if (tint == null) 1.5.dp else 3.dp, tint ?: outline, CircleShape)
                    .then(
                        if (d != MapDegree.I) {
                            Modifier.clickable(enabled = available, onClickLabel = "I → ${d.label}") { vm.chooseMindMap(d) }
                        } else {
                            Modifier.pointerInput(session.round, session.checked, sidePx) {
                                if (session.checked) return@pointerInput
                                fun share(p: Offset) = p / sidePx + topLeft
                                detectDragGestures(
                                    onDragStart = {
                                        pull = share(it)
                                        onDrag(true)
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        pull = share(change.position)
                                    },
                                    onDragEnd = {
                                        pull?.let(MindMapLayout::hit)?.let(vm::chooseMindMap)
                                        pull = null
                                        onDrag(false)
                                    },
                                    onDragCancel = {
                                        pull = null
                                        onDrag(false)
                                    },
                                )
                            }
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(d.label, fontWeight = FontWeight.Bold, fontSize = if (d == MapDegree.I) 24.sp else 19.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
                    if (session.peek || session.checked) {
                        Text(d.chordName(session.tonic, vm.notation), fontSize = 12.sp, lineHeight = 13.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun Verdict(vm: AppViewModel, session: MindMapSession, color: Color) {
    val target = session.target
    Panel(Modifier.widthIn(max = 460.dp)) {
        Text(
            if (session.right) "Richtig!" else "Leider falsch",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (session.right) Palette.good else Palette.again,
        )
        Text(
            "I → ${target.label}  (${MapDegree.I.chordName(session.tonic, vm.notation)} → ${target.chordName(session.tonic, vm.notation)}) · ${target.role}",
            Modifier.padding(top = 2.dp),
        )
        Text(
            "Tippe auf die Stufen, um sie zu vergleichen.",
            Modifier.padding(top = 2.dp, bottom = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            vm::nextMindMapRound,
            Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = contrastOn(color)),
        ) { Text(if (session.round + 1 >= MindMap.ROUNDS) "Ergebnis" else "Weiter", fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun Result(vm: AppViewModel, session: MindMapSession, color: Color) {
    Centered {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(40.dp))
            RamMark(Modifier.size(72.dp))
            Spacer(Modifier.height(20.dp))
            Text(
                when {
                    session.correct == session.answered -> "Perfekt – alles richtig!"
                    session.correct * 10 >= session.answered * 8 -> "Stark!"
                    else -> "Geschafft!"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text("${session.correct} von ${session.answered} richtig · +${session.gained} XP", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ vm.back() }) { Text("Zurück") }
                Button(vm::startMindMap, colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = contrastOn(color))) { Text("Nochmal") }
            }
        }
    }
}

/** One set of own chords: name, key and a recording for each degree. */
@Composable
fun MindMapEditScreen(vm: AppViewModel, setId: String) {
    val set = vm.mindMapSet(setId) ?: return
    val color = LocalWidderColors.current.chords
    var name by remember(setId) { mutableStateOf(set.name) }
    fun saveName() {
        // Read anew: recordings may have come in since.
        val now = vm.mindMapSet(setId) ?: return
        val trimmed = name.trim()
        if (trimmed.isNotEmpty() && trimmed != now.name) vm.updateMindMapSet(now.copy(name = trimmed))
    }
    LaunchedEffect(name) {
        delay(500)
        saveName()
    }
    DisposableEffect(setId) { onDispose { saveName() } }
    Column(Modifier.fillMaxSize()) {
        TopBar("Eigene Akkorde", vm::back, subtitle = recorded(set))
        Centered {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") }, placeholder = { Text("z. B. Gitarre clean") })
                SectionTitle("Tonart (Dur)")
                Choices((0 until 12).toList(), set.key, { Chord.noteName(it, vm.notation) }, color) { vm.updateMindMapSet(set.copy(key = it)) }
                SectionTitle("Akkorde")
                Panel {
                    Text(
                        "Akkord spielen, ausklingen lassen, stoppen – Widder schneidet die Stille weg und gleicht die Lautstärke an. " +
                            "Fürs Quiz reichen die I und zwei weitere Stufen; was fehlt, wird nicht gefragt.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (set.missing.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Button(
                            { vm.recordMindMap(setId, set.missing) },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Palette.again, contentColor = Color.White),
                        ) { Text(if (set.clips.isEmpty()) "Alle der Reihe nach einspielen" else "Fehlende der Reihe nach einspielen") }
                    }
                }
                Spacer(Modifier.height(10.dp))
                for (d in MapDegree.entries) DegreeRow(vm, set, d, color)
                if (set.playable) {
                    Spacer(Modifier.height(8.dp))
                    Button(
                        {
                            saveName()
                            vm.chooseMindMapSet(setId)
                            vm.startMindMap()
                        },
                        Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = contrastOn(color)),
                    ) { Text("Quiz mit diesen Akkorden", fontWeight = FontWeight.SemiBold) }
                }
                SmallButton("Set löschen", {
                    vm.confirm = Confirm("„${set.name}“ löschen?", "Alle Aufnahmen dieses Sets werden entfernt.", "Löschen") { vm.deleteMindMapSet(setId) }
                }, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DegreeRow(vm: AppViewModel, set: MindMapSet, degree: MapDegree, color: Color) {
    val clip = set.clips[degree]
    val target = ClipTarget.MindMap(set.id, degree)
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Panel(Modifier.padding(bottom = 8.dp), padding = 10.dp) {
        Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            val key = "mindmap-slot-${degree.name}"
            PlayButton(vm.playingKey == key, { vm.play(clip, key) }, color, 40.dp, enabled = clip != null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.width(72.dp)) {
                Text(degree.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(degree.chordName(set.key, vm.notation), style = MaterialTheme.typography.bodySmall, color = quiet)
            }
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.End, itemVerticalAlignment = Alignment.CenterVertically) {
                SmallButton(if (clip == null) "● Aufnehmen" else "Neu", { vm.recordMindMap(set.id, listOf(degree)) }, color = if (clip == null) Palette.again else quiet)
                if (clip == null) {
                    SmallButton("Datei", { vm.pickAudio(target) }, color = quiet)
                } else {
                    SmallButton("Schneiden", { vm.openAudioEditor(target) }, color = quiet)
                    IconButton(Glyph.CLOSE, "Aufnahme entfernen", { vm.removeClip(target) }, MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

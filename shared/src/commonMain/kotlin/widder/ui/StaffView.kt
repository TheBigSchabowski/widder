package widder.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import widder.music.Clef
import widder.music.KeySignature
import widder.music.NoteValue
import widder.music.Score
import widder.music.ScoreEvent
import widder.music.StaffNote
import kotlin.math.abs
import kotlin.math.roundToInt

/** Paper and ink: written music looks the same in every theme, and coloured notes stay readable. */
object Paper {
    val sheet = Color(0xFFFBF7EE)
    val ink = Color(0xFF24202B)
    val line = Color(0xFF8D8798)
    val right = Color(0xFF2E8F45)
    val wrong = Color(0xFFD43A40)
}

/**
 * Where everything goes, measured in staff spaces (the distance between two lines). A row holds as many
 * whole bars as fit; [events] are the indices in the score.
 */
internal class StaffLayout(val score: Score, available: Float, labelled: Boolean) {
    class Row(val events: List<Int>, val x: Map<Int, Float>, val barLines: List<Float>, val width: Float, val last: Boolean)

    private val positions = score.events.flatMap { e -> e.notes.map { score.clef.position(it) } }
    /** Room above the top line and below the bottom one, for the clef, ledger lines and stems. */
    private val stems = score.events.filter { !it.isRest && it.value != NoteValue.WHOLE }.map { e -> e.notes.map { score.clef.position(it) } }
    val above = maxOf(1.9f, ((positions.maxOrNull() ?: 0) - 8) / 2f + 1.1f, stems.filter { it.average() < 4 }.maxOfOrNull { (it.max() - 8) / 2f + 3.8f } ?: 0f)
    val below = maxOf(2.1f, -(positions.minOrNull() ?: 0) / 2f + 1.1f, stems.filter { it.average() >= 4 }.maxOfOrNull { -it.min() / 2f + 3.8f } ?: 0f) + if (labelled) 2f else 0f
    val rowHeight = above + 4 + below
    val head: Float = 3.7f + abs(score.key) * 1.0f + (if (score.key != 0) 0.5f else 0f)
    private val meterWidth = if (score.meter != null) 2.4f else 0f
    val rows: List<Row>

    init {
        val bars = score.events.indices.groupBy { score.bars[it] }.values.toList()
        val lines = mutableListOf<List<List<Int>>>()
        var line = mutableListOf<List<Int>>()
        for (bar in bars) {
            val start = head + if (lines.isEmpty()) meterWidth else 0f
            if (line.isNotEmpty() && start + (line + listOf(bar)).sumOf { widthOf(it).toDouble() } > available) {
                lines += line
                line = mutableListOf()
            }
            line += bar
        }
        if (line.isNotEmpty() || lines.isEmpty()) lines += line
        rows = lines.mapIndexed { i, row ->
            val start = head + if (i == 0) meterWidth else 0f
            val natural = row.sumOf { widthOf(it).toDouble() }.toFloat()
            // Rows of a longer piece line up on both sides; a short one keeps a natural spacing.
            val stretch = if (natural <= 0f) 1f else ((available - start) / natural).coerceIn(0.4f, if (lines.size > 1) 1.6f else 1.15f)
            var x = start
            val at = mutableMapOf<Int, Float>()
            val barLines = mutableListOf<Float>()
            for (bar in row) {
                x += BAR_PAD * stretch
                for (e in bar) {
                    at[e] = x + accidentals(score.events[e])
                    x += widthOf(score.events[e]) * stretch
                }
                barLines += x
            }
            Row(row.flatten(), at, if (score.meter != null) barLines else emptyList(), if (score.events.isEmpty()) head + 2.5f else x + 0.1f, i == lines.lastIndex)
        }
    }

    val width: Float = rows.maxOf { it.width }

    private fun widthOf(bar: List<Int>): Float = BAR_PAD + bar.sumOf { widthOf(score.events[it]).toDouble() }.toFloat()

    private fun widthOf(e: ScoreEvent): Float = when (e.value) {
        NoteValue.WHOLE -> 4.6f
        NoteValue.HALF -> 3.7f
        NoteValue.QUARTER -> 2.9f
        NoteValue.EIGHTH -> 2.3f
    } + (if (e.dotted) 0.8f else 0f) + accidentals(e)

    private fun accidentals(e: ScoreEvent): Float = when (val n = shownAccidentals(e).size) {
        0 -> 0f
        1 -> 1.1f
        else -> 1.1f + (n - 1) * 0.6f
    }

    /** The notes of [e] that need a sign of their own because the key signature does not say it. */
    fun shownAccidentals(e: ScoreEvent): List<StaffNote> = e.notes.filter { it.alter != KeySignature.alter(score.key, it.letter) }

    companion object {
        const val BAR_PAD = 0.7f

        /** Unscaled width in one row. */
        fun naturalWidth(score: Score): Float = StaffLayout(score, 10_000f, false).let { l -> l.rows[0].width }
    }
}

/** Brings the row that starts at [from] (0..1 of the height) to the top, with what follows below it. */
internal suspend fun ScrollState.showRow(from: Float) {
    // The size is known only after the first layout.
    withFrameNanos { }
    animateScrollTo((from * (maxValue + viewportSize)).roundToInt().coerceAtMost(maxValue))
}

/** How far below and above the staff a note can be put, as positions: the low E of a guitar and the third line on top. */
const val LOWEST_PLACE = -7
const val HIGHEST_PLACE = 13

/**
 * Written music on paper. [colors] tints events, [cursor] marks the next one, [labels] stand below
 * them. [ghost] is a wrong note shown behind the one at the cursor;
 * [onRow] hears where the row with the cursor starts, 0..1 of the height. With [onPlace] a tap gives the step of the line or space hit.
 */
@Composable
fun StaffView(
    score: Score,
    modifier: Modifier = Modifier,
    space: Dp = 11.dp,
    colors: (Int) -> Color? = { null },
    cursor: Int? = null,
    labels: List<String> = emptyList(),
    guitar: Boolean = false,
    minWidth: Float = 0f,
    ghost: StaffNote? = null,
    onRow: (suspend (Float) -> Unit)? = null,
    onPlace: ((Int) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val labelled = labels.isNotEmpty()
        // One line without bars has to fit: then the staff gets smaller instead of breaking.
        val natural = if (score.meter == null) StaffLayout.naturalWidth(score) / 1.15f else 12f
        val s = minOf(space.value, maxWidth.value / maxOf(natural, 8f))
        val available = maxWidth.value / s
        val layout = StaffLayout(score, available, labelled)
        val extra = if (onPlace != null) 2f else 0f
        if (onRow != null && cursor != null) {
            val row = layout.rows.indexOfFirst { cursor in it.events }
            if (row >= 0) LaunchedEffect(row, layout.rows.size, s) { onRow(row.toFloat() / layout.rows.size) }
        }
        val width = maxOf(layout.width, minWidth).coerceAtMost(available)
        val place by rememberUpdatedState(onPlace)
        val px = with(density) { s.dp.toPx() }
        val tap = if (onPlace == null) Modifier else Modifier.pointerInput(score.clef, px) {
            detectTapGestures { at ->
                val bottomLine = (layout.above + extra + 4) * px
                place?.invoke(score.clef.bottom + ((bottomLine - at.y) / (px / 2)).roundToInt().coerceIn(LOWEST_PLACE, HIGHEST_PLACE))
            }
        }
        Box {
            Canvas(Modifier.width((width * s).dp).height((layout.rows.size * layout.rowHeight * s + 2 * extra * s).dp).then(tap)) {
                layout.rows.forEachIndexed { i, row ->
                    val top = (i * layout.rowHeight + layout.above + extra) * px
                    val rowWidth = if (layout.rows.size == 1 || row.last) maxOf(row.width, if (layout.rows.size == 1) width else 0f) else row.width
                    drawRow(layout, row, i == 0, top, px, rowWidth * px, colors, cursor, labels, measurer, guitar, ghost)
                }
            }
        }
    }
}

private fun DrawScope.glyph(g: MusicGlyph, x: Float, y: Float, s: Float, color: Color, scale: Float = 1f) {
    withTransform({
        translate(x, y)
        scale(s * scale, s * scale, Offset.Zero)
    }) { drawPath(g.path, color) }
}

private fun DrawScope.drawRow(
    layout: StaffLayout, row: StaffLayout.Row, first: Boolean, top: Float, s: Float, width: Float,
    colors: (Int) -> Color?, cursor: Int?, labels: List<String>, measurer: TextMeasurer, guitar: Boolean, ghost: StaffNote?,
) {
    val score = layout.score
    val clef = score.clef
    fun y(position: Int) = top + 4 * s - position * s / 2
    if (cursor != null && cursor in row.events) {
        val x = row.x.getValue(cursor) * s
        drawRoundRect(Color(0xFFFFD36B).copy(alpha = 0.55f), Offset(x - 0.55f * s, top - 1.4f * s), Size(2.3f * s, 6.8f * s), CornerRadius(0.6f * s))
    }
    val thin = maxOf(1f, 0.11f * s)
    for (i in 0..4) drawLine(Paper.line, Offset(0f, top + i * s), Offset(width, top + i * s), thin)
    if (clef == Clef.TREBLE) glyph(if (guitar) MusicGlyph.G_CLEF_8VB else MusicGlyph.G_CLEF, 0.45f * s, y(2), s, Paper.ink)
    else glyph(MusicGlyph.F_CLEF, 0.45f * s, y(6), s, Paper.ink)
    val sign = if (score.key > 0) MusicGlyph.SHARP else MusicGlyph.FLAT
    KeySignature.positions(score.key, clef).forEachIndexed { i, p -> glyph(sign, (3.6f + i * 1.0f) * s, y(p), s, Paper.ink) }
    if (first && score.meter != null) {
        val digit = when (score.meter) { 2 -> MusicGlyph.TIME_2; 3 -> MusicGlyph.TIME_3; 6 -> MusicGlyph.TIME_6; else -> MusicGlyph.TIME_4 }
        val x = layout.head * s
        glyph(digit, x, y(6), s, Paper.ink)
        glyph(MusicGlyph.TIME_4, x, y(2), s, Paper.ink)
    }
    row.barLines.forEachIndexed { i, x ->
        val end = row.last && i == row.barLines.lastIndex
        if (end) {
            drawLine(Paper.ink, Offset(x * s - 0.75f * s, top), Offset(x * s - 0.75f * s, top + 4 * s), thin * 1.2f)
            drawLine(Paper.ink, Offset(x * s - 0.25f * s, top), Offset(x * s - 0.25f * s, top + 4 * s), 0.45f * s)
        } else {
            drawLine(Paper.ink, Offset(x * s, top), Offset(x * s, top + 4 * s), thin * 1.2f)
        }
    }

    // Two eighths on the same beat share a beam.
    val starts = score.starts
    val shift = if (score.pickup > 0 && score.meter != null) score.meter - score.pickup else 0.0
    val beamed = mutableMapOf<Int, Int>()
    for ((a, b) in row.events.zipWithNext()) {
        val ea = score.events[a]
        val eb = score.events[b]
        val beat = { i: Int -> (starts[i] + shift + 1e-6).toInt() }
        if (ea.value == NoteValue.EIGHTH && eb.value == NoteValue.EIGHTH && !ea.isRest && !eb.isRest && !ea.dotted && !eb.dotted && beat(a) == beat(b)) beamed[a] = b
    }

    if (ghost != null && cursor != null && cursor in row.events) {
        val p = clef.position(ghost)
        // One far outside would land in the next row.
        if (p / 2f - 4 < layout.above && -p / 2f < layout.below) {
            val x = (row.x.getValue(cursor) + 1.35f) * s
            val line = { at: Int -> drawLine(Paper.wrong, Offset(x - 0.3f * s, y(at)), Offset(x + 1.5f * s, y(at)), thin) }
            for (at in -2 downTo p) if (at % 2 == 0) line(at)
            for (at in 10..p) if (at % 2 == 0) line(at)
            glyph(MusicGlyph.HEAD_BLACK, x, y(p), s, Paper.wrong.copy(alpha = 0.75f))
        }
    }
    for (index in row.events) {
        val e = score.events[index]
        val color = colors(index) ?: Paper.ink
        val x = row.x.getValue(index) * s
        labels.getOrNull(index)?.takeIf { it.isNotEmpty() }?.let { text ->
            val label = measurer.measure(text, TextStyle(fontSize = (1.35f * s).toSp(), fontWeight = FontWeight.Bold))
            drawText(label, colors(index) ?: Color(0xFF6B5A8E), Offset(x + 0.59f * s - label.size.width / 2, top + (4 + layout.below - 1.9f) * s))
        }
        if (e.isRest) {
            when (e.value) {
                NoteValue.WHOLE -> glyph(MusicGlyph.REST_WHOLE, x, y(6), s, color)
                NoteValue.HALF -> glyph(MusicGlyph.REST_HALF, x, y(4), s, color)
                NoteValue.QUARTER -> glyph(MusicGlyph.REST_QUARTER, x, y(4), s, color)
                NoteValue.EIGHTH -> glyph(MusicGlyph.REST_EIGHTH, x, y(4), s, color)
            }
            continue
        }
        val partner = beamed[index]
        val leader = beamed.entries.firstOrNull { it.value == index }?.key
        val group = (e.notes + (partner ?: leader)?.let { score.events[it].notes }.orEmpty()).map { clef.position(it) }
        val up = group.average() < 4
        drawEvent(layout, e, x, ::y, s, color, up, beam = if (partner == null && leader == null) null else beamY(group, up, ::y, s))
        if (partner != null) {
            val dx = if (up) 1.18f * s - thin * 0.6f else thin * 0.6f
            val at = beamY(group, up, ::y, s)
            val x2 = row.x.getValue(partner) * s + dx
            drawRect(color, Offset(x + dx, if (up) at else at - 0.5f * s), Size(x2 - x - dx, 0.5f * s))
        }
    }
}

private fun beamY(group: List<Int>, up: Boolean, y: (Int) -> Float, s: Float) = if (up) y(group.max()) - 3.3f * s else y(group.min()) + 3.3f * s

/** One note or chord with its head at [x]; [beam] = where its stem ends instead of in a flag. */
private fun DrawScope.drawEvent(layout: StaffLayout, e: ScoreEvent, x: Float, y: (Int) -> Float, s: Float, color: Color, up: Boolean, beam: Float?) {
    val clef = layout.score.clef
    val notes = e.notes.sortedBy { it.step }
    val positions = notes.map { clef.position(it) }
    val stem = maxOf(1.2f, 0.13f * s)
    val headWidth = (if (e.value == NoteValue.WHOLE) MusicGlyph.HEAD_WHOLE.width else 1.18f) * s

    val ledger = { p: Int -> drawLine(Paper.line, Offset(x - 0.4f * s, y(p)), Offset(x + headWidth + 0.4f * s, y(p)), maxOf(1.2f, 0.15f * s)) }
    var p = -2
    while (p >= positions.first()) { ledger(p); p -= 2 }
    p = 10
    while (p <= positions.last()) { ledger(p); p += 2 }

    layout.shownAccidentals(e).sortedByDescending { it.step }.forEachIndexed { i, note ->
        val g = when { note.alter > 0 -> MusicGlyph.SHARP; note.alter < 0 -> MusicGlyph.FLAT; else -> MusicGlyph.NATURAL }
        glyph(g, x - (g.width + 0.3f + i * 0.95f) * s, y(clef.position(note)), s, color)
    }

    val head = when (e.value) { NoteValue.WHOLE -> MusicGlyph.HEAD_WHOLE; NoteValue.HALF -> MusicGlyph.HEAD_HALF; else -> MusicGlyph.HEAD_BLACK }
    var moved = false
    positions.forEachIndexed { i, pos ->
        // Two neighbours do not fit above each other: one goes to the other side of the stem.
        moved = i > 0 && pos - positions[i - 1] == 1 && !moved
        glyph(head, if (moved) x + headWidth else x, y(pos), s, color)
        if (e.dotted) drawCircle(color, 0.22f * s, Offset(x + headWidth + 0.6f * s, y(if (pos % 2 == 0) pos + 1 else pos)))
    }
    if (e.value == NoteValue.WHOLE) return
    val sx = if (up) x + headWidth - stem / 2 else x + stem / 2
    val from = if (up) y(positions.first()) - 0.17f * s else y(positions.last()) + 0.17f * s
    // Stems of notes far outside reach back to the middle line.
    val to = beam ?: if (up) minOf(y(positions.last()) - 3.5f * s, y(4)) else maxOf(y(positions.first()) + 3.5f * s, y(4))
    drawLine(color, Offset(sx, from), Offset(sx, to), stem, StrokeCap.Butt)
    if (e.value == NoteValue.EIGHTH && beam == null) glyph(if (up) MusicGlyph.FLAG_UP else MusicGlyph.FLAG_DOWN, sx - stem / 2, to, s, color)
}

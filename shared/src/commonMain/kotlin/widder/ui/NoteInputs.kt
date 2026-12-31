package widder.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import widder.music.Notation
import widder.music.StaffNote

private val BLACK = setOf(1, 3, 6, 8, 10)

/** The written notes of the white keys and open frets, by pitch class. */
private fun naturalName(pitch: Int, notation: Notation): String? =
    (0..6).map(::StaffNote).firstOrNull { it.pitch.mod(12) == pitch.mod(12) }?.name(notation)

/** The octaves of keys needed for [pitches]: whole ones, two where there is room. */
fun keyRange(pitches: List<Int>, wide: Boolean): IntRange {
    val low = pitches.min().let { it - it.mod(12) }
    var high = pitches.max().let { it - it.mod(12) } + 11
    if (wide && high - low < 23) high = low + 23
    return low..high
}

/** A keyboard to play on. [marks] colours keys: what was hit, what would have been right. */
@Composable
fun PianoKeys(range: IntRange, labels: Boolean, notation: Notation, marks: Map<Int, Color>, modifier: Modifier = Modifier, onPress: (Int) -> Unit) {
    val measurer = rememberTextMeasurer()
    val press by rememberUpdatedState(onPress)
    var down by remember { mutableStateOf<Int?>(null) }
    val whites = range.filter { it % 12 !in BLACK }
    Canvas(
        modifier.fillMaxWidth().height(170.dp).pointerInput(range) {
            awaitEachGesture {
                val touch = awaitFirstDown()
                val w = size.width.toFloat() / whites.size
                val black = if (touch.position.y < size.height * 0.6f) {
                    range.firstOrNull { p -> p % 12 in BLACK && kotlin.math.abs(touch.position.x - (whites.indexOf(p - 1) + 1) * w) < w * 0.33f }
                } else null
                val hit = black ?: whites[(touch.position.x / w).toInt().coerceIn(whites.indices)]
                down = hit
                press(hit)
                touch.consume()
                do { val event = awaitPointerEvent() } while (event.changes.any { it.pressed })
                down = null
            }
        },
    ) {
        val w = size.width / whites.size
        val gap = 1.5.dp.toPx()
        val r = CornerRadius(6.dp.toPx())
        whites.forEachIndexed { i, p ->
            val sunk = if (p == down) 3.dp.toPx() else 0f
            val color = marks[p]
            drawRoundRect(Color(0xFFB9B2A6), Offset(i * w + gap, 0f), Size(w - 2 * gap, size.height), r)
            drawRoundRect(color ?: if (p == down) Color(0xFFE9E3D6) else Color(0xFFFFFDF8), Offset(i * w + gap, 0f), Size(w - 2 * gap, size.height - 5.dp.toPx() + sunk), r)
            val name = naturalName(p, notation)!!
            if (labels || color != null) {
                val text = measurer.measure(name, TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold))
                if (text.size.width < w) drawText(text, if (color != null) Color.White else Color(0xFF7B7466), Offset(i * w + (w - text.size.width) / 2, size.height - text.size.height - 12.dp.toPx() + sunk))
            }
        }
        val bw = w * 0.6f
        val bh = size.height * 0.6f
        for (p in range) {
            if (p % 12 !in BLACK) continue
            val x = (whites.indexOf(p - 1) + 1) * w - bw / 2
            drawRoundRect(Color(0xFF17151C), Offset(x, 0f), Size(bw, bh), r)
            drawRoundRect(marks[p] ?: if (p == down) Color(0xFF4A4555) else Color(0xFF2E2A36), Offset(x + bw * 0.1f, 0f), Size(bw * 0.8f, bh - if (p == down) 3.dp.toPx() else 7.dp.toPx()), r)
        }
    }
}

/** Open strings as written for guitar, an octave above their sound, the high E first as in a tab. */
val GUITAR_STRINGS = listOf(76, 71, 67, 62, 57, 52)

/** How many frets [pitches] need: at least the first position. */
fun fretsFor(pitches: List<Int>): Int = (pitches.max() - GUITAR_STRINGS[0]).coerceIn(5, 12)

/** A guitar neck to play on, seen like a tab: the low E string at the bottom. */
@Composable
fun Fretboard(frets: Int, labels: Boolean, notation: Notation, marks: Map<Int, Color>, modifier: Modifier = Modifier, onPress: (Int) -> Unit) {
    val measurer = rememberTextMeasurer()
    val press by rememberUpdatedState(onPress)
    var down by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        Canvas(
            Modifier.fillMaxWidth().height(210.dp).pointerInput(frets) {
                awaitEachGesture {
                    val touch = awaitFirstDown()
                    val fret = (touch.position.x / (size.width / (frets + 1f))).toInt().coerceIn(0, frets)
                    val string = (touch.position.y / (size.height / 6.6f)).toInt().coerceIn(0, 5)
                    down = string to fret
                    press(GUITAR_STRINGS[string] + fret)
                    touch.consume()
                    do { val event = awaitPointerEvent() } while (event.changes.any { it.pressed })
                    down = null
                }
            },
        ) {
            val fw = size.width / (frets + 1f)
            val sh = size.height / 6.6f
            val neck = sh * 6
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF5A3A28), Color(0xFF432A1D)), endY = neck), Offset(fw, 0f), Size(size.width - fw, neck), CornerRadius(6.dp.toPx()))
            for (f in listOf(3, 5, 7, 9)) if (f <= frets) drawCircle(Color(0x55F5E9D3), sh * 0.2f, Offset((f + 0.5f) * fw, neck / 2))
            if (frets >= 12) for (y in listOf(0.33f, 0.67f)) drawCircle(Color(0x55F5E9D3), sh * 0.2f, Offset(12.5f * fw, neck * y))
            drawRect(Color(0xFFF0E6D2), Offset(fw - 3.dp.toPx(), 0f), Size(6.dp.toPx(), neck))
            for (f in 2..frets) drawRect(Color(0xFFB9B4AA), Offset(f * fw - 1.dp.toPx(), 0f), Size(2.dp.toPx(), neck))
            for (f in 1..frets) {
                val number = measurer.measure("$f", TextStyle(fontSize = 11.sp, color = Color(0xFF9A93A6)))
                drawText(number, topLeft = Offset((f + 0.5f) * fw - number.size.width / 2, neck + (sh * 0.6f - number.size.height) / 2))
            }
            GUITAR_STRINGS.forEachIndexed { s, open ->
                val y = (s + 0.5f) * sh
                drawLine(Color(0xFFD9D3C7), Offset(0f, y), Offset(size.width, y), (1f + s * 0.45f).dp.toPx())
                for (f in 0..frets) {
                    val pitch = open + f
                    val name = naturalName(pitch, notation)
                    val mark = marks[pitch]
                    val pressed = down == s to f
                    if (mark == null && !pressed && (!labels || name == null)) continue
                    val center = Offset((f + 0.5f) * fw, y)
                    drawCircle(mark ?: if (pressed) Color(0xFFFFD36B) else Color(0xFFF6EFE2), minOf(sh * 0.42f, fw * 0.42f), center)
                    if (name != null) {
                        val text = measurer.measure(name, TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold))
                        drawText(text, if (mark != null) Color.White else Color(0xFF4A3A2C), Offset(center.x - text.size.width / 2, center.y - text.size.height / 2))
                    }
                }
            }
        }
    }
}

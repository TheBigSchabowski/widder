package widder.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class RamMood { CALM, HAPPY, SAD }

/** Widder himself, who goes through the lessons with you: he blinks, hops when it was right and droops when not. */
@Composable
fun Ram(mood: RamMood, modifier: Modifier = Modifier) {
    val idle = rememberInfiniteTransition()
    val blink by idle.animateFloat(1f, 1f, infiniteRepeatable(keyframes { durationMillis = 3600; 1f at 3300; 0.1f at 3420; 1f at 3540 }))
    val sway by idle.animateFloat(-1f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Reverse))
    val hop by animateFloatAsState(if (mood == RamMood.HAPPY) 1f else 0f, spring(dampingRatio = 0.35f, stiffness = 260f))
    val droop by animateFloatAsState(if (mood == RamMood.SAD) 1f else 0f, tween(300))
    val colors = LocalWidderColors.current
    val horn = colors.cards
    val hornDark = colors.cardsDark
    Canvas(modifier) {
        val u = size.minDimension / 100f
        translate((size.width - 100 * u) / 2, (size.height - 100 * u) / 2 - hop * 7 * u + droop * 4 * u) {
            rotate(sway * 2f + droop * 7f, Offset(50 * u, 80 * u)) {
                fun at(x: Float, y: Float) = Offset(x * u, y * u)
                val wool = Color(0xFFF6F1E7)
                val shade = Color(0xFFDCD3C3)
                val face = Color(0xFF5B4A57)
                // Wool: a cloud around the head.
                for (i in 0 until 9) {
                    val a = PI + PI * i / 8
                    drawCircle(shade, 13 * u, at(50 + 25 * cos(a).toFloat(), 46 + 23 * sin(a).toFloat() + 1.5f))
                    drawCircle(wool, 12 * u, at(50 + 25 * cos(a).toFloat(), 45 + 23 * sin(a).toFloat()))
                }
                drawCircle(wool, 27 * u, at(50f, 44f))
                // Ears, then the horns curling around them.
                for (side in listOf(-1f, 1f)) {
                    val ear = Path().apply {
                        moveTo((50 + side * 20) * u, 50 * u)
                        quadraticTo((50 + side * 42) * u, (50 + droop * 10) * u, (50 + side * 38) * u, (62 + droop * 8) * u)
                        quadraticTo((50 + side * 26) * u, 64 * u, (50 + side * 18) * u, 56 * u)
                        close()
                    }
                    drawPath(ear, face)
                    val curl = Path().apply {
                        moveTo((50 + side * 12) * u, 27 * u)
                        cubicTo((50 + side * 30) * u, 12 * u, (50 + side * 52) * u, 28 * u, (50 + side * 44) * u, 48 * u)
                        cubicTo((50 + side * 38) * u, 60 * u, (50 + side * 24) * u, 52 * u, (50 + side * 30) * u, 42 * u)
                    }
                    drawPath(curl, hornDark, style = Stroke(12 * u, cap = StrokeCap.Round))
                    drawPath(curl, horn, style = Stroke(8.5f * u, cap = StrokeCap.Round))
                }
                drawOval(face, at(31f, 34f), Size(38 * u, 52 * u))
                drawOval(Color(0xFF6F5C6A), at(36f, 64f), Size(28 * u, 20 * u))
                // Forelock.
                for (x in listOf(40f, 50f, 60f)) drawCircle(wool, 8 * u, at(x, 34f))
                for (side in listOf(-1f, 1f)) {
                    val c = at(50 + side * 9.5f, 54f)
                    if (mood == RamMood.HAPPY) {
                        drawArc(Color.White, 200f, 140f, false, Offset(c.x - 5 * u, c.y - 4 * u), Size(10 * u, 10 * u), style = Stroke(2.6f * u, cap = StrokeCap.Round))
                    } else {
                        drawOval(Color.White, Offset(c.x - 5 * u, c.y - 6 * u * blink), Size(10 * u, 12 * u * blink))
                        drawCircle(Color(0xFF221C26), 2.9f * u * blink, Offset(c.x + sway * 0.8f * u, c.y + (1 + droop * 2) * u))
                    }
                    drawCircle(Color(0xFF3E323B), 1.5f * u, at(50 + side * 4f, 70f))
                }
                val mouth = Stroke(2.2f * u, cap = StrokeCap.Round)
                if (mood == RamMood.SAD) drawArc(Color(0xFF3E323B), 200f, 140f, false, at(44f, 77f), Size(12 * u, 8 * u), style = mouth)
                else drawArc(Color(0xFF3E323B), 20f, 140f, false, at(43f, 70f), Size(14 * u, (if (mood == RamMood.HAPPY) 11 else 8) * u), style = mouth)
            }
        }
    }
}

/** Falls once over the whole screen. */
@Composable
fun Confetti(modifier: Modifier = Modifier) {
    val colors = LocalWidderColors.current
    class Bit(val x: Float, val delay: Float, val speed: Float, val spin: Float, val size: Float, val color: Color, val drift: Float)
    val bits = remember {
        val palette = listOf(colors.cards, colors.chords, colors.practice, Palette.good, Palette.easy, Palette.again)
        val r = Random(7)
        List(90) { Bit(r.nextFloat(), r.nextFloat() * 0.35f, 0.7f + r.nextFloat() * 0.6f, r.nextFloat() * 900 - 450, 5f + r.nextFloat() * 6, palette.random(r), r.nextFloat() * 0.12f - 0.06f) }
    }
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val t by animateFloatAsState(if (started) 1.7f else 0f, tween(3400, easing = LinearEasing))
    if (t >= 1.7f) return
    Canvas(modifier.fillMaxSize()) {
        for (b in bits) {
            val p = (t - b.delay) * b.speed
            if (p <= 0) continue
            val c = Offset((b.x + b.drift * p * 4) * size.width, (p * 1.25f - 0.05f) * size.height)
            val s = b.size * density
            rotate(b.spin * p, c) { drawRect(b.color, Offset(c.x - s / 2, c.y - s / 4), Size(s, s / 2)) }
        }
    }
}

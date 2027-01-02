package widder.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import widder.core.Climb
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** The path from one camp to the next: 0..1 along it gives 0..1 of the height; every stretch has its own bumps. */
private fun slope(f: Float, stage: Int): Float {
    val bumps = 0.05f * sin(f * PI * (3 + stage % 3)).toFloat() + 0.025f * sin(f * PI * 7 + stage).toFloat() * f * (1 - f) * 4
    return (0.24f + 0.38f * f + bumps).coerceIn(0.2f, 0.68f)
}

/** Sky atmosphere for [ClimbStrip]: bright day for the quiz path, moonlit night for the play path, twilight for the ear path. */
enum class ClimbSky { DAY, NIGHT, TWILIGHT }

/** Widder on his way up: [height] metres so far, from camp to camp. He hops with every step. */
@Composable
fun ClimbStrip(
    height: Int,
    mood: RamMood,
    modifier: Modifier = Modifier,
    night: Boolean = false,
    sky: ClimbSky = if (night) ClimbSky.NIGHT else ClimbSky.DAY,
) {
    val shown by animateFloatAsState(height.toFloat(), tween(450))
    val stage = (shown / Climb.CAMP).toInt()
    val along = shown / Climb.CAMP - stage
    val hop = remember { Animatable(0f) }
    var before by remember { mutableIntStateOf(height) }
    LaunchedEffect(height) {
        if (height > before) {
            hop.snapTo(1f)
            hop.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = 220f))
        }
        before = height
    }
    val gradient = when (sky) {
        ClimbSky.DAY -> sky(shown)
        ClimbSky.NIGHT -> listOf(Color(0xFF070B1C), Color(0xFF162246))
        ClimbSky.TWILIGHT -> listOf(Color(0xFF140A24), Color(0xFF3A1C54), Color(0xFF7C3A58))
    }
    val badgeBg = when (sky) {
        ClimbSky.DAY -> Color(0x66000000)
        ClimbSky.NIGHT -> Color(0x88040814)
        ClimbSky.TWILIGHT -> Color(0x88140920)
    }
    BoxWithConstraints(modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(18.dp)).background(Brush.verticalGradient(gradient))) {
        Canvas(Modifier.fillMaxSize()) { mountain(stage, shown, sky) }
        val x = maxWidth * (0.09f + 0.81f * along)
        val y = maxHeight * (1f - slope(along, stage))
        Ram(mood, Modifier.offset(x - 23.dp, y - 41.dp - 14.dp * hop.value).size(46.dp))
        Box(Modifier.align(Alignment.BottomEnd).padding(5.dp).background(badgeBg, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
            Text(Climb.label(height), color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/** From a bright morning at the bottom to the deep blue up high. */
private fun sky(height: Float): List<Color> = when {
    height < 1200 -> listOf(Color(0xFF6DB7E8), Color(0xFFD8F0FA))
    height < 3000 -> listOf(Color(0xFF4A83D0), Color(0xFFF7C99B))
    else -> listOf(Color(0xFF1F2E63), Color(0xFF8AA6DE))
}

private fun DrawScope.mountain(stage: Int, height: Float, sky: ClimbSky) {
    val night = sky == ClimbSky.NIGHT
    val twilight = sky == ClimbSky.TWILIGHT
    val random = Random(stage + 11)
    fun at(f: Float, lift: Float = 0f) = Offset(size.width * (0.09f + 0.81f * f), size.height * (1f - slope(f.coerceIn(0f, 1f), stage) - lift))
    if (night || twilight) {
        // Deterministic star field so the sky stays calm across recompositions.
        val starRandom = Random(stage + if (twilight) 131 else 73)
        repeat(if (twilight) 20 else 24) {
            val sx = size.width * (0.03f + starRandom.nextFloat() * 0.94f)
            val sy = size.height * (0.06f + starRandom.nextFloat() * 0.44f)
            val sr = (0.7f + starRandom.nextFloat() * 1.1f).dp.toPx()
            val tint = if (twilight) {
                if (it % 3 == 0) Color(0xFFFFD99B) else Color(0xFFF6D9EE)
            } else {
                if (it % 5 == 0) Color(0xFFFFF0C8) else Color(0xFFE7EEFF)
            }
            drawCircle(tint.copy(alpha = 0.35f + starRandom.nextFloat() * 0.6f), sr, Offset(sx, sy))
        }
        if (night) {
            // Crescent moon in the upper right sky: soft halo, warm disc, sky-coloured bite.
            val moon = Offset(size.width * 0.86f, size.height * 0.25f)
            val moonRadius = 12.dp.toPx()
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0x55F7E8B5), Color(0x18F7E8B5), Color.Transparent),
                    center = moon, radius = moonRadius * 2.5f,
                ),
                moonRadius * 2.5f, moon,
            )
            drawCircle(Color(0xFFF7E8B5), moonRadius, moon)
            drawCircle(Color(0xFF0C142B), moonRadius * 0.84f, moon + Offset(moonRadius * 0.44f, -moonRadius * 0.22f))
        } else {
            // Bright evening star with a warm twilight glow in the upper right sky.
            val star = Offset(size.width * 0.82f, size.height * 0.24f)
            val r = 10.dp.toPx()
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0x77FFD699), Color(0x22E57BA6), Color.Transparent),
                    center = star, radius = r * 2.8f,
                ),
                r * 2.8f, star,
            )
            val spike = Path().apply {
                moveTo(star.x, star.y - r * 0.9f)
                lineTo(star.x + r * 0.24f, star.y - r * 0.24f)
                lineTo(star.x + r * 0.9f, star.y)
                lineTo(star.x + r * 0.24f, star.y + r * 0.24f)
                lineTo(star.x, star.y + r * 0.9f)
                lineTo(star.x - r * 0.24f, star.y + r * 0.24f)
                lineTo(star.x - r * 0.9f, star.y)
                lineTo(star.x - r * 0.24f, star.y - r * 0.24f)
                close()
            }
            drawPath(spike, Color(0xFFFFEAC2))
        }
    }
    // Peaks far away.
    val far = when (sky) {
        ClimbSky.NIGHT -> Color(0xFF7D95C8).copy(alpha = 0.22f)
        ClimbSky.TWILIGHT -> Color(0xFFB57DA8).copy(alpha = 0.24f)
        ClimbSky.DAY -> Color.White.copy(alpha = 0.35f)
    }
    repeat(4) { i ->
        val x = size.width * (i * 0.3f + random.nextFloat() * 0.15f)
        val top = size.height * (0.28f + random.nextFloat() * 0.25f)
        drawPath(Path().apply { moveTo(x - size.width * 0.2f, size.height); lineTo(x, top); lineTo(x + size.width * 0.2f, size.height); close() }, far)
    }
    val ground = when {
        night -> Color(0xFF1E2E4A)
        twilight -> Color(0xFF29183D)
        height < 1200 -> Color(0xFF4E9A51)
        height < 3000 -> Color(0xFF7D7A72)
        else -> Color(0xFFE9F0F8)
    }
    val soil = when {
        night -> Color(0xFF121D30)
        twilight -> Color(0xFF190E29)
        height < 1200 -> Color(0xFF2F6B3A)
        height < 3000 -> Color(0xFF55524D)
        else -> Color(0xFF9FB2CC)
    }
    fun hill(down: Float) = Path().apply {
        moveTo(0f, size.height)
        for (i in 0..60) {
            val p = at(-0.06f + i / 60f * 1.18f)
            lineTo(size.width * (0.09f + 0.81f * (-0.06f + i / 60f * 1.18f)), p.y + down)
        }
        lineTo(size.width, size.height)
        close()
    }
    drawPath(hill(0f), ground)
    drawPath(hill(9.dp.toPx()), soil)
    // Trees below the tree line, stones above it.
    repeat(5) {
        val p = at(0.08f + random.nextFloat() * 0.8f)
        val s = (7 + random.nextFloat() * 6).dp.toPx()
        val base = p.y + 22.dp.toPx()
        val treeColor = when (sky) {
            ClimbSky.NIGHT -> Color(0xFF0D1824)
            ClimbSky.TWILIGHT -> Color(0xFF140920)
            ClimbSky.DAY -> Color(0xFF1F4F2B)
        }
        val stoneColor = when (sky) {
            ClimbSky.NIGHT -> Color(0xFF9CB0D4).copy(alpha = 0.28f)
            ClimbSky.TWILIGHT -> Color(0xFFC8A0BE).copy(alpha = 0.28f)
            ClimbSky.DAY -> Color.White.copy(alpha = 0.35f)
        }
        if (height < 1800) drawPath(Path().apply { moveTo(p.x - s * 0.55f, base); lineTo(p.x, base - s * 1.7f); lineTo(p.x + s * 0.55f, base); close() }, treeColor)
        else drawCircle(stoneColor, s * 0.35f, Offset(p.x, base))
    }
    // The camp's flag.
    val foot = at(1f)
    val pole = 34.dp.toPx()
    drawLine(if (night || twilight) Color(0xFF9C8474) else Color(0xFF4A3426), foot, Offset(foot.x, foot.y - pole), 2.5.dp.toPx())
    drawPath(Path().apply { moveTo(foot.x, foot.y - pole); lineTo(foot.x + 17.dp.toPx(), foot.y - pole + 7.dp.toPx()); lineTo(foot.x, foot.y - pole + 14.dp.toPx()); close() }, if (twilight) Color(0xFFE57BA6) else Color(0xFFE5484D))
}

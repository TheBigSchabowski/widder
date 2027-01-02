package widder

import widder.audio.NoteEar
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A guitar made of plucked strings (Karplus-Strong), as a microphone would hear it: strings ring on, the room hisses. */
class NoteEarTest {
    private val rate = 44100

    /** [notes] one every [every] seconds; each rings [ring] seconds before a finger stops it. */
    private fun guitar(notes: List<Int>, every: Double = 0.5, ring: Double = every, loud: Float = 0.3f, hiss: Float = 0.002f, cents: Double = 0.0): FloatArray {
        val random = Random(3)
        val out = FloatArray(((notes.size * every + ring + 0.5) * rate).toInt())
        notes.forEachIndexed { i, pitch ->
            val period = rate / (440 * 2.0.pow((pitch - 69 + cents / 100) / 12))
            val n = (period - 0.5).toInt()
            val tune = (period - 0.5 - n).toFloat()
            val line = FloatArray(n + 1) { random.nextFloat() * 2 - 1 }
            // Plucked with flesh, not with a nail: the brightest part is gone.
            repeat(2) { for (k in 1..n) line[k] = (line[k] + line[k - 1]) / 2 }
            val start = ((0.3 + i * every) * rate).toInt()
            // Striking a string again ends what it was doing.
            val again = (i + 1..notes.lastIndex).firstOrNull { notes[it] == pitch }
            val sounding = minOf(ring, (again ?: notes.size * 2).minus(i) * every)
            var at = 0
            var last = 0f
            for (t in 0 until (sounding * rate).toInt()) {
                val a = line[at]
                val b = line[(at + 1) % (n + 1)]
                val c = a * (1 - tune) + b * tune
                val y = (c + last) * 0.5f * 0.997f
                last = c
                line[at] = y
                at = (at + 1) % (n + 1)
                val left = sounding * rate - t
                if (start + t < out.size) out[start + t] += y * loud * minOf(1f, (left / (0.02 * rate)).toFloat())
            }
        }
        for (i in out.indices) out[i] += (random.nextFloat() * 2 - 1) * hiss + 0.0005f * sin(2 * PI * 50 * i / rate).toFloat()
        return out
    }

    /** Plays [played] to an ear that waits for [wanted]: when each was accepted (seconds after its strike), and what was called wrong. */
    private fun follow(wanted: List<Int>, played: List<Int>, every: Double, ring: Double, loud: Float, cents: Double = 0.0): Pair<List<Double>, List<Int>> {
        val sound = guitar(played, every, ring, loud, cents = cents)
        val ear = NoteEar(rate, gate = 0.004f)
        val times = mutableListOf<Double>()
        val wrong = mutableListOf<Int>()
        var end = ear.frameSize
        while (end <= sound.size && times.size < wanted.size) {
            ear.hear(sound.copyOfRange(end - ear.frameSize, end))
            val want = wanted[times.size]
            if (ear.hears(want)) {
                times += end.toDouble() / rate - 0.3
                ear.take(want)
            } else {
                ear.other()?.let { wrong += it }
            }
            end += rate / 40
        }
        return times to wrong
    }

    private val open = listOf(40, 45, 50, 55, 59, 64)
    private val tune = listOf(52, 52, 53, 55, 55, 53, 52, 50, 48, 48, 50, 52, 52, 50, 50)

    @Test
    fun everyNoteIsFollowedAlsoOverRingingStrings() {
        for (notes in listOf(open, open.reversed(), tune, listOf(40, 40, 43, 45, 40, 43, 45, 45, 41, 40), listOf(64, 65, 67, 69, 71, 72, 74, 76)))
            for ((every, ring) in listOf(0.3 to 0.3, 0.5 to 0.8, 1.0 to 3.0)) {
                val (times, wrong) = follow(notes, notes, every, ring, loud = 0.1f)
                assertEquals(notes.size, times.size, "$notes every $every, ringing $ring")
                times.forEachIndexed { i, t -> assertTrue(t - i * every in 0.0..0.25, "note $i of $notes came after ${t - i * every} s") }
                assertEquals(emptyList(), wrong)
            }
    }

    @Test
    fun softAndSlightlyOutOfTuneIsFine() {
        for (cents in listOf(-30.0, 30.0)) for (loud in listOf(0.03f, 0.1f)) assertEquals(tune.size, follow(tune, tune, 0.5, 0.8, loud, cents).first.size, "$cents cents, $loud loud")
    }

    /** After a D that still rings, another note than the one asked. */
    @Test
    fun aWrongNoteIsNoticedAndDoesNotSlipThrough() {
        val told = mutableListOf<Boolean>()
        for (off in listOf(-12, -7, -5, -4, -3, -2, -1, 1, 2, 3, 4, 5, 7, 12)) for (ring in listOf(0.6, 1.8)) for (p in 41..76 step 3) {
            if (p + off < 40 || p == 50 || p + off == 50) continue
            val (times, wrong) = follow(listOf(50, p), listOf(50, p + off), 0.6, ring, loud = 0.1f)
            // Over a ringing string an octave may get by: it is the right note after all.
            if (ring < 1 || off != 12) assertEquals(1, times.size, "${p + off} went through as $p, ringing $ring")
            if (ring < 1) {
                told += wrong == listOf(p + off)
            }
        }
        assertTrue(told.count { it } > told.size * 0.9, "only ${told.count { it }} of ${told.size} wrong notes were named")
    }

    @Test
    fun hissAndHumAreNoNotes() {
        val (times, wrong) = follow(listOf(43), listOf(43), 3.0, 3.0, loud = 0f)
        assertEquals(0, times.size)
        assertEquals(emptyList(), wrong)
    }

    /** Regression: an earlier still-ringing string must never pull through the next note across a bar line. */
    @Test
    fun ringingStringDoesNotPullNextNote() {
        val (abTimes, _) = follow(wanted = listOf(48, 50, 48), played = listOf(48, 50), every = 0.5, ring = 2.5, loud = 0.1f)
        assertEquals(2, abTimes.size, "ringing C3 pulled the third note without a pluck")

        val (repTimes, _) = follow(wanted = listOf(50, 50), played = listOf(50), every = 0.5, ring = 2.5, loud = 0.1f)
        assertEquals(1, repTimes.size, "ringing D3 triggered itself twice")

        val (realTimes, realWrong) = follow(wanted = listOf(48, 50, 48), played = listOf(48, 50, 48), every = 0.5, ring = 2.0, loud = 0.1f)
        assertEquals(3, realTimes.size, "three real plucks must all be accepted")
        assertEquals(emptyList(), realWrong)
    }
}

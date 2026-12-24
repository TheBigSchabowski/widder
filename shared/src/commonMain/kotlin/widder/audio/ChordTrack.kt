package widder.audio

import widder.core.ChordRhythm
import widder.core.ChordSound
import widder.core.Meter
import widder.core.ProgressionSettings
import widder.music.Voicing
import kotlin.math.exp
import kotlin.math.pow
import kotlin.random.Random

/** A progression worked out for the audio thread: when each chord starts and which notes it has. */
class ChordTrack(
    /** Where each chord starts, in bars from the first. */
    val starts: List<Double>,
    val bars: Double,
    /** The notes of each chord from low to high, without the bass. */
    val notes: List<List<Int>>,
    /** The bass note of each chord; empty = no bass. */
    val bass: List<Int>,
) {
    /** The chord sounding [at] bars after the start of the progression. */
    fun indexAt(at: Double): Int {
        val index = starts.binarySearch(at)
        return if (index >= 0) index else (-index - 2).coerceAtLeast(0)
    }

    companion object {
        fun of(s: ProgressionSettings): ChordTrack {
            val chords = s.chords
            val starts = s.progression.steps.runningFold(0.0) { at, step -> at + step.bars }
            return ChordTrack(starts.dropLast(1), starts.last(), Voicing.lead(chords), if (s.bass) chords.map(Voicing::bass) else emptyList())
        }
    }
}

/** How a chord is struck at one moment of the bar. */
internal enum class Strike { NONE, CHORD, NEXT_NOTE }

/** The rhythms, in half beats (whole beats in 6/8, whose beats are eighths already). */
internal object Comping {
    fun slotsPerBar(meter: Meter): Int = if (meter == Meter.SIX_EIGHT) 6 else meter.beats * 2

    /**
     * The half beat at [phase] (0..1) of the bar. With [triplets] the second half starts on the
     * third triplet, so eighths swing along with the shuffle groove.
     */
    fun slot(phase: Double, meter: Meter, triplets: Boolean): Int {
        if (meter == Meter.SIX_EIGHT) return (phase * 6).toInt().coerceIn(0, 5)
        val beats = phase * meter.beats
        val beat = beats.toInt().coerceIn(0, meter.beats - 1)
        return beat * 2 + if (beats - beat >= (if (triplets) 2.0 / 3 else 0.5) - 1e-9) 1 else 0
    }

    /** What happens at [slot]; a new chord is struck whatever the rhythm says. */
    fun strike(rhythm: ChordRhythm, slot: Int, meter: Meter): Strike {
        val hit = when (rhythm) {
            ChordRhythm.HELD -> false
            ChordRhythm.BARS -> slot == 0
            ChordRhythm.BEATS -> if (meter == Meter.SIX_EIGHT) slot % 3 == 0 else slot % 2 == 0
            ChordRhythm.EIGHTHS -> true
            // On one and on the "and" of two.
            ChordRhythm.OFFBEAT -> slot == 0 || slot == 3
            ChordRhythm.PICKED -> return Strike.NEXT_NOTE
        }
        return if (hit) Strike.CHORD else Strike.NONE
    }

    /** How hard: the one, the other beats, the eighths between them. */
    fun accent(slot: Int, meter: Meter): Float = when {
        slot == 0 -> 1f
        if (meter == Meter.SIX_EIGHT) slot == 3 else slot % 2 == 0 -> 0.82f
        else -> 0.62f
    }

    /** Up and down again through [count] notes: 0 1 2 3 2 1 0 ... */
    fun picked(step: Int, count: Int): Int {
        if (count <= 1) return 0
        val round = 2 * count - 2
        val i = step % round
        return if (i < count) i else round - i
    }
}

/** One sounding note of the chords. [next] gives a sample and moves on; it is over once [done]. */
internal abstract class ChordVoice(private val rate: Int, private var delay: Int) {
    var pitch = 0
        private set
    private var releasing = -1
    private var releaseLength = 1
    var done = false
        protected set
    protected var t = 0

    protected abstract fun sample(): Float

    fun release(seconds: Double) {
        if (releasing >= 0) return
        // Not even begun: a strum cut short.
        if (delay > 0) done = true
        releaseLength = (seconds * rate).toInt().coerceAtLeast(1)
        releasing = releaseLength
    }

    fun next(): Float {
        if (done) return 0f
        if (delay > 0) {
            delay--
            return 0f
        }
        var s = sample()
        t++
        if (releasing >= 0) {
            s *= releasing.toFloat() / releaseLength
            if (--releasing <= 0) done = true
        }
        return s
    }

    companion object {
        /** [table] is one period of a sine (piano) or of the sound itself, a power of two long. */
        fun create(sound: ChordSound, freq: Double, amp: Float, rate: Int, delay: Int, table: FloatArray, pitch: Int): ChordVoice = when (sound) {
            ChordSound.PIANO -> Struck(freq, amp, rate, delay, table)
            ChordSound.GUITAR -> PluckedString(freq, amp, rate, delay)
            ChordSound.ORGAN -> Sustained(freq, amp * 0.55f, rate, delay, table, attack = 0.012)
            ChordSound.PAD -> Sustained(freq, amp * 0.7f, rate, delay, table, attack = 0.25)
        }.also { it.pitch = pitch }

        fun releaseSeconds(sound: ChordSound): Double = when (sound) {
            ChordSound.PIANO -> 0.14
            ChordSound.GUITAR -> 0.09
            ChordSound.ORGAN -> 0.05
            ChordSound.PAD -> 0.45
        }
    }

    /** A piano-like tone: a few overtones, the higher ones dying away faster. */
    private class Struck(freq: Double, private val amp: Float, rate: Int, delay: Int, private val sine: FloatArray) : ChordVoice(rate, delay) {
        private val count = HARMONICS.indices.count { freq * (it + 1) < rate / 2.2 }
        private val increments = DoubleArray(count) { freq * (it + 1) * sine.size / rate }
        private val phases = DoubleArray(count) { it * 0.37 * sine.size }
        private val levels = FloatArray(count) { HARMONICS[it] }
        private val decays: FloatArray
        private val attack = 0.004f * rate

        init {
            val ring = (3.2 * 2.0.pow(-freqOctaves(freq) / 2)).coerceIn(0.5, 5.0)
            decays = FloatArray(count) { exp(-1.0 / (ring / (1 + it * 0.7) * rate)).toFloat() }
        }

        override fun sample(): Float {
            var sum = 0f
            for (h in 0 until count) {
                sum += sine[phases[h].toInt() and (sine.size - 1)] * levels[h]
                levels[h] *= decays[h]
                phases[h] += increments[h]
                if (phases[h] >= sine.size) phases[h] -= sine.size
            }
            if (levels[0] < 0.001f) done = true
            return sum * amp * if (t < attack) t / attack else 1f
        }
    }

    /** An organ or a pad: one looped period, as long as the chord lasts. */
    private class Sustained(freq: Double, private val amp: Float, rate: Int, delay: Int, private val table: FloatArray, attack: Double) : ChordVoice(rate, delay) {
        private val increment = freq * table.size / rate
        private val attack = (attack * rate).toFloat()
        private var phase = 0.0

        override fun sample(): Float {
            val j = phase.toInt()
            val f = (phase - j).toFloat()
            val a = table[j and (table.size - 1)]
            val b = table[(j + 1) and (table.size - 1)]
            phase += increment
            if (phase >= table.size) phase -= table.size
            return (a + (b - a) * f) * amp * if (t < attack) t / attack else 1f
        }
    }

    /**
     * A plucked string (Karplus-Strong): a burst of noise running round a delay line, losing its
     * edge with every pass. An all-pass tunes it between whole samples.
     */
    private class PluckedString(freq: Double, private val amp: Float, rate: Int, delay: Int) : ChordVoice(rate, delay) {
        private val line: FloatArray
        private val tuning: Float
        private val loss: Float
        private var pos = 0
        private var last = 0f
        private var allpassIn = 0f
        private var allpassOut = 0f
        private var level = 1f
        private val fade: Float

        init {
            // The averaging delays by half a sample, the all-pass by 0.1 to 1.1.
            val period = rate / freq - 0.5
            val whole = (period - 0.1).toInt().coerceAtLeast(2)
            val rest = period - whole
            tuning = ((1 - rest) / (1 + rest)).toFloat()
            val ring = (4.5 * 2.0.pow(-freqOctaves(freq) / 2)).coerceIn(0.8, 5.0)
            loss = 10.0.pow(-3.0 / (freq * ring)).toFloat()
            fade = 10.0.pow(-3.0 / (ring * 1.5 * rate)).toFloat()
            // Softened noise: a finger, not a plectrum. The mean is taken out, or the string would hum at 0 Hz.
            val random = Random(freq.toInt())
            var smooth = 0f
            line = FloatArray(whole) {
                smooth += (random.nextFloat() * 2 - 1 - smooth) * 0.5f
                smooth
            }
            val mean = line.average().toFloat()
            var peak = 0.01f
            for (i in line.indices) {
                line[i] -= mean
                peak = maxOf(peak, kotlin.math.abs(line[i]))
            }
            for (i in line.indices) line[i] /= peak
        }

        override fun sample(): Float {
            val out = line[pos]
            val averaged = (out + last) * 0.5f * loss
            last = out
            allpassOut = tuning * averaged + allpassIn - tuning * allpassOut
            allpassIn = averaged
            line[pos] = allpassOut
            if (++pos == line.size) pos = 0
            level *= fade
            if (level < 0.001f) done = true
            return out * amp * 1.5f
        }
    }
}

private val HARMONICS = floatArrayOf(1f, 0.45f, 0.22f, 0.12f, 0.07f, 0.04f)

/** Octaves above C3. */
private fun freqOctaves(freq: Double): Double = kotlin.math.ln(freq / 130.81) / kotlin.math.ln(2.0)

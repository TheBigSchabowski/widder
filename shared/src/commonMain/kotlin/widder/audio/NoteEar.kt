package widder.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Turns what the microphone hears into played notes, in two ways. Like a tuner it finds the one pitch
 * that sounds ([pitch]); that names any note, but only while the other strings are quiet. And because it is
 * known which note comes next, [hears] can look for just that one in what has been added to the
 * sound a moment ago, whatever else still rings.
 */
class NoteEar(private val rate: Int, private val tuning: Double = 440.0, private val gate: Float = 0.01f) {
    /** What [hear] wants: the newest samples, this many. */
    val frameSize = 2 * FFT
    private val pitchFrame = PitchTracker.frameSize(rate)
    private val window = FloatArray(FFT) { (0.5 - 0.5 * cos(2 * PI * it / FFT)).toFloat() }
    private val binHz = rate / 2.0 / FFT
    private val top = minOf(FFT / 2, (HIGHEST_HZ / binHz).toInt())

    /** The MIDI pitch heard right now and how far it is off; null = nothing clear. */
    var pitch: Int? = null
        private set
    var cents = 0
        private set

    /** How far the whole guitar seems to be off, in cents, from the notes taken so far. */
    private var drift = 0.0
    private val offs = ArrayDeque<Int>()

    /** How many looks in a row it has been the same. */
    var steady = 0
        private set

    /** The note last [take]n and how many looks ago; it may still ring. */
    var taken: Int? = null
        private set
    private var sinceTaken = 0
    private var struckAgain = false

    /**
     * Counts calls to [hear] and remembers every pitch class taken since the last silence.
     * Without this, returning to an earlier still-ringing string (e.g. C4 → D4 → C4 across a
     * bar line) would look "fresh" as soon as [PitchTracker] latches back onto it.
     */
    private var lookCount = 0
    private val ringing = mutableMapOf<Int, Int>()
    private val levels = ArrayDeque<Float>()
    private val brights = ArrayDeque<Float>()

    /** The strength of each frequency, now and in the looks before. */
    private val spectra = ArrayDeque<FloatArray>()
    private var added = FloatArray(top)
    /** Where the last note may still be adding something. */
    private val old = BooleanArray(top)
    /** The energy of the whole sound; huge = too quiet for anything to count. */
    private var total = 0f
    private var candidate = -1
    private var agreed = 0

    /** A single clear note that is not the one before still ringing. */
    val fresh: Boolean get() = steady >= STEADY && pitch!!.let { it % 12 != taken?.mod(12) || struckAgain }

    /** One look at the newest samples, about every 25 ms; [count] of them are real. */
    fun hear(frame: FloatArray, count: Int = frame.size) {
        if (count < frame.size) return reset()
        lookCount++
        sinceTaken++
        val tail = frame.copyOfRange(frame.size - pitchFrame, frame.size)
        val f = PitchTracker.detect(tail, pitchFrame, rate, gate)
        val level = loudness(frame)
        look(frame, level)
        if (f.isNaN()) {
            pitch = null
            steady = 0
            if (level < gate) {
                taken = null
                struckAgain = false
                ringing.clear()
                forget()
            }
            return
        }
        val exact = 69 + 12 * log2(f / tuning)
        val now = exact.roundToInt()
        steady = if (now == pitch) steady + 1 else 1
        pitch = now
        cents = ((exact - now) * 100).roundToInt()
        // A fresh strike is louder, and above all brighter: that shows even while other strings drown it.
        val bright = loudness(frame, apart = 8)
        levels.addLast(level)
        brights.addLast(bright)
        if (levels.size > RISE_LOOKS) {
            levels.removeFirst()
            brights.removeFirst()
        }
        if (levels.size == RISE_LOOKS && (level > levels.first() * RISE || bright > brights.first() * BRIGHT_RISE)) {
            // From here on the pitch has to settle anew: it may be another note that is being struck.
            struckAgain = true
            steady = 1
            forget()
        }
    }

    private fun forget() {
        levels.clear()
        brights.clear()
    }

    /** What has been added to the sound since a few looks ago. */
    private fun look(frame: FloatArray, level: Float) {
        val now = spectrum(frame)
        val before = if (spectra.size >= BACK) spectra.first() else null
        spectra.addLast(now)
        if (spectra.size > BACK) spectra.removeFirst()
        var all = 0f
        for (i in now.indices) {
            val a = (now[i] - (before?.get(i) ?: 0f)).coerceAtLeast(0f)
            added[i] = a
            all += now[i] * now[i]
        }
        total = if (level < gate) Float.MAX_VALUE else all
    }

    /** Whether [wanted] has just been struck. To be asked once per look. */
    fun hears(wanted: Int): Boolean {
        if (wanted != candidate) {
            candidate = wanted
            agreed = 0
        }
        // Brief refractory gap after accepting a note so a trailing frame never pulls the next note along.
        if (taken != null && sinceTaken < MIN_GAP) {
            agreed = 0
            return false
        }
        val pc = wanted.mod(12)
        val wasRinging = pc in ringing
        if (fresh && pitch == wanted && rightOctave(wanted) && (!wasRinging || struckAgain)) return true
        // The same note again needs its string to have been struck again, not just to ring on.
        val again = pc == taken?.mod(12)
        // The tuner is sure to hear the same note in another octave: then the overtones deceive.
        val octave = steady >= STEADY && pitch!!.let { it != wanted && it.mod(12) == pc && rightOctave(it) }
        val minNew = if (again && !struckAgain) NEW_REPEAT else NEW
        val there = !octave && !(again && sinceTaken < BACK * 2) && explained(wanted, minNew) > EXPLAINED && isItself(wanted)
        agreed = if (there) agreed + 1 else 0
        return agreed >= 2
    }

    /** Another note than the one waited for that was clearly struck and held; said once per note. The last one ringing on is none. */
    fun other(): Int? = pitch?.takeIf { fresh && steady == HELD && it != taken && explained(it) > EXPLAINED && rightOctave(it) }

    /**
     * How much of the new sound belongs to the overtones of [pitch], 0..1. What the last note may still be adding is
     * left out; when hardly anything is left (below [minNew] of [total]), nothing is new.
     */
    private fun explained(pitch: Int, minNew: Float = NEW): Float {
        val mine = BooleanArray(top)
        mark(mine, pitch, 0.0)
        old.fill(false)
        taken?.takeIf { sinceTaken < 2 * BACK && it != pitch }?.let { mark(old, it, SKIRT) }
        var sum = 0f
        var all = 0f
        for (i in added.indices) {
            if (old[i]) continue
            val e = added[i] * added[i]
            if (mine[i]) sum += e
            all += e
        }
        return if (all < minNew * total) 0f else sum / all
    }

    /** Not a relative that shares overtones with [pitch]: the octave above lacks the odd ones, the one below has more in between, a fifth lacks the first two. */
    private fun isItself(pitch: Int): Boolean {
        val f = hz(pitch)
        val own = (1..6).map { strength(added, it * f, skip = old) }
        val odd = own[0] + own[2] + own[4]
        val even = own[1] + own[3] + own[5]
        val between = maxOf(strength(added, 0.5 * f, skip = old), strength(added, 1.5 * f, skip = old))
        return odd > 0.15f * even && maxOf(own[0], own[1]) > 0.1f * own.max() && between < own.max()
    }

    /** Whether the tuner took the right octave: nothing in between the overtones, and not only every other one there. */
    private fun rightOctave(pitch: Int): Boolean {
        val now = spectra.lastOrNull() ?: return true
        val f = hz(pitch)
        val own = (1..6).map { strength(now, it * f) }
        val between = maxOf(strength(now, 0.5 * f), strength(now, 1.5 * f))
        return maxOf(own[0], own[2], own[4]) > 0.03f * own.max() && between < 0.3f * own.max()
    }

    private fun strength(spectrum: FloatArray, hz: Double, skip: BooleanArray? = null): Float {
        val at = (hz / binHz).roundToInt()
        var best = 0f
        for (i in at - 1..at + 1) if (i in spectrum.indices && skip?.get(i) != true) best = maxOf(best, spectrum[i] * spectrum[i])
        return best
    }

    private fun hz(pitch: Int) = tuning * 2.0.pow((pitch - 69 + drift / 100) / 12)

    /** Marks where the overtones of [pitch] are, [more] bins wider than needed. */
    private fun mark(bins: BooleanArray, pitch: Int, more: Double) {
        val f = hz(pitch)
        var h = 1
        while (h * f / binHz < bins.size) {
            val at = h * f / binHz
            val wide = maxOf(1.5, at * WIDTH) + more
            for (i in (at - wide).roundToInt()..(at + wide).roundToInt()) if (i in bins.indices && abs(i - at) <= wide) bins[i] = true
            h++
        }
    }

    /** The note [pitch] was judged; it does not count again while it rings. */
    fun take(pitch: Int) {
        if (pitch == this.pitch && steady >= STEADY) {
            offs.addLast(cents)
            if (offs.size > 7) offs.removeFirst()
            drift = offs.sorted()[offs.size / 2].toDouble()
        }
        taken = pitch
        ringing[pitch.mod(12)] = lookCount
        sinceTaken = 0
        struckAgain = false
        steady = 0
        agreed = 0
        forget()
    }

    /** Silence, or nothing to listen for. */
    fun reset() {
        pitch = null
        steady = 0
        taken = null
        struckAgain = false
        ringing.clear()
        agreed = 0
        forget()
        spectra.clear()
    }

    /**
     * The level of the newest 30 ms, long enough for two swings of a guitar's low E. As differences between samples
     * a few [apart] it is that of the overtones, without the booming fundamentals.
     */
    private fun loudness(frame: FloatArray, apart: Int = 0): Float {
        val count = (rate * 0.03).toInt().coerceAtMost(frame.size)
        var sum = 0f
        for (i in frame.size - count until frame.size) (if (apart == 0) frame[i] else frame[i] - frame[i - apart]).let { sum += it * it }
        return sqrt(sum / count)
    }

    /** Strengths up to [HIGHEST_HZ], of the sound at half its rate. */
    private fun spectrum(frame: FloatArray): FloatArray {
        val re = FloatArray(FFT) { (frame[2 * it] + frame[2 * it + 1]) * 0.5f * window[it] }
        val im = FloatArray(FFT)
        fft(re, im)
        return FloatArray(top) { sqrt(re[it] * re[it] + im[it] * im[it]) }
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        var j = 0
        for (i in 1 until FFT) {
            var bit = FFT shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        var size = 2
        while (size <= FFT) {
            val half = size / 2
            val step = FFT / size
            for (start in 0 until FFT step size) for (k in 0 until half) {
                val c = COS[k * step]
                val s = -SIN[k * step]
                val a = start + k
                val b = a + half
                val x = re[b] * c - im[b] * s
                val y = re[b] * s + im[b] * c
                re[b] = re[a] - x
                im[b] = im[a] - y
                re[a] += x
                im[a] += y
            }
            size *= 2
        }
    }

    companion object {
        /** Looks a pitch has to stay to count. */
        private const val STEADY = 3

        /** Looks until a note nobody waits for is called one. */
        private const val HELD = 8

        /** A strike: this much louder than so many looks ago. */
        private const val RISE = 1.2f
        private const val BRIGHT_RISE = 1.35f
        private const val RISE_LOOKS = 4

        /** About 190 ms at half the rate: enough to tell a low E from an F by their overtones. */
        private const val FFT = 4096
        private const val HIGHEST_HZ = 2500.0

        /** Looks between the two spectra compared. */
        private const val BACK = 7

        /** Share of the new sound that has to belong to the note. */
        private const val EXPLAINED = 0.6f

        /** Share of the whole sound that has to be new. */
        private const val NEW = 0.08f

        /** Stricter new-energy threshold when repeating the just-taken pitch without a detected attack rise. */
        private const val NEW_REPEAT = 0.16f

        /** Minimum looks (~75 ms at 40 Hz) after taking a note before another note can trigger. */
        private const val MIN_GAP = 3

        /** Bins next to an overtone of the last note where its attack still shows. */
        private const val SKIRT = 1.5

        /** Half the width of an overtone, about 35 cents: strings are never quite in tune. */
        private const val WIDTH = 0.0204
        private val COS = FloatArray(FFT / 2) { cos(2 * PI * it / FFT).toFloat() }
        private val SIN = FloatArray(FFT / 2) { sin(2 * PI * it / FFT).toFloat() }
    }
}

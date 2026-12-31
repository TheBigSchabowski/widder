package widder.audio

import widder.core.AudioEdit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The mind map's sound: recorded chords cut to where they sound, and two chords in a row. */
object MindMapAudio {
    /** Seconds from the I to the second chord. */
    const val BEAT = 1.6
    private const val LAST = 2.6
    private const val FADE = 0.08

    /** Quieter than this (about -46 dBFS) nobody played anything. */
    private const val SILENCE = 0.005f

    /**
     * Finds the chord in a recording: from just before it is struck to where it has died away, at full
     * level, so that every chord starts on the beat and none stands out by its volume. Null if nothing sounds.
     */
    fun autoCut(pcm: Pcm): AudioEdit? {
        val window = max(1, pcm.sampleRate / 100)
        val levels = FloatArray((pcm.frames + window - 1) / window) { pcm.peak(it * window, (it + 1) * window) }
        val peak = levels.maxOrNull() ?: return null
        if (peak < SILENCE) return null
        // The strike is loud; fingers finding the strings before it are not.
        val first = levels.indexOfFirst { it >= peak * 0.12f }
        val last = levels.indexOfLast { it >= peak * 0.02f }
        val start = max(0.0, (first * window).toDouble() / pcm.sampleRate - 0.02)
        val end = ((last + 1) * window).toDouble() / pcm.sampleRate + 0.05
        return AudioEdit(trimStart = start, trimEnd = end.takeIf { it < pcm.duration }, normalize = true, fadeOut = 0.05)
    }

    /** The [chords], each exactly one [BEAT] after the one before; long ones are faded out. */
    fun sequence(vararg chords: Pcm): Pcm {
        val rate = chords.maxOf { it.sampleRate }
        val all = chords.map { it.resample(rate).toStereo() }
        val beat = (BEAT * rate).roundToInt()
        val end = beat * all.lastIndex
        val length = end + min(all.last().frames, (LAST * rate).roundToInt())
        return Pcm(
            rate,
            List(2) { c ->
                FloatArray(length).also { out ->
                    all.forEachIndexed { i, pcm -> copyFaded(pcm.channels[c], out, i * beat, if (i == all.lastIndex) length - end else beat, rate) }
                }
            },
        )
    }

    private fun copyFaded(from: FloatArray, into: FloatArray, at: Int, limit: Int, rate: Int) {
        val n = min(from.size, limit)
        val fade = if (from.size > limit) min(n, (FADE * rate).roundToInt()) else 0
        for (i in 0 until n) into[at + i] = from[i] * if (i >= n - fade) (n - i).toFloat() / fade else 1f
    }
}

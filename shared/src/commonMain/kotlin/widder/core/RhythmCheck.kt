package widder.core

import widder.music.Score
import kotlin.math.abs

/** Compares taps with a written rhythm. */
object RhythmCheck {
    /** [hits] has one entry per note (rests left out); [extra] taps belong to none. */
    data class Result(val hits: List<Boolean>, val extra: Int, val right: Boolean)

    /** Everyone taps a little early or late, and so does every sound card: that much is taken out first. */
    private const val MAX_SHIFT = 0.15

    fun onsets(score: Score, bpm: Double): List<Double> =
        score.events.zip(score.starts).filter { !it.first.isRest }.map { it.second * 60.0 / bpm }

    /** [taps] in seconds from the first bar's one. */
    fun check(score: Score, bpm: Double, taps: List<Double>): Result {
        val onsets = onsets(score, bpm)
        if (taps.isEmpty()) return Result(onsets.map { false }, 0, false)
        val tolerance = minOf(0.15, 60.0 / bpm * 0.24)
        val offsets = taps.map { t -> t - onsets.minBy { abs(it - t) } }.sorted()
        val shift = offsets[offsets.size / 2].coerceIn(-MAX_SHIFT, MAX_SHIFT)
        val left = taps.map { it - shift }.toMutableList()
        val hits = onsets.map { at ->
            val best = left.minByOrNull { abs(it - at) }
            (best != null && abs(best - at) <= tolerance).also { if (it) left.remove(best) }
        }
        return Result(hits, left.size, hits.count { it } >= hits.size * 0.8 && left.size <= maxOf(1, hits.size / 5))
    }
}

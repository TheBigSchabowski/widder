package widder.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure Kotlin WSOLA (Waveform Similarity Overlap-Add) time-stretcher.
 * Changes playback speed of audio clips (WAV/MP3/M4A/FLAC/OGG) while preserving pitch.
 */
object TimeStretch {

    /**
     * Returns [pcm] scaled to [speed]x tempo without changing pitch.
     * Speed > 1 shortens the clip; speed < 1 lengthens it.
     */
    fun stretch(pcm: Pcm, speed: Double): Pcm {
        if (abs(speed - 1.0) < 0.01 || pcm.frames < 64 || pcm.channels.isEmpty()) return pcm
        val s = speed.coerceIn(0.25, 4.0)

        // ~46 ms analysis window (2048 samples at 44.1 kHz), even so synHop = win / 2 is exact.
        var win = ((pcm.sampleRate * 0.046).roundToInt()).coerceIn(64, pcm.frames)
        if (win % 2 != 0) win -= 1
        if (win < 64) return pcm
        val synHop = win / 2
        val search = min(synHop, (pcm.sampleRate * 0.012).roundToInt().coerceAtLeast(8))

        // Hann window satisfies COLA (Constant Overlap-Add) at 50% overlap.
        val hann = FloatArray(win) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / win))).toFloat()
        }

        // Compute mono mix for waveform similarity search so all channels stay phase-locked.
        val nCh = pcm.channels.size
        val mono = FloatArray(pcm.frames)
        for (ch in pcm.channels) {
            for (i in 0 until pcm.frames) mono[i] += ch[i]
        }
        if (nCh > 1) {
            val inv = 1f / nCh
            for (i in mono.indices) mono[i] *= inv
        }

        val outFrames = (pcm.frames / s).roundToInt().coerceAtLeast(1)
        val out = Array(nCh) { FloatArray(outFrames) }
        val norm = FloatArray(outFrames)
        val maxStart = (pcm.frames - win).coerceAtLeast(0)

        fun addFrame(inStart: Int, outStart: Int) {
            val count = min(win, min(pcm.frames - inStart, outFrames - outStart))
            for (i in 0 until count) {
                val w = hann[i]
                val oi = outStart + i
                val ii = inStart + i
                norm[oi] += w
                for (c in 0 until nCh) {
                    out[c][oi] += pcm.channels[c][ii] * w
                }
            }
        }

        // First frame starts at 0.
        addFrame(0, 0)
        var prevIn = 0

        var outPos = synHop
        while (outPos < outFrames) {
            val idealIn = (outPos * s).roundToInt().coerceIn(0, maxStart)
            // Natural continuation of the previous frame is our reference waveform.
            val natStart = (prevIn + synHop).coerceIn(0, maxStart)
            val lo = max(0, idealIn - search)
            val hi = min(maxStart, idealIn + search)

            var bestIn = idealIn
            if (hi > lo && natStart + synHop <= pcm.frames) {
                var bestCorr = Double.NEGATIVE_INFINITY
                // Coarse search (step 2) then fine refinement around the peak for speed.
                var cand = lo
                while (cand <= hi) {
                    val corr = correlation(mono, natStart, cand, synHop)
                    if (corr > bestCorr) {
                        bestCorr = corr
                        bestIn = cand
                    }
                    cand += 2
                }
                val fineLo = max(lo, bestIn - 2)
                val fineHi = min(hi, bestIn + 2)
                for (c2 in fineLo..fineHi) {
                    val corr = correlation(mono, natStart, c2, synHop)
                    if (corr > bestCorr) {
                        bestCorr = corr
                        bestIn = c2
                    }
                }
            }

            addFrame(bestIn, outPos)
            prevIn = bestIn
            outPos += synHop
        }

        // Normalize by accumulated window weights so leading/trailing edges and overlaps have unity gain.
        for (i in 0 until outFrames) {
            val w = norm[i]
            if (w > 1e-4f) {
                val inv = 1f / w
                for (c in 0 until nCh) {
                    out[c][i] = (out[c][i] * inv).coerceIn(-1f, 1f)
                }
            }
        }

        return Pcm(pcm.sampleRate, out.toList())
    }

    /** Normalized cross-correlation between [mono] slices at [a] and [b] over [len] samples. */
    private fun correlation(mono: FloatArray, a: Int, b: Int, len: Int): Double {
        var dot = 0.0
        var ea = 0.0
        var eb = 0.0
        for (i in 0 until len) {
            val va = mono[a + i].toDouble()
            val vb = mono[b + i].toDouble()
            dot += va * vb
            ea += va * va
            eb += vb * vb
        }
        return dot / sqrt(ea * eb + 1e-12)
    }
}

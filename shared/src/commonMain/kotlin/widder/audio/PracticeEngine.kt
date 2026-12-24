package widder.audio

import widder.core.ChordSound
import widder.core.DroneSound
import widder.core.DrumKit
import widder.core.PracticeSettings
import kotlin.concurrent.Volatile
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/** One recorded loop: mono samples at [rate], played over and over. */
class Loop(
    val samples: FloatArray,
    val rate: Int,
    /** Bars it spans, locked to the bar clock; 0 = free, it just repeats. */
    val bars: Int = 0,
    /** The bar number (see [PracticeEngine.Clock.bar]) where the loop begins. */
    val origin: Long = 0,
)

/**
 * The practice mode's sound: a drone, a drum machine, a chord progression and a loop, rendered block by
 * block on the audio thread. The UI only swaps [settings] and flips [droneOn] / [drumsOn]; every change is faded, so
 * a new root note or tempo never clicks.
 *
 * The drum part is NicheLooper's RhythmSection in Kotlin: the bar clock runs as a phase from 0 to 1,
 * so a tempo change keeps the position within the bar.
 */
class PracticeEngine(private val samples: () -> DrumSamples? = { null }) : LiveSource {
    @Volatile var settings = PracticeSettings()
    @Volatile var droneOn = false
    @Volatile var drumsOn = false
    @Volatile var loop: Loop? = null
    @Volatile var loopOn = false

    /** The progression to play while [chordsOn]; on the same bar clock as the drums. */
    @Volatile var chords: ChordTrack? = null
    @Volatile var chordsOn = false

    /** The chord being played, -1 while there is none; for the UI. */
    @Volatile var chord = -1
        private set

    /** Where the bar clock stood at the end of the last block. */
    class Clock(
        /** Frames rendered since the output opened. */
        val frame: Long,
        /** Bars since the clock started, the fraction is the position in the bar. */
        val bar: Double,
        val framesPerBar: Double,
        val rate: Int,
        val running: Boolean,
        /** Where the loop stands, in its samples (see [loopAt]). */
        val loop: Double = 0.0,
    )

    @Volatile var clock = Clock(0, 0.0, 1.0, Synth.SAMPLE_RATE, false)
        private set

    /** The beat being played (0 = one), -1 while the drums are off; for the UI. */
    @Volatile var beat = -1
        private set

    private var rate = Synth.SAMPLE_RATE
    private var kits = emptyMap<DrumKit, KitSounds>()
    private var clicks = emptyList<FloatArray>()
    private val tables = HashMap<DroneSound, FloatArray>()

    // Bar clock.
    private var phase = 0.0
    private var bars = 0L
    private var frames = 0L
    private var lastStep = -1
    private var lastSteps = 0
    private var clockRunning = false

    // One-shot voices: drums and clicks.
    private val voiceBuf = arrayOfNulls<FloatArray>(MAX_VOICES)
    private val voicePos = IntArray(MAX_VOICES)
    private val voiceGain = FloatArray(MAX_VOICES)
    private val voiceFade = FloatArray(MAX_VOICES)
    private val voiceKind = IntArray(MAX_VOICES) { -1 }

    // Drone.
    private val tones = ArrayList<Tone>()
    private var droneKey: List<Any>? = null
    private val plucks = ArrayList<Pluck>()
    private var pluckClock = 0
    private var pluckIndex = 0
    private var lfo = 0.0

    // Chord progression.
    private val chordVoices = ArrayList<ChordVoice>()
    private var playingTrack: ChordTrack? = null
    private var chordsRunning = false

    /** The bar the progression's first chord fell on, and the loop it has been playing along with. */
    private var chordOrigin = 0L
    private var chordLoop: Loop? = null
    private var lastSlot = -1
    private var lastChord = -1
    private var pickStep = 0
    private var chordLevel = 0f

    private var drumLevel = 0f
    private var droneLevel = 0f

    // Loop.
    private var playingLoop: Loop? = null
    private var loopPos = 0.0
    private var loopLevel = 0f

    override fun prepare(sampleRate: Int) {
        rate = sampleRate
        val bundled = samples()
        kits = DrumKit.entries.associateWith { DrumKits.build(it, sampleRate, bundled) }
        clicks = DrumKits.clicks(sampleRate)
        for (sound in DroneSound.entries) tables[sound] = wavetable(sound)
        reset()
    }

    /** Back to silence, the bar clock to one. */
    fun reset() {
        phase = 0.0
        bars = 0
        frames = 0
        playingLoop = null
        loopPos = 0.0
        loopLevel = 0f
        lastStep = -1
        lastSteps = 0
        clockRunning = false
        voiceKind.fill(-1)
        tones.clear()
        plucks.clear()
        droneKey = null
        pluckClock = 0
        pluckIndex = 0
        beat = -1
        chordVoices.clear()
        chordsRunning = false
        chordLevel = 0f
        chord = -1
    }

    override fun render(left: FloatArray, right: FloatArray, frames: Int) {
        val s = settings
        val drums = drumsOn
        val groove = Grooves.find(s.groove, s.meter)
        val kit = kits[s.kit]
        val framesPerBar = rate * 60.0 / s.bpm.coerceIn(PracticeSettings.MIN_BPM, PracticeSettings.MAX_BPM) * s.meter.beats
        val l = loop
        if (l !== playingLoop) {
            playingLoop = l
            loopPos = 0.0
        }
        val locked = l != null && l.bars > 0 && loopOn
        val track = chords.takeIf { chordsOn }
        // The bar clock runs for the drums, the chords and a loop locked to it; started anew, it begins
        // on the loop's first bar, so they all come in together.
        val running = drums || locked || track != null
        if (running && !clockRunning) {
            phase = 0.0
            bars = if (l != null && l.bars > 0) l.origin else 0
            lastStep = -1
        }
        clockRunning = running
        if (!drums) beat = -1
        updateDrone(s)
        updateChords(track, l.takeIf { locked })
        val smooth = 1f / (0.03f * rate)
        val drumTarget = s.drumVolume.coerceIn(0f, 1f)
        val droneTarget = if (droneOn) s.droneVolume.coerceIn(0f, 1f) else 0f
        val loopTarget = if (loopOn && l != null) s.loopVolume.coerceIn(0f, 1f) else 0f
        val chordTarget = s.chords.volume.coerceIn(0f, 1f)
        val lfoStep = 2 * PI * 0.13 / rate
        for (i in 0 until frames) {
            if (running) {
                if (drums && kit != null) tick(groove, kit, s)
                if (track != null) comp(track, groove, framesPerBar, s)
                phase += 1.0 / framesPerBar
                if (phase >= 1.0) {
                    phase -= 1.0
                    bars++
                }
            }
            if (s.sound == DroneSound.TANPURA && droneOn) schedulePlucks(s)
            drumLevel += (drumTarget - drumLevel) * smooth
            droneLevel += (droneTarget - droneLevel) * smooth
            lfo += lfoStep
            chordLevel += (chordTarget - chordLevel) * smooth
            loopLevel += (loopTarget - loopLevel) * smooth
            val looped = if (l != null && loopLevel > 0.0001f) loopSample(l, locked) * loopLevel else 0f
            val out = limit(voices() * drumLevel + drone() * droneLevel + chordSound() * chordLevel + looped)
            left[i] = out
            right[i] = out
        }
        if (lfo > 2 * PI) lfo -= 2 * PI
        this.frames += frames
        clock = Clock(this.frames, bars + phase, framesPerBar, rate, clockRunning, if (l != null) loopAt(l, locked) else 0.0)
    }

    /** The loop's position in its samples: from the bar clock when locked, else where it has got to. */
    private fun loopAt(l: Loop, locked: Boolean): Double =
        if (locked) (((bars - l.origin) % l.bars + l.bars) % l.bars + phase) / l.bars * l.samples.size else loopPos

    /** The loop's next sample: from the bar clock when locked, else simply the next one. */
    private fun loopSample(l: Loop, locked: Boolean): Float {
        val n = l.samples.size
        if (n == 0) return 0f
        val pos = loopAt(l, locked)
        if (!locked) {
            loopPos += l.rate.toDouble() / rate
            if (loopPos >= n) loopPos -= n
        }
        val j = pos.toInt().coerceIn(0, n - 1)
        val f = (pos - j).toFloat()
        return l.samples[j] + (l.samples[(j + 1) % n] - l.samples[j]) * f
    }

    // region drums

    private fun tick(groove: Groove, kit: KitSounds, s: PracticeSettings) {
        val step = (phase * groove.steps).toInt().coerceIn(0, groove.steps - 1)
        if (groove.steps != lastSteps) {
            // A groove with another resolution: lastStep counts in the old grid. Adopt the current
            // step without firing it - one missed hit beats a double trigger.
            lastSteps = groove.steps
            if (lastStep >= 0) {
                lastStep = step
                return
            }
        }
        if (step == lastStep) return
        lastStep = step
        val bit = 1 shl step
        if (step % groove.stepsPerBeat == 0) {
            beat = step / groove.stepsPerBeat
            if (s.click || s.kit == DrumKit.CLICK) {
                val accent = when {
                    step == 0 -> 0
                    groove.midAccent and bit != 0 -> 1
                    else -> 2
                }
                trigger(clicks[accent], 1f, CLICK, choke = true)
            }
        }
        if (s.kit == DrumKit.CLICK) return
        if (groove.kick and bit != 0) trigger(kit.kick, if (groove.kickAccent and bit != 0) 1f else 0.6f, KICK)
        if (groove.snare and bit != 0) trigger(kit.snare, if (groove.snareAccent and bit != 0) 1f else 0.32f, SNARE)
        if (groove.hat and bit != 0) trigger(kit.hat, if (groove.hatAccent and bit != 0) 1f else 0.55f, HAT, choke = kit.hatChokes)
    }

    private fun trigger(buf: FloatArray, gain: Float, kind: Int, choke: Boolean = false) {
        if (choke) {
            // Cut the ringing one within a few milliseconds instead of at once, which would click.
            for (v in 0 until MAX_VOICES) if (voiceKind[v] == kind) voiceFade[v] = voiceGain[v] / (0.004f * rate)
        }
        var slot = (0 until MAX_VOICES).firstOrNull { voiceKind[it] == -1 }
        if (slot == null) slot = (0 until MAX_VOICES).maxBy { voicePos[it] }
        voiceBuf[slot] = buf
        voicePos[slot] = 0
        voiceGain[slot] = gain
        voiceFade[slot] = 0f
        voiceKind[slot] = kind
    }

    private fun voices(): Float {
        var sum = 0f
        for (v in 0 until MAX_VOICES) {
            if (voiceKind[v] == -1) continue
            val buf = voiceBuf[v]!!
            sum += buf[voicePos[v]] * voiceGain[v]
            voiceGain[v] -= voiceFade[v]
            if (++voicePos[v] >= buf.size || voiceGain[v] <= 0f) voiceKind[v] = -1
        }
        return sum
    }

    // endregion

    // region chords

    /** Switches the progression on and off, and places a new one on the bar clock. */
    private fun updateChords(track: ChordTrack?, locked: Loop?) {
        if (track == null) {
            if (chordsRunning) releaseChords(RELEASE_SECONDS)
            chordsRunning = false
            chord = -1
            return
        }
        val before = playingTrack
        // Another key, colour or voicing keeps its place; other chord lengths start over.
        val sameShape = before != null && before.starts == track.starts && before.bars == track.bars
        if (!chordsRunning || !sameShape) {
            when {
                // Next to a loop the chords keep to its bars - to where they stood when it was played.
                locked != null -> if (locked !== chordLoop || !sameShape) chordOrigin = locked.origin
                else -> chordOrigin = bars
            }
            lastChord = -1
        } else if (before !== track) {
            lastChord = -1
        }
        if (locked != null) chordLoop = locked
        playingTrack = track
        chordsRunning = true
    }

    /** Strikes the chords as the progression and the rhythm have them at this moment of the bar. */
    private fun comp(track: ChordTrack, groove: Groove, framesPerBar: Double, s: PracticeSettings) {
        val slot = Comping.slot(phase, s.meter, groove.stepsPerBeat == 3)
        // Half a frame ahead: a chord that starts on the bar line must not come one frame late by rounding.
        var at = (bars - chordOrigin + phase + 0.5 / framesPerBar) % track.bars
        if (at < 0) at += track.bars
        val index = track.indexAt(at)
        val changed = index != lastChord
        if (!changed && slot == lastSlot) return
        lastSlot = slot
        val rhythm = s.chords.rhythm
        val strike = Comping.strike(rhythm, slot, s.meter)
        if (!changed && strike == Strike.NONE) return
        val accent = Comping.accent(slot, s.meter)
        val sound = s.chords.sound
        val notes = track.notes[index]
        if (changed || strike == Strike.CHORD) releaseChords(ChordVoice.releaseSeconds(sound))
        if (changed) {
            lastChord = index
            chord = index
            pickStep = 0
        }
        if (changed || slot == 0) track.bass.getOrNull(index)?.let { play(it, 0.21f, sound, 0, s) }
        if (strike == Strike.NEXT_NOTE) {
            // Held sounds would pile up into a cluster; plucked ones ring on.
            if (sound == ChordSound.ORGAN || sound == ChordSound.PAD) releaseChords(ChordVoice.releaseSeconds(sound), above = track.bass.getOrNull(index))
            play(notes[Comping.picked(pickStep++, notes.size)], 0.2f * (0.7f + 0.3f * accent), sound, 0, s)
            return
        }
        // Strummed: string after string, back up on the off-beats.
        val spread = if (sound == ChordSound.GUITAR) (0.011 * rate).toInt() else 0
        val upward = strike == Strike.CHORD && slot % 2 == 1 && s.meter != widder.core.Meter.SIX_EIGHT
        for ((i, pitch) in notes.withIndex()) {
            play(pitch, 0.13f * accent, sound, spread * if (upward) notes.lastIndex - i else i, s)
        }
    }

    private fun play(pitch: Int, amp: Float, sound: ChordSound, delay: Int, s: PracticeSettings) {
        while (chordVoices.size >= MAX_CHORD_VOICES) chordVoices.removeAt(0)
        val table = tables.getValue(
            when (sound) {
                ChordSound.ORGAN -> DroneSound.ORGAN
                ChordSound.PAD -> DroneSound.PAD
                else -> DroneSound.SINE
            },
        )
        chordVoices += ChordVoice.create(sound, frequency(pitch, s.tuning), amp, rate, delay, table, pitch)
    }

    private fun releaseChords(seconds: Double, above: Int? = null) {
        for (v in chordVoices) if (above == null || v.pitch > above) v.release(seconds)
    }

    private fun chordSound(): Float {
        var sum = 0f
        var i = 0
        while (i < chordVoices.size) {
            val v = chordVoices[i]
            sum += v.next()
            if (v.done) chordVoices.removeAt(i) else i++
        }
        return sum
    }

    // endregion

    // region drone

    private class Tone(val table: FloatArray, val increment: Double, val amp: Float, val breath: Double) {
        var phase = 0.0
        var gain = 0f
        var target = 1f
    }

    /** A tanpura string: harmonics with their own decay and a "jawari" bloom in the upper ones. */
    private class Pluck(freq: Double, rate: Int, val amp: Float) {
        val increments: DoubleArray
        val decays: FloatArray
        val envelopes: FloatArray
        val phases: DoubleArray
        val blooms: IntArray
        var t = 0

        init {
            val count = (1..HARMONICS).count { freq * it < rate / 2.5 }
            increments = DoubleArray(count) { freq * (it + 1) * TABLE_SIZE / rate }
            decays = FloatArray(count) { exp(-1.0 / (3.2 / (1 + 0.12 * it) * rate)).toFloat() }
            envelopes = FloatArray(count) { 1f / (it + 1f).pow(0.6f) }
            // The partials add up to several times the fundamental; scale the string back to about 1.
            val total = envelopes.sum()
            for (h in envelopes.indices) envelopes[h] /= total * 0.9f
            phases = DoubleArray(count) { it * 0.31 * TABLE_SIZE }
            blooms = IntArray(count) { ((0.25 + 0.07 * it) * rate).toInt() }
        }
    }

    /** Which tones the settings ask for; a change fades the old ones out and the new ones in. */
    private fun updateDrone(s: PracticeSettings) {
        val pitches = dronePitches(s)
        val key: List<Any>? = if (droneOn && s.sound != DroneSound.TANPURA) listOf(s.sound, s.tuning, s.droneCents, pitches) else null
        if (key == droneKey) return
        droneKey = key
        for (t in tones) t.target = 0f
        if (key == null) return
        val table = tables.getValue(s.sound)
        for ((k, p) in pitches.withIndex()) {
            val amp = when (p - pitches[0]) {
                0 -> 0.20f
                7 -> 0.15f
                else -> 0.13f
            }
            tones += Tone(table, frequency(p, s.tuning, s.droneCents) * TABLE_SIZE / rate, amp, k * 2.1)
        }
    }

    private fun drone(): Float {
        var sum = 0f
        val fade = 1f / (0.15f * rate)
        var i = 0
        while (i < tones.size) {
            val t = tones[i]
            if (t.gain < t.target) t.gain = minOf(t.target, t.gain + fade) else if (t.gain > t.target) t.gain = maxOf(t.target, t.gain - fade)
            if (t.gain <= 0f && t.target == 0f) {
                tones.removeAt(i)
                continue
            }
            val breath = if (t.table === tables[DroneSound.PAD]) 1f + 0.12f * sin(lfo + t.breath).toFloat() else 1f
            sum += lookup(t.table, t.phase) * t.amp * t.gain * breath
            t.phase += t.increment
            if (t.phase >= TABLE_SIZE) t.phase -= TABLE_SIZE
            i++
        }
        return sum + plucks()
    }

    /** The tanpura's cycle: Pa (or the octave), Sa, Sa, low Sa - then a breath. */
    private fun schedulePlucks(s: PracticeSettings) {
        if (pluckClock-- > 0) return
        val pitch = tanpuraStrings(s)[pluckIndex]
        if (plucks.size >= MAX_PLUCKS) plucks.removeAt(0)
        plucks += Pluck(frequency(pitch, s.tuning, s.droneCents), rate, if (pluckIndex == 3) 0.20f else 0.15f)
        pluckClock = ((if (pluckIndex == 3) 1.6 else 0.75) * rate).toInt()
        pluckIndex = (pluckIndex + 1) % 4
    }

    private fun plucks(): Float {
        var sum = 0f
        val table = tables.getValue(DroneSound.SINE)
        val attack = 0.004f * rate
        val end = (PLUCK_SECONDS * rate).toInt()
        val fadeFrom = end - rate
        var i = 0
        while (i < plucks.size) {
            val p = plucks[i]
            if (p.t >= end) {
                plucks.removeAt(i)
                continue
            }
            var s = 0f
            for (h in p.increments.indices) {
                val b = p.blooms[h]
                // Upper harmonics swell after the attack and sink back: the buzz of the bridge.
                val bloom = if (h >= 2 && p.t < b) 1f + 0.9f * lookup(table, p.t.toDouble() / b * TABLE_SIZE / 2) else 1f
                s += lookup(table, p.phases[h]) * p.envelopes[h] * bloom
                p.envelopes[h] *= p.decays[h]
                p.phases[h] += p.increments[h]
                if (p.phases[h] >= TABLE_SIZE) p.phases[h] -= TABLE_SIZE
            }
            var env = p.amp
            if (p.t < attack) env *= p.t / attack
            if (p.t > fadeFrom) env *= (end - p.t).toFloat() / rate
            sum += s * env
            p.t++
            i++
        }
        return sum
    }

    // endregion

    private fun wavetable(sound: DroneSound): FloatArray {
        val harmonics: List<Pair<Int, Double>> = when (sound) {
            DroneSound.SINE, DroneSound.TANPURA -> listOf(1 to 1.0)
            DroneSound.ORGAN -> listOf(1 to 1.0, 2 to 0.55, 3 to 0.3, 4 to 0.25, 6 to 0.1, 8 to 0.12)
            DroneSound.PAD -> (1..12).map { it to 1.0 / it.toDouble().pow(1.7) }
        }
        val table = FloatArray(TABLE_SIZE) { i ->
            harmonics.sumOf { (h, a) -> a * sin(2 * PI * h * i / TABLE_SIZE + h * 0.7 * (h - 1)) }.toFloat()
        }
        val peak = table.maxOf { kotlin.math.abs(it) }
        for (i in table.indices) table[i] /= peak
        return table
    }

    /** Untouched up to 0.8, then bent softly towards 1 instead of clipping. */
    private fun limit(x: Float): Float {
        val a = kotlin.math.abs(x)
        if (a <= 0.8f) return x
        val y = 0.8f + 0.2f * kotlin.math.tanh((a - 0.8f) / 0.2f)
        return if (x < 0) -y else y
    }

    private fun lookup(table: FloatArray, phase: Double): Float {
        val j = phase.toInt()
        val f = (phase - j).toFloat()
        val a = table[j and (TABLE_SIZE - 1)]
        val b = table[(j + 1) and (TABLE_SIZE - 1)]
        return a + (b - a) * f
    }

    companion object {
        private const val MAX_VOICES = 12
        private const val MAX_PLUCKS = 10
        private const val MAX_CHORD_VOICES = 28

        /** How long the last chord rings when the chords are switched off. */
        private const val RELEASE_SECONDS = 0.15
        private const val PLUCK_SECONDS = 6.0
        private const val HARMONICS = 14
        private const val TABLE_SIZE = 2048
        private const val KICK = 0
        private const val SNARE = 1
        private const val HAT = 2
        private const val CLICK = 3

        /** MIDI pitches of the drone: root, fifth and octave as switched on. */
        fun dronePitches(s: PracticeSettings): List<Int> {
            val root = 12 * (s.octave + 1) + s.root
            return listOfNotNull(root, (root + 7).takeIf { s.fifth }, (root + 12).takeIf { s.octaveUp })
        }

        /** The tanpura's four strings in the order they are plucked: Pa (or the octave), Sa, Sa, low Sa. */
        fun tanpuraStrings(s: PracticeSettings): List<Int> {
            val root = 12 * (s.octave + 1) + s.root
            return listOf(if (s.fifth) root - 5 else root + 12, root + 12, root + 12, root)
        }

        fun frequency(pitch: Int, tuning: Double): Double = tuning * 2.0.pow((pitch - 69) / 12.0)

        /** [pitch] [cents] off, for microtones. */
        fun frequency(pitch: Int, tuning: Double, cents: Int): Double = frequency(pitch, tuning) * 2.0.pow(cents / 1200.0)
    }
}

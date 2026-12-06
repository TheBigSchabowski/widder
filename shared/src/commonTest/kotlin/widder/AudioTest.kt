package widder

import kotlinx.serialization.json.Json
import widder.audio.Effects
import widder.audio.Pcm
import widder.audio.PitchTracker
import widder.audio.Synth
import widder.audio.TimeStretch
import widder.audio.Wav
import widder.core.AudioEdit
import widder.core.Deck
import widder.music.Chord
import widder.music.Midi
import widder.music.MidiAnalysis
import widder.music.MidiFile
import widder.music.Note
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AudioTest {
    private fun sine(seconds: Double, amp: Float = 0.5f, rate: Int = 44100) =
        Pcm(rate, listOf(FloatArray((seconds * rate).toInt()) { (amp * sin(2 * PI * 440 * it / rate)).toFloat() }))

    @Test
    fun wavRoundTrip() {
        val pcm = sine(0.1)
        val back = Wav.read(Wav.write(pcm))
        assertEquals(pcm.sampleRate, back.sampleRate)
        assertEquals(pcm.frames, back.frames)
        for (i in 0 until pcm.frames step 97) assertTrue(abs(pcm.channels[0][i] - back.channels[0][i]) < 1e-3f)
    }

    @Test
    fun trimGainAndNormalize() {
        val pcm = sine(2.0)
        val trimmed = Effects.render(pcm, AudioEdit(trimStart = 0.5, trimEnd = 1.0))
        assertEquals(pcm.sampleRate / 2, trimmed.frames)

        val quieter = Effects.render(pcm, AudioEdit(gainDb = -6.0))
        assertTrue(abs(quieter.peak() - 0.25f) < 0.01f, "peak ${quieter.peak()}")

        val normalized = Effects.render(pcm, AudioEdit(normalize = true))
        assertTrue(normalized.peak() in 0.85f..0.95f, "peak ${normalized.peak()}")
    }

    @Test
    fun reverbAddsATailAndStereo() {
        val pcm = sine(0.5)
        val wet = Effects.render(pcm, AudioEdit(reverbMix = 0.5, reverbSize = 0.8))
        assertEquals(2, wet.channels.size)
        assertTrue(wet.frames > pcm.frames + pcm.sampleRate)
        // The room still rings after the source has stopped.
        assertTrue(wet.peak(pcm.frames + 2000, pcm.frames + 8000) > 0.001f)
    }

    @Test
    fun fadesStartAndEndSilent() {
        val out = Effects.render(sine(1.0), AudioEdit(fadeIn = 0.2, fadeOut = 0.2))
        assertTrue(out.peak(0, 100) < 0.01f)
        assertTrue(out.peak(out.frames - 100, out.frames) < 0.01f)
    }

    @Test
    fun midiRoundTripAndChordAnalysis() {
        val chords = listOf("A", "D", "G", "F").map { Chord.parse(it)!! }
        val bytes = Midi.write(MidiAnalysis.progression(chords))
        val midi = Midi.parse(bytes)
        assertEquals(16, midi.notes.size)
        assertEquals(listOf("A", "D", "G", "F"), MidiAnalysis.chords(midi).map { it.name() })
    }

    @Test
    fun minorProgressionFromMidi() {
        val chords = listOf("Fm", "Gm", "Cm7").map { Chord.parse(it)!! }
        val midi = Midi.parse(Midi.write(MidiAnalysis.progression(chords, 1.0), bpm = 90))
        assertEquals(listOf("Fm", "Gm", "Cm7"), MidiAnalysis.chords(midi).map { it.name() })
        assertTrue(abs(midi.duration - 2.95) < 0.05, "duration ${midi.duration}")
    }

    @Test
    fun gripsShowTheKeysOfEachChord() {
        val chords = listOf("Am", "F").map { Chord.parse(it)!! }
        val midi = Midi.parse(Midi.write(MidiAnalysis.progression(chords, 1.0)))
        val grips = MidiAnalysis.grips(midi)
        assertEquals(listOf("Am", "F"), grips.map { it.chord?.name() })
        assertEquals(listOf(45, 57, 60, 64), grips[0].pitches)
        assertEquals(listOf(41, 65, 69, 72), grips[1].pitches)
        // Trimmed to the second chord, only that one is left.
        assertEquals(listOf("F"), MidiAnalysis.grips(midi, from = 1.1).map { it.chord?.name() })
    }

    @Test
    fun brokenChordAndIntervalGrips() {
        val broken = listOf(57, 60, 64).mapIndexed { i, p -> Note(p, i * 0.3, 1.5, 90) }
        assertEquals(listOf(MidiAnalysis.Grip(listOf(57, 60, 64), Chord.parse("Am"))), MidiAnalysis.grips(MidiFile(broken)))
        val interval = MidiFile(MidiAnalysis.interval(52, 7, together = false))
        assertEquals(listOf(52, 59), MidiAnalysis.grips(interval).single().pitches)
    }

    @Test
    fun synthProducesSound() {
        val midi = Midi.parse(Midi.write(MidiAnalysis.progression(listOf(Chord.parse("C")!!), 0.5)))
        val pcm = Synth.render(midi)
        assertEquals(2, pcm.channels.size)
        assertTrue(pcm.peak() > 0.1f)
        assertTrue(pcm.duration > 0.5)
    }

    private fun centsOff(freq: Float, targetHz: Double = 440.0): Double =
        1200.0 * abs(log2(freq.toDouble() / targetHz))

    @Test
    fun midiSpeedChangesDurationWithoutChangingPitch() {
        val notes = listOf(Note(69, 0.0, 2.0, 100)) // A4 = 440 Hz
        val normal = Synth.render(notes, speed = 1.0)
        val fast = Synth.render(notes, speed = 2.0)

        assertTrue(fast.duration < normal.duration * 0.6, "fast=${fast.duration}, normal=${normal.duration}")
        val tracked = PitchTracker.track(fast.channels[0], fast.sampleRate).filter { !it.isNaN() }
        assertTrue(tracked.isNotEmpty(), "Expected detectable pitch in sped-up MIDI")
        val medianHz = tracked.sorted()[tracked.size / 2]
        assertTrue(centsOff(medianHz) < 15.0, "Pitch drifted to $medianHz Hz (${centsOff(medianHz)} cents)")
    }

    @Test
    fun audioTimeStretchChangesDurationWithoutChangingPitch() {
        val src = sine(2.0) // 440 Hz
        val unchanged = TimeStretch.stretch(src, 1.0)
        assertEquals(src.frames, unchanged.frames)

        val fast = TimeStretch.stretch(src, 2.0)
        assertTrue(abs(fast.duration - 1.0) < 0.05, "fast duration ${fast.duration}")
        val fastHz = PitchTracker.track(fast.channels[0], fast.sampleRate).filter { !it.isNaN() }
        assertTrue(fastHz.isNotEmpty())
        val fastMedian = fastHz.sorted()[fastHz.size / 2]
        assertTrue(centsOff(fastMedian) < 15.0, "2x pitch drifted to $fastMedian Hz")

        val slow = TimeStretch.stretch(src, 0.75)
        assertTrue(abs(slow.duration - 2.0 / 0.75) < 0.12, "slow duration ${slow.duration}")
        val slowHz = PitchTracker.track(slow.channels[0], slow.sampleRate).filter { !it.isNaN() }
        assertTrue(slowHz.isNotEmpty())
        val slowMedian = slowHz.sorted()[slowHz.size / 2]
        assertTrue(centsOff(slowMedian) < 15.0, "0.75x pitch drifted to $slowMedian Hz")
    }

    @Test
    fun deckPlaybackSpeedSerializationRoundTripAndDefault() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        val deck = Deck(id = "d1", name = "Astra Deck", playbackSpeed = 2.0f)
        val decoded = json.decodeFromString<Deck>(json.encodeToString(deck))
        assertEquals(2.0f, decoded.playbackSpeed)

        val legacy = json.decodeFromString<Deck>("""{"id":"d2","name":"Alt"}""")
        assertEquals(1.0f, legacy.playbackSpeed)
    }
}

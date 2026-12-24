package widder

import kotlinx.coroutines.Dispatchers
import widder.audio.ChordTrack
import widder.audio.Comping
import widder.audio.Loop
import widder.audio.PracticeEngine
import widder.audio.SilentAudio
import widder.audio.Strike
import widder.core.ChordRhythm
import widder.core.ChordSound
import widder.core.Meter
import widder.core.PracticeSettings
import widder.core.ProgressionSettings
import widder.core.Store
import widder.music.Chord
import widder.music.ChordColor
import widder.music.ChordStep
import widder.music.Key
import widder.music.Progression
import widder.music.Progressions
import widder.music.Quality
import widder.music.Voicing
import widder.music.chordName
import widder.music.scaleHint
import widder.music.toneNames
import widder.ui.AppViewModel
import widder.ui.KeyCommand
import widder.ui.Screen
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProgressionTest {
    private val rate = 44100

    private fun progression(name: String) = Progressions.all.first { it.name == name }

    private fun names(s: ProgressionSettings) = s.chords.map { it.name() }

    private fun viewModel(store: Store = Store(MemoryStore())) =
        AppViewModel(store, SilentAudio.system, live = false, main = Dispatchers.Unconfined, work = Dispatchers.Unconfined, random = Random(3))

    private fun PracticeEngine.run(seconds: Double, each: () -> Unit = {}): FloatArray {
        val frames = (seconds * rate).toInt()
        val out = FloatArray(frames)
        val left = FloatArray(256)
        val right = FloatArray(256)
        var done = 0
        while (done < frames) {
            val n = minOf(256, frames - done)
            render(left, right, n)
            left.copyInto(out, done, 0, n)
            done += n
            each()
        }
        return out
    }

    private fun engine(s: ProgressionSettings, bpm: Int = 120, meter: Meter = Meter.FOUR_FOUR) = PracticeEngine().apply {
        prepare(rate)
        settings = PracticeSettings(bpm = bpm, meter = meter, chords = s, drumVolume = 0f)
        chords = ChordTrack.of(s)
        chordsOn = true
    }

    @Test
    fun readsCharts() {
        fun read(text: String) = Progressions.parse(text)?.map { (c, bars) -> c.name() to bars }
        assertEquals(listOf("Am" to 1.0, "F" to 0.5, "G" to 0.5, "C" to 2.0), read("Am | F G | C | %"))
        assertEquals(listOf("Am" to 1.0, "F" to 1.0, "C" to 1.0, "G" to 1.0), read("Am F, C  G"))
        assertEquals(read("Am F C G"), read("Am-F-C-G"))
        assertEquals(listOf("Cm7" to 1.0, "F7" to 1.0), read("| C-7 | F7 |"))
        assertEquals(listOf("C" to 0.5, "G" to 0.25, "Am" to 0.25), read("C G Am |"))
        assertNull(read("Am | Quatsch"))
        assertNull(read("% | C"))
        assertNull(read("C D E F G | C"))
        assertNull(read(" "))
        // German names: H is B natural, B is B flat.
        assertEquals(listOf(11, 10), Progressions.parse("H7 | B", german = true)!!.map { it.first.root })
    }

    @Test
    fun readyMadeOnesAreWhatTheyAreCalled() {
        assertEquals(Progressions.all.size, Progressions.all.map { it.name }.toSet().size)
        for (p in Progressions.groups.first { it.label == "Blues" }.all) assertEquals(if (p.name == "8 Takte") 8.0 else 12.0, p.bars, p.name)
        assertEquals(listOf("A", "E", "F#m", "D"), ProgressionSettings(tonic = 9).chords.map { it.name(widder.music.Notation(spelling = widder.music.Spelling.SHARPS)) })
        assertEquals(listOf("Dm", "Bb", "F", "C"), names(ProgressionSettings(tonic = 2, progression = progression("Moll-Pop"))))
        assertEquals(listOf("Am", "Am/G", "F", "E"), names(ProgressionSettings(tonic = 9, progression = progression("Fallender Bass"))))
        // Every chart reads back as the same progression, in every key.
        for (p in Progressions.all) for (tonic in 0 until 12) {
            val read = assertNotNull(Progressions.parse(p.chart(tonic)), p.name)
            assertEquals(p.steps, read.map { (c, bars) -> ChordStep.of(c, tonic, bars) }, "${p.name}: ${p.chart(tonic)}")
        }
    }

    @Test
    fun findsTheKeyOfTypedChords() {
        assertEquals(9 to true, Progressions.fromText("Am F C G", "")!!.let { it.first to it.second.minor })
        assertEquals(0 to false, Progressions.fromText("C G Am F", "")!!.let { it.first to it.second.minor })
        assertEquals(4 to true, Progressions.fromText("Em | C | G", "")!!.let { it.first to it.second.minor })
        // Not every progression starts at home.
        assertEquals(0 to false, Progressions.fromText("Dm7 | G7 | Cmaj7", "")!!.let { it.first to it.second.minor })
        assertEquals(2 to false, Progressions.fromText("Em7 A7 | Dmaj7", "")!!.let { it.first to it.second.minor })
        assertEquals(9 to true, Progressions.fromText("Am | G | F | E", "")!!.let { it.first to it.second.minor })
        assertEquals(7 to false, Progressions.fromText("G | D | Em | C", "")!!.let { it.first to it.second.minor })
    }

    @Test
    fun colourTakesItsSeventhsFromTheKey() {
        val pop = ProgressionSettings(tonic = 0)
        assertEquals(listOf("Cmaj7", "G7", "Am7", "Fmaj7"), names(pop.copy(color = ChordColor.SEVENTHS)))
        assertEquals(listOf("Cmaj9", "G9", "Am9", "Fmaj9"), names(pop.copy(color = ChordColor.NINTHS)))
        assertEquals(listOf("C5", "G5", "A5", "F5"), names(pop.copy(color = ChordColor.POWER)))
        assertEquals(listOf("Dm", "G", "C"), names(ProgressionSettings(tonic = 0, progression = progression("ii–V–I"), color = ChordColor.TRIADS)))
        // iii has no ninth in the key; the major V of a minor key is a dominant.
        assertEquals("Em7", names(ProgressionSettings(tonic = 0, progression = progression("Kanon"), color = ChordColor.NINTHS))[3])
        assertEquals("E7", names(ProgressionSettings(tonic = 9, progression = progression("Andalusisch"), color = ChordColor.SEVENTHS)).last())
        // A blues stays a blues.
        assertEquals("C7", names(ProgressionSettings(tonic = 0, progression = progression("12 Takte"), color = ChordColor.SEVENTHS)).first())
    }

    @Test
    fun voicesMoveLittle() {
        for (p in Progressions.all) for (tonic in 0 until 12) for (color in ChordColor.entries) {
            val s = ProgressionSettings(tonic = tonic, progression = p, color = color)
            val voicings = Voicing.lead(s.chords)
            for ((chord, notes) in s.chords zip voicings) {
                assertTrue(notes.isNotEmpty() && notes.all { it in 52..76 }, "$chord $notes")
                assertTrue(notes.all { it % 12 in chord.pitchClasses }, "$chord $notes")
                assertTrue(Voicing.bass(chord) in 40..51)
            }
            for ((a, b) in voicings.zipWithNext()) for (note in b) assertTrue(a.minOf { abs(it - note) } <= 7, "${p.name} $tonic $color: $a -> $b")
        }
        // C to Am: two notes stay.
        val (c, am) = Voicing.lead(listOf(Chord(0, Quality.MAJOR), Chord(9, Quality.MINOR)))
        assertEquals(2, c.intersect(am.toSet()).size)
    }

    @Test
    fun chordsChangeOnTheBarLine() {
        // 120 BPM, 4/4: a bar is two seconds.
        val s = ProgressionSettings(tonic = 0, progression = Progression("", Progressions.parse("C | F G | Am")!!.map { (c, b) -> ChordStep.of(c, 0, b) }))
        val engine = engine(s)
        val heard = mutableListOf<Pair<Int, Int>>()
        var frames = 0
        engine.run(8.1) {
            frames += 256
            if (heard.lastOrNull()?.second != engine.chord) heard += frames to engine.chord
        }
        assertEquals(listOf(0, 1, 2, 3, 0, 1), heard.map { it.second })
        for ((frame, seconds) in heard.map { it.first } zip listOf(0.0, 2.0, 3.0, 4.0, 6.0, 8.0)) assertTrue(frame - seconds * rate in 0.0..1000.0, "$frame for $seconds")
    }

    @Test
    fun rhythmsStrikeWhenTheySay() {
        fun struck(rhythm: ChordRhythm, meter: Meter = Meter.FOUR_FOUR) =
            (0 until Comping.slotsPerBar(meter)).filter { Comping.strike(rhythm, it, meter) == Strike.CHORD }
        assertEquals(emptyList(), struck(ChordRhythm.HELD))
        assertEquals(listOf(0), struck(ChordRhythm.BARS))
        assertEquals(listOf(0, 2, 4, 6), struck(ChordRhythm.BEATS))
        assertEquals(listOf(0, 2, 4), struck(ChordRhythm.BEATS, Meter.THREE_FOUR))
        assertEquals(listOf(0, 3), struck(ChordRhythm.BEATS, Meter.SIX_EIGHT))
        assertEquals((0..7).toList(), struck(ChordRhythm.EIGHTHS))
        assertEquals(listOf(0, 3), struck(ChordRhythm.OFFBEAT))
        // The second eighth of the first beat: half way, or on the third triplet of a shuffle.
        assertEquals(listOf(0, 1, 1), listOf(0.12, 0.13, 0.2).map { Comping.slot(it, Meter.FOUR_FOUR, triplets = false) })
        assertEquals(listOf(0, 0, 1), listOf(0.12, 0.16, 0.17).map { Comping.slot(it, Meter.FOUR_FOUR, triplets = true) })
        assertEquals(listOf(0, 1, 2, 3, 2, 1, 0, 1), (0..7).map { Comping.picked(it, 4) })
    }

    @Test
    fun everySoundSoundsAndStops() {
        for (sound in ChordSound.entries) for (rhythm in ChordRhythm.entries) for (meter in Meter.entries) {
            val engine = engine(ProgressionSettings(sound = sound, rhythm = rhythm, volume = 1f, color = ChordColor.NINTHS), meter = meter)
            val out = engine.run(2.5)
            val peak = out.maxOf { abs(it) }
            assertTrue(peak in 0.08f..1f, "$sound $rhythm $meter: $peak")
            engine.chordsOn = false
            engine.run(0.5)
            assertEquals(-1, engine.chord)
            assertTrue(engine.run(0.2).all { abs(it) < 1e-4f }, "$sound rings on")
        }
    }

    @Test
    fun guitarAndPianoAreInTune() {
        for (sound in listOf(ChordSound.GUITAR, ChordSound.PIANO)) for (root in listOf(0, 4, 9)) {
            // Only the bass is left to measure: E2 to D#3.
            val s = ProgressionSettings(tonic = root, progression = progression("Nur ein Akkord"), sound = sound)
            val pitch = Voicing.bass(s.chords[0])
            val engine = PracticeEngine().apply {
                prepare(rate)
                settings = PracticeSettings(chords = s.copy(volume = 1f))
                chords = ChordTrack(listOf(0.0), 4.0, listOf(listOf(pitch)), emptyList())
                chordsOn = true
            }
            val out = engine.run(1.5)
            val expected = rate / PracticeEngine.frequency(pitch, 440.0)
            // The period that fits best over ten of them.
            val best = ((expected * 9.7).toInt()..(expected * 10.3).toInt()).maxBy { lag -> (22050 until 22050 + 8000).sumOf { (out[it] * out[it + lag]).toDouble() } } / 10.0
            val cents = 1200 * kotlin.math.ln(best / expected) / kotlin.math.ln(2.0)
            assertTrue(abs(cents) < 4, "$sound $pitch is $cents cents off")
        }
    }

    @Test
    fun joinsTheDrumsAndKeepsItsPlaceBesideALoop() {
        val s = ProgressionSettings(tonic = 0, progression = progression("Vier Akkorde"))
        val engine = engine(s)
        engine.chordsOn = false
        engine.drumsOn = true
        engine.run(5.0)
        // Switched on in the drums' third bar: at once, from the first chord.
        engine.chordsOn = true
        engine.run(0.1)
        assertEquals(0, engine.chord)
        engine.run(1.5)
        assertEquals(1, engine.chord)
        // Another key goes on where it was.
        engine.chords = ChordTrack.of(s.copy(tonic = 5))
        engine.run(0.1)
        assertEquals(1, engine.chord)

        // A loop recorded from the second chord on: after a stop both start there again.
        val origin = engine.clock.bar.toLong()
        engine.loop = Loop(FloatArray(rate * 8), rate, 4, origin)
        engine.loopOn = true
        engine.run(0.1)
        engine.chordsOn = false
        engine.drumsOn = false
        engine.loopOn = false
        engine.run(0.5)
        engine.prepare(rate)
        engine.loopOn = true
        engine.chordsOn = true
        engine.run(0.1)
        assertEquals(1, engine.chord)
        assertEquals(origin, engine.clock.bar.toLong())
    }

    @Test
    fun randomOnesStayPlayable() {
        val seen = mutableSetOf<List<ChordStep>>()
        for (seed in 0 until 200) for (key in listOf(Key(0, false), Key(9, true))) {
            val p = Progressions.random(key, Random(seed))
            assertEquals(4.0, p.bars)
            assertEquals(0, p.steps.first().offset)
            assertNotEquals(0, p.steps.last().offset)
            for ((a, b) in p.steps.zipWithNext()) assertNotEquals(a, b)
            seen += p.steps
        }
        assertTrue(seen.size > 30, "${seen.size}")
    }

    @Test
    fun randomOnesFillTheChosenBars() {
        for (seed in 0 until 60) for (key in listOf(Key(0, false), Key(9, true))) for (bars in Progressions.RANDOM_BARS) for (each in ChordStep.LENGTHS) {
            val p = Progressions.random(key, Random(seed), bars, each)
            assertEquals(maxOf(bars.toDouble(), 2 * each), p.bars)
            assertEquals(each, p.stepLength)
            assertEquals(0, p.steps.first().offset)
            assertNotEquals(0, p.steps.last().offset)
            assertTrue(p.steps.size <= widder.ui.MAX_STEPS)
        }
    }

    @Test
    fun chartsReadBackAsTheyWereWritten() {
        for (p in Progressions.all) for (factor in listOf(0.5, 1.0, 2.0, 4.0)) {
            val q = p.stretched(factor) ?: continue
            assertEquals(q.steps.map { it.chord(0) to it.bars }, Progressions.parse(q.chart(0)), "${p.name} x$factor: ${q.chart(0)}")
        }
        // A whole bar that starts in the middle of one.
        val c = ChordStep(0, Quality.MAJOR, 0.5)
        val shifted = Progression("", listOf(c, ChordStep(5, Quality.MAJOR), c, ChordStep(7, Quality.MAJOR, 0.25), ChordStep(9, Quality.MINOR, 1.5), c.copy(bars = 0.25)))
        assertEquals("C F | % C | G Am % % | % % C", shifted.chart(0))
        assertEquals(shifted.steps.map { it.chord(0) to it.bars }, Progressions.parse(shifted.chart(0)))
    }

    @Test
    fun lengthMenus() {
        val vm = viewModel(Store(MemoryStore()))
        vm.open(Screen.Practice)
        val chords = { vm.practice.chords }
        // Four bars, a bar each, until something else is chosen.
        vm.randomProgression()
        assertEquals(4.0 to 1.0, chords().progression.bars to chords().progression.stepLength)
        vm.setRandomBars(8)
        assertEquals(8.0, chords().progression.bars)
        // Half bars apply at once and stay for the next random one.
        vm.stretchSteps(0.5)
        assertEquals(4.0 to 0.5, chords().progression.bars to chords().progression.stepLength)
        vm.randomProgression()
        assertEquals(8.0 to 16, chords().progression.bars to chords().progression.steps.size)
        // A blues keeps its form and its name.
        val blues = progression("12 Takte")
        vm.chooseProgression(blues)
        assertNull(blues.stepLength)
        vm.stretchSteps(0.5)
        assertEquals(6.0, chords().progression.bars)
        assertTrue(blues.sameChords(chords().progression))
        vm.stretchSteps(2.0)
        assertEquals(blues, chords().progression)
        // The user's own unsaved one is not thrown away.
        assertTrue(vm.typeProgression("Em | C | G"))
        val own = chords().progression
        vm.setRandomBars(16)
        assertEquals(own, chords().progression)
        assertEquals(16, chords().randomBars)
    }

    @Test
    fun namesAScaleOnlyWhereOneFits() {
        assertEquals("A-Dur-Pentatonik", progression("Vier Akkorde").scaleHint(9))
        assertEquals("A-Moll-Pentatonik", progression("Andalusisch").scaleHint(9))
        assertEquals("E-Moll-Pentatonik (Blues)", progression("12 Takte").scaleHint(4))
        assertEquals("D-Dorisch", progression("Dorisch").scaleHint(2))
        assertNull(progression("Moll-Subdominante").scaleHint(0))
    }

    @Test
    fun spellsChordsAndTonesByTheKey() {
        assertEquals("G#dim", Key(9, true).chordName(Chord(8, Quality.DIM)))
        assertEquals("Bb", Key(2, false).chordName(Chord(10, Quality.MAJOR)))
        assertEquals("C#m", Key(9, false).chordName(Chord(1, Quality.MINOR)))
        assertEquals(listOf("E", "G#", "B", "D"), Key(9, true).toneNames(Chord(4, Quality.DOM7)))
        assertEquals(listOf("F", "Ab", "C"), Key(0, false).toneNames(Chord(5, Quality.MINOR)))
        assertEquals(listOf("E", "Gis", "H"), Key(9, true).toneNames(Chord(4, Quality.MAJOR), widder.music.Notation(german = true)))
        assertEquals(listOf("Es", "G", "B"), Key(0, true).toneNames(Chord(3, Quality.MAJOR), widder.music.Notation(german = true)))
        // The names always mean the notes that sound.
        for (tonic in 0 until 12) for (minor in listOf(false, true)) for (step in Progressions.diatonic(Key(tonic, minor)) + Progressions.colourful(Key(tonic, minor))) {
            val chord = step.chord(tonic)
            assertEquals(chord.pitchClasses, Key(tonic, minor).toneNames(chord).map { Chord.parse(it)!!.root }.toSet(), "$chord")
        }
    }

    @Test
    fun buildingAndKeepingAProgression() {
        val store = Store(MemoryStore())
        val vm = viewModel(store)
        vm.open(Screen.Practice)
        assertFalse(vm.typeProgression("Am | Hallo"))
        assertTrue(vm.typeProgression("Em | C | G"))
        assertEquals(4, vm.practice.chords.tonic)
        // Append D, then turn the C into an Am and give it two bars.
        vm.placeChord(ChordStep(10, Quality.MAJOR))
        vm.pickStep(1)
        vm.placeChord(ChordStep(5, Quality.MINOR))
        vm.setStepLength(2.0)
        assertEquals("Em | Am | % | G | D", vm.practice.chords.progression.chart(4))
        vm.moveStep(1)
        assertEquals("Em | G | Am | % | D", vm.practice.chords.progression.chart(4))
        vm.removeStep()
        assertEquals("Em | G | D", vm.practice.chords.progression.chart(4))
        vm.saveProgression("Meins")
        vm.chooseProgression(progression("50er"))
        vm.back()

        val again = viewModel(store)
        assertEquals("Meins", again.practice.chords.custom.single().name)
        assertEquals("50er", again.practice.chords.progression.name)
        again.deleteProgression(again.practice.chords.custom.single())
        assertTrue(again.practice.chords.custom.isEmpty())
    }

    @Test
    fun theKeyAndTheStopButtonSwitchTheChords() {
        val vm = viewModel()
        vm.open(Screen.Practice)
        assertTrue(vm.onKey(KeyCommand.CHORDS))
        assertTrue(vm.chordsOn && vm.practiceEngine.chordsOn)
        vm.clearSteps()
        assertFalse(vm.chordsOn)
        vm.toggleChords()
        assertFalse(vm.chordsOn, "nothing to play")
        vm.randomProgression()
        vm.toggleChords()
        assertTrue(vm.chordsOn)
        vm.stopPracticeSound()
        assertFalse(vm.chordsOn || vm.practiceEngine.chordsOn)
        vm.toggleChords()
        vm.back()
        assertFalse(vm.chordsOn)
    }
}

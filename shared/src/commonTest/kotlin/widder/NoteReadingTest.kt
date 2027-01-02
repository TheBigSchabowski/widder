package widder

import kotlinx.coroutines.Dispatchers
import widder.audio.SilentAudio
import widder.core.FileStore
import widder.core.LessonKind
import widder.core.NoteCourse
import widder.core.NoteExercise
import widder.core.NoteExercises
import widder.core.NoteInstrument
import widder.core.NoteItems
import widder.core.NoteProgress
import widder.core.RhythmCheck
import widder.core.Store
import widder.music.Clef
import widder.music.KeySignature
import widder.music.Notation
import widder.music.Quality
import widder.music.Score
import widder.music.StaffChord
import widder.music.StaffNote
import widder.ui.AppViewModel
import widder.ui.GUITAR_STRINGS
import widder.ui.HIGHEST_PLACE
import widder.ui.LOWEST_PLACE
import widder.ui.KeyCommand
import widder.ui.NoteSession
import widder.ui.Screen
import widder.ui.fretsFor
import widder.ui.score
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NoteReadingTest {
    private class Files : FileStore {
        val files = mutableMapOf<String, ByteArray>()
        override val location = "memory"
        override fun read(name: String) = files[name]?.decodeToString()
        override fun write(name: String, text: String) { files[name] = text.encodeToByteArray() }
        override fun readBytes(name: String) = files[name]
        override fun writeBytes(name: String, bytes: ByteArray) { files[name] = bytes }
        override fun delete(name: String) { files.remove(name) }
        override fun exists(name: String) = name in files
    }

    private fun model(files: Files = Files(), seed: Int = 1) =
        AppViewModel(Store(files), SilentAudio.system, live = false, main = Dispatchers.Unconfined, work = Dispatchers.Unconfined, random = Random(seed))

    private fun n(name: String) = StaffNote.parse(name)
    private val german = Notation(german = true)

    // region notation

    @Test
    fun notesHaveTheirPitchNameAndPlace() {
        assertEquals(60, n("C4").pitch)
        assertEquals(66, n("F#4").pitch)
        assertEquals(n("F#4").pitch, n("Gb4").pitch)
        assertEquals(58, n("Bb3").pitch)
        assertEquals("H", n("B4").name(german))
        assertEquals("B", n("Bb4").name(german))
        assertEquals("Fis", n("F#4").name(german))
        assertEquals("Es", n("Eb4").name(german))
        assertEquals("As", n("Ab4").name(german))
        assertEquals("Des", n("Db4").name(german))
        assertEquals("F#4", n("F#4").toString())
        // E G B D F on the lines, F A C E in the spaces.
        assertEquals(listOf(0, 2, 4, 6, 8), listOf("E4", "G4", "B4", "D5", "F5").map { Clef.TREBLE.position(n(it)) })
        assertEquals(listOf(1, 3, 5, 7), listOf("F4", "A4", "C5", "E5").map { Clef.TREBLE.position(n(it)) })
        assertEquals(listOf(0, 2, 4, 6, 8), listOf("G2", "B2", "D3", "F3", "A3").map { Clef.BASS.position(n(it)) })
        assertEquals("auf der 1. Hilfslinie unter dem System", Clef.TREBLE.describe(n("C4")))
        assertEquals("direkt unter der untersten Linie", Clef.TREBLE.describe(n("D4")))
        assertEquals("unter der 3. Hilfslinie unter dem System", Clef.TREBLE.describe(n("E3")))
        assertEquals("auf der 1. Hilfslinie über dem System", Clef.TREBLE.describe(n("A5")))
    }

    @Test
    fun keySignaturesPutTheirSignsOnTheRightNotes() {
        for (clef in Clef.entries) for (fifths in -7..7) {
            assertEquals(KeySignature.letters(fifths), KeySignature.positions(fifths, clef).map { clef.noteAt(it).letter }, "$clef $fifths")
        }
        assertEquals("D-Dur", KeySignature.major(2).name())
        assertEquals("Eb-Dur", KeySignature.major(-3).name())
        assertEquals("Ab-Dur", KeySignature.major(-4).name())
        assertEquals(1, KeySignature.alter(2, 0))
        assertEquals(0, KeySignature.alter(2, 4))
        assertEquals(-1, KeySignature.alter(-1, 6))
    }

    @Test
    fun chordsAreSpelledInThirdsAndSoundRight() {
        assertEquals("[D4, F#4, A4]", StaffChord(n("D4"), Quality.MAJOR).notes.toString())
        assertEquals("[C4, Eb4, G4]", StaffChord(n("C4"), Quality.MINOR).notes.toString())
        assertEquals("[Bb4, D5, F5]", StaffChord(n("Bb4"), Quality.MAJOR).notes.toString())
        assertEquals("[E4, G4, C5]", StaffChord(n("C4"), Quality.MAJOR, 1).notes.toString())
        assertEquals("C/G", StaffChord(n("C4"), Quality.MAJOR, 2).name(Notation()))
        assertEquals("Dm7", StaffChord(n("D4"), Quality.MINOR7).name(Notation()))
        for (item in NoteCourse(Notation()).units.flatMap { it.items }.distinct()) {
            val chord = NoteItems.chordOf(item) ?: continue
            assertEquals(chord.chord.pitchClasses, chord.notes.map { it.pitch % 12 }.toSet(), item)
        }
    }

    // endregion

    // region course

    @Test
    fun songsFillTheirBars() {
        val songs = listOf(
            NoteCourse.HAENSCHEN, NoteCourse.ENTCHEN, NoteCourse.TWINKLE, NoteCourse.STILLE_NACHT, NoteCourse.ODE, NoteCourse.ODE_D,
            NoteCourse.JAKOB, NoteCourse.RIFF, NoteCourse.GREENSLEEVES, NoteCourse.WALKING,
        )
        songs.forEachIndexed { i, song ->
            val meter = song.meter!!.toDouble()
            val perBar = song.events.zip(song.bars).groupBy({ it.second }, { it.first.beats }).mapValues { it.value.sum() }
            perBar.entries.forEach { (bar, beats) ->
                val expected = if (bar == 0 && song.pickup > 0) song.pickup else meter
                // The last bar of a piece with an upbeat is short by the upbeat.
                if (bar == perBar.keys.max() && song.pickup > 0) assertTrue(beats <= meter, "song $i bar $bar") else assertEquals(expected, beats, 1e-6, "song $i bar $bar")
            }
        }
    }

    /** Every lesson, many times over, in both notations and for both instruments: each task can be solved and has one answer only. */
    @Test
    fun everyExerciseIsSound() {
        for (notation in listOf(Notation(), german)) for (guitar in listOf(false, true)) for (seed in 1..12) {
            val random = Random(seed)
            val course = NoteCourse(notation)
            for (lesson in course.lessons) {
                val list = lesson.build(NoteExercises(notation, random, guitar), random)
                val at = "${lesson.id} seed $seed"
                assertTrue(list.count { it !is NoteExercise.Info } >= if (lesson.kind == LessonKind.SONG) 2 else 6, at)
                for (e in list) when (e) {
                    is NoteExercise.Pick -> {
                        assertTrue(e.options.size >= 2, "$at $e")
                        assertTrue(e.right in e.options.indices, "$at $e")
                        assertEquals(e.options.size, e.options.distinct().size, "$at $e")
                        assertTrue(e.ear.not() || e.sound != null, "$at $e")
                        e.items.singleOrNull()?.let { item ->
                            // The options must not name or show the same thing twice.
                            NoteItems.noteOf(item)?.let { note -> if (e.score != null) assertEquals(note.name(notation), e.options[e.right].text, at) }
                            NoteItems.chordOf(item)?.let { chord -> if (e.score != null) assertEquals(chord.name(notation), e.options[e.right].text, at) }
                        }
                        val again = e.again(random) as NoteExercise.Pick
                        assertEquals(e.options[e.right], again.options[again.right])
                    }
                    is NoteExercise.Play -> {
                        val pitches = e.score.events.flatMap { it.notes }.map { it.pitch }
                        assertTrue(pitches.isNotEmpty(), at)
                        if (guitar && e.score.clef == Clef.TREBLE) for (p in pitches) {
                            assertTrue(GUITAR_STRINGS.any { p - it in 0..fretsFor(pitches) }, "$at: $p is not on the neck")
                        }
                    }
                    is NoteExercise.Place -> assertTrue(e.targets.all { it.alter == 0 && e.clef.position(it) in LOWEST_PLACE..HIGHEST_PLACE }, "$at $e")
                    is NoteExercise.Pairs -> {
                        assertEquals(e.pairs.size, e.pairs.map { it.third }.distinct().size, "$at $e")
                        assertEquals(e.pairs.indices.toSet(), e.order.toSet())
                    }
                    is NoteExercise.Tap -> assertEquals(0.0, e.score.beats % e.score.meter!!, 1e-6, at)
                    is NoteExercise.Info -> if (e.labels.isNotEmpty()) assertEquals(e.score!!.events.size, e.labels.size, at)
                }
            }
        }
    }

    @Test
    fun lessonsOpenOneByOneAndATestSettlesItsUnit() {
        val course = NoteCourse(Notation())
        assertEquals(course.lessons.size, course.lessons.map { it.id }.distinct().size)
        var p = NoteProgress()
        assertEquals("1.1", course.next(p)!!.id)
        assertTrue(course.isOpen("1.1", p))
        assertFalse(course.isOpen("1.2", p))
        assertTrue(course.isOpen("1.5", p), "the unit's test is always open")
        assertFalse(course.isOpen("2.6", p))
        p = course.finish("1.1", 3, p)
        assertEquals("1.2", course.next(p)!!.id)
        p = course.finish("1.5", 2, p)
        assertEquals("2.1", course.next(p)!!.id)
        assertEquals(3, p.stars["1.1"])
        assertEquals(1, p.stars["1.3"])
        assertEquals(2, p.stars["1.5"])
        assertEquals(2, course.finish("1.5", 1, p).stars["1.5"], "a worse go does not cost stars")
    }

    // endregion

    // region rhythm

    @Test
    fun tapsAreForgivenALagButNotAWrongRhythm() {
        val score = Score.parse("B4 B4*.5 B4*.5 B4*2")
        val at = RhythmCheck.onsets(score, 60.0)
        assertEquals(listOf(0.0, 1.0, 1.5, 2.0), at)
        assertTrue(RhythmCheck.check(score, 60.0, at).right)
        assertTrue(RhythmCheck.check(score, 60.0, at.map { it + 0.13 }).hits.all { it }, "a slow sound card")
        assertFalse(RhythmCheck.check(score, 60.0, listOf(0.0, 1.0, 2.0, 3.0)).right)
        assertFalse(RhythmCheck.check(score, 60.0, emptyList()).right)
        assertFalse(RhythmCheck.check(score, 60.0, (0..12).map { it * 0.25 }).right, "drumming all over it")
        assertEquals(3, RhythmCheck.onsets(Score.parse("B4 r B4 B4"), 60.0).size)
    }

    // endregion

    // region a lesson played through

    private fun solve(vm: AppViewModel, s: NoteSession, right: Boolean = true) {
        val t = vm.notes
        when (val e = s.exercise) {
            is NoteExercise.Info -> Unit
            is NoteExercise.Pick -> t.pick(if (right) e.right else e.options.indices.first { it != e.right })
            is NoteExercise.Play -> if (right) e.score.events.forEach { ev -> ev.notes.forEach { t.press(it.pitch) } } else t.skip()
            is NoteExercise.Place -> {
                e.targets.forEach { t.place(it.step + if (right) 0 else 1) }
                t.checkPlaced()
            }
            is NoteExercise.Pairs -> if (right) e.pairs.indices.forEach { t.pairLeft(it); t.pairRight(it) } else t.skip()
            is NoteExercise.Tap -> {
                t.startTapping()
                if (right) RhythmCheck.onsets(e.score, e.bpm).forEach { t.tap(it) }
                t.finishTapping()
            }
        }
    }

    @Test
    fun everyLessonCanBePlayedToTheEnd() {
        val files = Files()
        val vm = model(files)
        vm.open(Screen.Notes)
        for (lesson in vm.notes.course.lessons) {
            assertTrue(vm.notes.course.isOpen(lesson.id, vm.notes.state), lesson.id)
            vm.notes.start(lesson)
            val s = vm.notes.session!!
            var guard = 0
            while (!s.done) {
                assertTrue(guard++ < 60, "${lesson.id} does not end")
                solve(vm, s)
                assertTrue(s.exercise is NoteExercise.Info || s.verdict?.right == true, "${lesson.id}: ${s.exercise} ${s.verdict}")
                vm.notes.next()
            }
            assertEquals(3, s.stars, lesson.id)
            vm.back()
            assertEquals(Screen.Notes, vm.screen)
            assertNull(vm.notes.session)
        }
        assertNull(vm.notes.course.next(vm.notes.state))
        assertTrue(vm.progress.totalXp > 0)
        // It is all still there after a restart.
        val again = model(files)
        assertEquals(vm.notes.state, again.notes.state)
        assertTrue(again.notes.state.items.keys.containsAll(listOf("n:T:C4", "n:B:G2", "c:C4:MAJOR:1", "k:2", "i:5")))
        again.notes.startReview()
        assertEquals(Screen.NoteLesson, again.screen)
    }

    @Test
    fun mistakesComeBackAndCostStars() {
        val vm = model()
        vm.notes.start(vm.notes.course.lesson("1.2")!!)
        val s = vm.notes.session!!
        val size = s.queue.size
        while (s.exercise is NoteExercise.Info) vm.notes.next()
        val item = s.exercise.items.single()
        solve(vm, s, right = false)
        assertEquals(false, s.verdict?.right)
        assertEquals(size + 1, s.queue.size)
        assertEquals(0, s.solved)
        vm.notes.next()
        while (!s.done) { solve(vm, s); vm.notes.next() }
        assertEquals(s.total, s.solved)
        assertEquals(2, s.stars)
        assertEquals(false, s.results[item])
        assertTrue(vm.notes.state.items.getValue(item).due < vm.notes.state.items.values.maxOf { it.due }, "what went wrong is due first")
    }

    @Test
    fun aTestAllowsThreeMistakes() {
        for (mistakes in listOf(3, 4)) {
            val vm = model()
            vm.notes.start(vm.notes.course.lesson("1.5")!!)
            val s = vm.notes.session!!
            var i = 0
            while (!s.done) { solve(vm, s, right = i++ >= mistakes); vm.notes.next() }
            assertEquals(NoteCourse.TEST_SIZE, i, "nothing comes back in a test")
            assertEquals(mistakes == 3, s.stars > 0)
            assertEquals(if (mistakes == 3) 5 else 0, vm.notes.state.stars.size)
        }
    }

    @Test
    fun theWrongOctaveIsForgivenOnceAndAWrongKeyIsNot() {
        val vm = model()
        vm.notes.start(vm.notes.course.lesson("1.2")!!)
        val s = vm.notes.session!!
        s.index = s.queue.indexOfFirst { it is NoteExercise.Play && it.score.events.size == 1 }
        val pitch = (s.exercise as NoteExercise.Play).score.events[0].notes[0].pitch
        vm.notes.press(pitch + 12)
        assertNull(s.verdict)
        assertNotNull(s.hint)
        vm.notes.press(pitch + 1)
        assertEquals(false, s.verdict?.right)
        assertEquals(pitch + 1, s.wrongKey)
    }

    @Test
    fun lettersAndNumbersAnswerOnTheComputer() {
        val vm = model()
        vm.notes.start(vm.notes.course.lesson("1.2")!!)
        val s = vm.notes.session!!
        assertTrue(vm.onKey(KeyCommand.ENTER))
        while (!s.done) {
            when (val e = s.exercise) {
                is NoteExercise.Play -> e.score.events.forEach { vm.notes.type(it.notes[0].name()[0].lowercaseChar(), shift = false) }
                is NoteExercise.Pick -> vm.onKey(listOf(KeyCommand.ONE, KeyCommand.TWO, KeyCommand.THREE, KeyCommand.FOUR)[e.right])
                else -> solve(vm, s)
            }
            assertEquals(true, s.verdict?.right, "${s.exercise}")
            vm.onKey(KeyCommand.ENTER)
        }
        assertEquals(3, s.stars)
    }

    @Test
    fun theSprintCountsAndKeepsTheRecord() {
        val vm = model()
        vm.notes.startSprint()
        val s = vm.notes.sprint!!
        repeat(5) { vm.notes.sprintAnswer(NoteItems.noteOf(s.item)!!.letter) }
        vm.notes.sprintAnswer((NoteItems.noteOf(s.item)!!.letter + 1) % 7)
        assertEquals(4, s.score)
        vm.notes.endSprint()
        assertTrue(s.record)
        assertEquals(4, vm.notes.state.sprintBest)
        vm.notes.startSprint()
        vm.notes.endSprint()
        assertEquals(4, vm.notes.state.sprintBest)
        assertEquals(1, vm.stack.count { it == Screen.NoteSprint })
        vm.back()
        assertNull(vm.notes.sprint)
    }

    @Test
    fun guitarIsAskedOnTheNeckButNotInTheBassClef() {
        val vm = model()
        vm.updateSettings { it.copy(noteInstrument = NoteInstrument.GUITAR) }
        assertTrue(vm.notes.onGuitar(Clef.TREBLE))
        assertFalse(vm.notes.onGuitar(Clef.BASS))
        // Written E3 is the open low string, which sounds an octave lower (E2 = 40).
        assertEquals(n("E3").pitch, GUITAR_STRINGS.last())
        assertTrue(abs(GUITAR_STRINGS.last() - 12 - 40) == 0)
    }

    /** Ensures buildChord forwards its pool on guitar when falling back to naming chords with accidentals. */
    @Test
    fun guitarBuildChordFallbackUsesPoolForContrastingMinor() {
        val pool = listOf("c:D4:MAJOR:0", "c:D4:MINOR:0", "c:C4:MAJOR:0", "c:G4:MAJOR:0")
        val make = NoteExercises(Notation(), Random(1), guitar = true)
        val exercise = make.buildChord("c:D4:MAJOR:0", pool) as NoteExercise.Pick
        assertTrue(exercise.options.any { it.text == "D" }, "expected target D in options: ${exercise.options}")
        assertTrue(exercise.options.any { it.text == "Dm" }, "expected contrasting Dm from pool in options: ${exercise.options}")
    }

    // endregion
}

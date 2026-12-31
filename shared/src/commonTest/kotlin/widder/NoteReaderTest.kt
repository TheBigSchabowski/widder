package widder

import kotlinx.coroutines.Dispatchers
import widder.audio.SilentAudio
import widder.core.Climb
import widder.core.NoteInstrument
import widder.core.ReadingMode
import widder.core.ReadingPiece
import widder.core.Store
import widder.music.KeySignature
import widder.ui.AppViewModel
import widder.ui.GUITAR_STRINGS
import widder.ui.Reading
import widder.ui.ReadingPhase
import widder.ui.Screen
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NoteReaderTest {
    private fun model() = AppViewModel(Store(MemoryStore()), SilentAudio.system, live = false, main = Dispatchers.Unconfined, work = Dispatchers.Unconfined)
        .also { it.open(Screen.NoteReader) }

    private fun piece(id: String) = (ReadingPiece.exercises + ReadingPiece.songs).first { it.id == id }

    @Test
    fun pagesAreFullOfNotesOfTheirPiece() {
        val random = Random(4)
        for (p in ReadingPiece.exercises) repeat(20) {
            val page = p.page(random)
            assertEquals(ReadingPiece.PAGE_BARS * 4.0, page.beats)
            val notes = page.events.map { it.notes.single() }
            for (n in notes) {
                assertTrue(p.notes.any { it.step == n.step }, "$n in ${p.id}")
                assertEquals(KeySignature.alter(page.key, n.letter), n.alter)
                // On the neck, within twelve frets.
                assertTrue(GUITAR_STRINGS.any { n.pitch - it in 0..12 }, "$n in ${p.id}")
            }
            assertTrue(notes.zipWithNext().none { (a, b) -> a.letter == b.letter && a.step != b.step }, "octaves in a row in ${p.id}")
        }
        // Every note comes up, and what goes wrong comes more often.
        val first = piece("first")
        val all = List(20) { first.page(random) }.flatMap { page -> page.events.map { it.notes[0] } }
        assertEquals(first.notes.toSet(), all.toSet())
        val hard = first.notes[8]
        val more = List(20) { first.page(random, shaky = mapOf(hard to 3)) }.flatMap { page -> page.events.map { it.notes[0] } }
        assertTrue(more.count { it == hard } > all.count { it == hard } * 1.5)
    }

    @Test
    fun songsCanBePlayedOnTheGuitar() {
        for (s in ReadingPiece.songs) for (n in s.notes) assertTrue(GUITAR_STRINGS.any { n.pitch - it in 0..12 }, "$n in ${s.title}")
    }

    @Test
    fun rightNotesGoOnWrongOnesWait() {
        val vm = model()
        val reader = vm.notes.reader
        reader.start(piece("first"))
        val r = reader.reading!!
        reader.press(r.note!!.pitch)
        assertEquals(1 to 1, r.position to r.streak)
        val wanted = r.note!!
        reader.press(wanted.pitch + 1)
        assertEquals(1, r.position)
        assertEquals(wanted.pitch + 1, r.ghost?.pitch)
        assertTrue(r.hint!!.contains("tiefer"))
        reader.press(wanted.pitch)
        assertEquals(2, r.position)
        assertNull(r.ghost)
        assertEquals(listOf(2, 1, 0), listOf(r.played, r.clean, r.streak))
        vm.dispose()
    }

    @Test
    fun aWrongOctaveIsSaidOnceThenLetThrough() {
        val vm = model()
        val reader = vm.notes.reader
        reader.start(piece("first"))
        val r = reader.reading!!
        val low = r.note!!.pitch - 12
        reader.press(low)
        assertEquals(0, r.position)
        assertTrue(r.hint!!.contains("höher"))
        assertTrue(r.missed.isEmpty())
        reader.press(low)
        assertEquals(1 to 0, r.position to r.clean)
        vm.dispose()
    }

    @Test
    fun exercisesGoOnForeverSongsEnd() {
        val vm = model()
        val reader = vm.notes.reader
        reader.start(piece("open"))
        val r = reader.reading!!
        repeat(100) { reader.press(r.note!!.pitch) }
        assertEquals(3, r.page)
        assertFalse(r.done)
        reader.finish()
        assertTrue(r.done)
        assertEquals(100, vm.notes.state.readingBest["open"])
        assertEquals(200, vm.progress.totalXp)
        for (s in ReadingPiece.songs) {
            reader.start(s)
            val song = reader.reading!!
            while (!song.done) reader.press(assertNotNull(song.note).pitch)
            assertEquals(s.song!!.events.count { !it.isRest }, song.played)
        }
        vm.dispose()
    }

    @Test
    fun helpShowsThePlaceAndDoesNotCountAsRead() {
        val vm = model()
        val reader = vm.notes.reader
        reader.start(piece("thin"))
        val r = reader.reading!!
        reader.reveal()
        reader.press(r.note!!.pitch)
        assertEquals(1 to 0, r.played to r.clean)
        assertFalse(r.revealed)
        assertEquals(listOf("tiefe E-Saite leer", "D-Saite, 2. Bund", "hohe E-Saite, 3. Bund"), listOf("E3", "E4", "G5").map { reader.placeOf(widder.music.StaffNote.parse(it)) })
        vm.dispose()
    }

    @Test
    fun leavingKeepsWhatWasPlayedAndNothingBeforeIt() {
        val vm = model()
        vm.notes.reader.start(piece("open"))
        vm.back()
        assertEquals(0, vm.progress.totalXp)
        vm.open(Screen.NoteReader)
        vm.notes.reader.start(piece("open"))
        repeat(3) { vm.notes.reader.press(vm.notes.reader.reading!!.note!!.pitch) }
        vm.back()
        assertEquals(6, vm.progress.totalXp)
        assertNull(vm.notes.reader.reading)
        vm.dispose()
    }

    @Test
    fun aGuitarOutOfTuneIsTold() {
        val vm = model()
        vm.notes.reader.start(piece("open"))
        val r = vm.notes.reader.reading!!
        r.cents += listOf(-20, -24, -26, -22, 3, -25)
        assertTrue(abs(r.detuned!! + 22) <= 2)
        r.cents.clear()
        r.cents += List(9) { it - 4 }
        assertNull(r.detuned)
        vm.dispose()
    }

    private fun model(mode: ReadingMode) = model().also { vm -> vm.updateSettings { it.copy(readingMode = mode) } }

    private fun AppViewModel.playPart() {
        val r = notes.reader.reading!!
        val phase = r.phase
        val part = r.part
        while (!r.done && r.phase == phase && r.part == part) notes.reader.press(r.note!!.pitch)
    }

    @Test
    fun firstByEarThenFromThePage() {
        val vm = model(ReadingMode.BOTH)
        for (piece in ReadingPiece.songs + ReadingPiece.exercises) {
            vm.notes.reader.start(piece)
            val r = vm.notes.reader.reading!!
            // The parts are the whole piece, one after the other.
            assertEquals(r.score.events.indices.toList(), r.parts.flatten())
            assertTrue(r.parts.size > 1)
            repeat(minOf(3, r.parts.size)) { part ->
                assertEquals(part to ReadingPhase.EAR, r.part to r.phase)
                val first = r.position
                vm.playPart()
                assertEquals(ReadingPhase.NOTES, r.phase)
                assertEquals(first, r.position)
                vm.playPart()
                assertEquals(ReadingPhase.SOLVED, r.phase)
                assertNull(r.note)
                vm.notes.reader.proceed()
            }
        }
        // To the very end of a song.
        vm.notes.reader.start(piece("greensleeves"))
        val r = vm.notes.reader.reading!!
        while (!r.done) if (r.phase == ReadingPhase.SOLVED) vm.notes.reader.proceed() else vm.playPart()
        assertEquals(2 * r.score.events.size, r.played)
        vm.dispose()
    }

    @Test
    fun echoesGetLongerAndLivesRunOut() {
        val vm = model(ReadingMode.EAR)
        val reader = vm.notes.reader
        reader.start(piece("first"))
        val r = reader.reading!!
        val lengths = List(6) {
            val n = r.score.events.size
            vm.playPart()
            reader.proceed()
            n
        }
        assertEquals(listOf(3, 3, 4, 4, 5, 5), lengths)
        assertEquals(6 to Reading.LIVES, r.melodies to r.lives)
        repeat(Reading.LIVES) {
            repeat(2) {
                reader.press(r.note!!.pitch + 1)
                reader.press(r.note!!.pitch)
            }
            vm.playPart()
            assertFalse(r.done)
            reader.proceed()
        }
        assertTrue(r.done)
        assertEquals(6, reader.best(r.piece, ReadingMode.EAR))
        assertNull(reader.best(r.piece, ReadingMode.NOTES))
        vm.dispose()
    }

    @Test
    fun echoesEndAtHome() {
        val random = Random(9)
        for (p in ReadingPiece.exercises.drop(1) + ReadingPiece.pianoExercises) repeat(30) {
            val tune = p.echo(random, 5)
            assertEquals(5, tune.events.size)
            assertTrue((tune.events.last().notes[0].pitch - KeySignature.major(tune.key).tonic).mod(12) in listOf(0, 4, 7), "${p.id} ends on ${tune.events.last()}")
            assertTrue(tune.events.all { it.notes[0].pitch >= 52 })
        }
    }

    @Test
    fun theFirstNoteOfAMelodyMayBeAsked() {
        val vm = model(ReadingMode.EAR)
        vm.notes.reader.start(piece("open"))
        val r = vm.notes.reader.reading!!
        vm.notes.reader.reveal()
        vm.notes.reader.press(r.note!!.pitch)
        assertEquals(1, r.clean)
        vm.notes.reader.reveal()
        vm.notes.reader.press(r.note!!.pitch)
        assertEquals(1, r.clean)
        vm.dispose()
    }

    @Test
    fun everyNoteClimbs() {
        val vm = model()
        val reader = vm.notes.reader
        reader.start(piece("open"))
        repeat(9) { reader.press(reader.reading!!.note!!.pitch) }
        assertEquals(9 * Climb.NOTE, reader.height)
        // From the tenth in a row on it counts twice: 45 + 10 each.
        repeat(6) { reader.press(reader.reading!!.note!!.pitch) }
        assertEquals(105, reader.height)
        assertTrue(reader.reading!!.cheer!!.big)
        vm.back()
        assertEquals(105, reader.height)
        assertEquals(105, vm.notes.state.climbed)
        assertEquals("Gipfel! Brocken, 1141 m", Climb.reached(1090, 1150))
        assertEquals("Lager auf 200 m erreicht!", Climb.reached(195, 205))
        assertNull(Climb.reached(201, 210))
        vm.dispose()
    }

    @Test
    fun thePianoSoundsAsWritten() {
        val vm = model()
        assertEquals(12, vm.notes.reader.octave)
        vm.updateSettings { it.copy(readingInstrument = NoteInstrument.PIANO) }
        assertEquals(0, vm.notes.reader.octave)
        assertEquals("auf der 2. Linie von unten", vm.notes.reader.placeOf(widder.music.StaffNote.parse("G4")))
        vm.dispose()
    }

    @Test
    fun lookingBackInALessonDoesNotCount() {
        val vm = model()
        val notes = vm.notes
        notes.start(notes.course.units[0].lessons[0])
        val s = notes.session!!
        assertTrue(notes.onKey(widder.ui.KeyCommand.LEFT))
        assertNull(s.looking, "nothing before the first")
        // On to the second task, the first one given up.
        while (s.exercise is widder.core.NoteExercise.Info) notes.next()
        val first = s.index
        notes.skip()
        val xp = vm.progress.totalXp
        val queue = s.queue.size
        notes.reset()
        assertNull(s.verdict)
        notes.skip()
        assertEquals(false, s.verdict?.right)
        assertEquals(1 to queue, s.mistakes to s.queue.size)
        notes.reset()
        // Going on is possible without answering again.
        notes.next()
        assertEquals(first + 1, s.index)
        assertFalse(s.counted)
        notes.look(-1)
        assertEquals(first, s.looking)
        assertEquals(s.queue[first], s.exercise)
        notes.skip()
        assertEquals(1, s.mistakes)
        assertEquals(xp, vm.progress.totalXp)
        notes.next()
        assertNull(s.looking)
        assertNull(s.verdict)
        assertEquals(first + 1, s.index)
        notes.next()
        assertEquals(first + 1, s.index, "this one is still to be answered")
        vm.dispose()
    }

    @Test
    fun thePieceStartsOverWithTheSameNotes() {
        val vm = model()
        val reader = vm.notes.reader
        reader.start(piece("first"))
        val before = reader.reading!!
        repeat(4) { reader.press(before.note!!.pitch) }
        reader.restart()
        val r = reader.reading!!
        assertTrue(r !== before)
        assertEquals(before.score, r.score)
        assertEquals(0 to 0, r.played to r.position)
        assertEquals(4 * Climb.NOTE, reader.height)
        vm.dispose()
    }
}

package widder

import kotlinx.coroutines.Dispatchers
import widder.audio.SilentAudio
import widder.core.LessonKind
import widder.core.NoteInstrument
import widder.core.NotePathMode
import widder.core.NoteProgress
import widder.core.PlayCourse
import widder.core.ReadingMode
import widder.core.Store
import widder.music.KeySignature
import widder.music.Notation
import widder.music.StaffNote
import widder.ui.AppViewModel
import widder.ui.GUITAR_STRINGS
import widder.ui.KeyCommand
import widder.ui.ReadingPhase
import widder.ui.Screen
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayCourseTest {
    private fun model(store: MemoryStore = MemoryStore(), seed: Int = 1) = AppViewModel(
        Store(store), SilentAudio.system, live = false,
        main = Dispatchers.Unconfined, work = Dispatchers.Unconfined, random = Random(seed),
    )

    @Test
    fun everyStationGeneratesValidGuitarScoresAndP1StartsWithCDE() {
        for (notation in listOf(Notation(), Notation(german = true))) {
            val course = PlayCourse(notation)
            assertEquals(8, course.units.size)
            assertEquals(course.stations.size, course.stations.map { it.id }.distinct().size)

            for (seed in 1..10) {
                val random = Random(seed)
                for (station in course.stations) {
                    val score = station.build(random)
                    val label = "${station.id} seed $seed"
                    assertTrue(score.events.isNotEmpty(), label)
                    val meter = score.meter!!.toDouble()
                    val perBar = score.events.zip(score.bars).groupBy({ it.second }, { it.first.beats }).mapValues { it.value.sum() }
                    perBar.forEach { (bar, beats) ->
                        val expected = if (bar == 0 && score.pickup > 0) score.pickup else meter
                        if (bar == perBar.keys.max() && score.pickup > 0) {
                            assertTrue(beats <= meter, "$label bar $bar")
                        } else {
                            assertEquals(expected, beats, 1e-6, "$label bar $bar")
                        }
                    }

                    val notes = score.events.flatMap { it.notes }
                    for (note in notes) {
                        assertTrue(note.pitch in 52..88, "$label pitch ${note.pitch} ($note)")
                        assertTrue(GUITAR_STRINGS.any { note.pitch - it in 0..12 }, "$label fret out of range for $note")
                        if (station.fixed == null) {
                            assertEquals(KeySignature.alter(score.key, note.letter), note.alter, "$label accidental $note")
                        }
                    }
                    if (station.fixed == null) {
                        assertTrue(
                            notes.zipWithNext().none { (a, b) -> a.letter == b.letter && a.step != b.step },
                            "$label consecutive octave jump",
                        )
                    }
                    if (station.id == "p1.1") {
                        assertEquals(
                            listOf("C4", "D4", "E4").map(StaffNote::parse),
                            notes.take(3),
                            "$label must start with C, D, E",
                        )
                    }
                }
            }
        }
    }

    @Test
    fun progressionUnlocksStarsAndTestsSettleUnits() {
        val store = MemoryStore()
        val vm = model(store)
        val course = vm.notes.playCourse

        var progress = NoteProgress()
        assertEquals("p1.1", course.next(progress)!!.id)
        assertTrue(course.isOpen("p1.1", progress))
        assertTrue(course.isOpen("p1.5", progress), "unit test must be open to skip ahead")
        assertFalse(course.isOpen("p1.2", progress))
        assertFalse(course.isOpen("p2.1", progress))

        // Finish p1.1 cleanly -> 3 stars, unlocks p1.2, persisted across restart.
        vm.open(Screen.Notes)
        vm.notes.selectPathMode(NotePathMode.PLAY)
        val p11 = course.station("p1.1")!!
        vm.notes.startPlayStation(p11)
        val r1 = vm.notes.reader.reading!!
        while (!r1.done) vm.notes.reader.press(r1.note!!.pitch)
        assertTrue(r1.completed)
        assertEquals(3, r1.earnedStars)
        assertEquals(3, vm.notes.state.playStars["p1.1"])
        assertTrue(course.isOpen("p1.2", vm.notes.state))
        assertEquals(3, model(store).notes.state.playStars["p1.1"])

        // Aborting p1.2 early awards 0 stars and does not unlock p1.3.
        vm.back()
        val p12 = course.station("p1.2")!!
        vm.notes.startPlayStation(p12)
        val r2 = vm.notes.reader.reading!!
        vm.notes.reader.press(r2.note!!.pitch)
        vm.notes.reader.finish()
        assertFalse(r2.completed)
        assertEquals(0, r2.earnedStars)
        assertNull(vm.notes.state.playStars["p1.2"])
        assertFalse(course.isOpen("p1.3", vm.notes.state))

        // Passing unit 1 test (>= 80 %) settles unit 1 and opens unit 2.
        progress = course.finish("p1.5", course.starsFor(85, LessonKind.TEST), vm.notes.state)
        assertEquals(0, course.starsFor(79, LessonKind.TEST))
        assertEquals(1, course.starsFor(85, LessonKind.TEST))
        assertEquals(2, course.starsFor(90, LessonKind.TEST))
        assertEquals(3, course.starsFor(96, LessonKind.TEST))
        assertEquals(3, progress.playStars["p1.1"], "better previous stars stay")
        assertEquals(1, progress.playStars["p1.2"])
        assertEquals(1, progress.playStars["p1.4"])
        assertTrue(course.isOpen("p2.1", progress))

        // Failing a test awards no stars and does not settle the unit.
        val unchanged = course.finish("p2.5", course.starsFor(60, LessonKind.TEST), progress)
        assertEquals(progress, unchanged)
        vm.dispose()
    }

    @Test
    fun arrowsTogglePathModeAndStationsKeepListenFirstAndSpacePreview() {
        val vm = model()
        vm.open(Screen.Notes)
        assertEquals(NotePathMode.QUIZ, vm.notes.pathMode)
        assertTrue(vm.onKey(KeyCommand.RIGHT))
        assertEquals(NotePathMode.PLAY, vm.notes.pathMode)
        assertTrue(vm.onKey(KeyCommand.RIGHT))
        assertEquals(NotePathMode.EAR, vm.notes.pathMode)
        assertTrue(vm.onKey(KeyCommand.RIGHT))
        assertEquals(NotePathMode.QUIZ, vm.notes.pathMode)
        assertTrue(vm.onKey(KeyCommand.LEFT))
        assertEquals(NotePathMode.EAR, vm.notes.pathMode)
        assertTrue(vm.onKey(KeyCommand.LEFT))
        assertEquals(NotePathMode.PLAY, vm.notes.pathMode)

        // Default mode: NOTES, SPACE does not reveal the hint.
        val station = vm.notes.playCourse.station("p1.1")!!
        vm.notes.startPlayStation(station)
        val rNotes = assertNotNull(vm.notes.reader.reading)
        assertEquals(ReadingMode.NOTES, rNotes.mode)
        assertEquals(ReadingPhase.NOTES, rNotes.phase)
        assertEquals(NoteInstrument.GUITAR, vm.settings.readingInstrument)
        assertTrue(vm.onKey(KeyCommand.SPACE))
        assertFalse(rNotes.revealed, "SPACE previews audio instead of revealing help on a station")

        // Returning from a station keeps the dark play path active.
        vm.back()
        assertEquals(Screen.Notes, vm.screen)
        assertEquals(NotePathMode.PLAY, vm.notes.pathMode)

        // Listen-first mode starts each phrase in EAR phase.
        vm.updateSettings { it.copy(playPathListenFirst = true) }
        vm.notes.startPlayStation(station)
        val rBoth = assertNotNull(vm.notes.reader.reading)
        assertEquals(ReadingMode.BOTH, rBoth.mode)
        assertEquals(ReadingPhase.EAR, rBoth.phase)
        assertTrue(rBoth.parts.size > 1)
        vm.dispose()
    }

    /** Third mode (ear-only game): reveal notation after each phrase, wait for Weiter/Enter, separate earStars. */
    @Test
    fun earOnlyPathHoldsRevealUntilProceedAndTracksSeparateStars() {
        val store = MemoryStore()
        val vm = model(store)
        val station = vm.notes.playCourse.station("p1.1")!!
        vm.open(Screen.Notes)
        vm.notes.selectPathMode(NotePathMode.EAR)
        vm.notes.startEarStation(station)
        val r = assertNotNull(vm.notes.reader.reading)
        assertTrue(r.earOnly)
        assertEquals(ReadingMode.EAR, r.mode)
        assertEquals(ReadingPhase.EAR, r.phase)
        assertTrue(r.parts.size > 1)

        // Finish phrase 1 -> enters SOLVED and stays there until proceed/ENTER.
        while (r.phase == ReadingPhase.EAR) vm.notes.reader.press(r.note!!.pitch)
        assertEquals(ReadingPhase.SOLVED, r.phase)
        assertEquals(0, r.part)
        assertTrue(vm.onKey(KeyCommand.ENTER))
        assertEquals(ReadingPhase.EAR, r.phase)
        assertEquals(1, r.part)

        // Complete the remaining phrases -> awards earStars, not playStars.
        while (!r.done) {
            if (r.phase == ReadingPhase.SOLVED) vm.notes.reader.proceed()
            else vm.notes.reader.press(r.note!!.pitch)
        }
        assertTrue(r.completed)
        assertEquals(3, r.earnedStars)
        assertEquals(3, vm.notes.state.earStars["p1.1"])
        assertNull(vm.notes.state.playStars["p1.1"])
        assertEquals(3, model(store).notes.state.earStars["p1.1"])
        vm.dispose()
    }

    /** Strict rhythm mode checks written note durations (too early, in time, too late) with deterministic clock. */
    @Test
    fun strictRhythmChecksDurationsAndResyncsAfterSlip() {
        var fakeNow = 10_000L
        var progress = widder.core.Progress()
        val settings = widder.core.Settings(playPathStrictRhythm = true, playPathBpm = 60)
        val course = PlayCourse(Notation())
        val reader = widder.ui.NoteReader(
            random = Random(2),
            notation = { Notation() },
            settings = { settings },
            progress = { progress },
            save = { progress = it },
            listen = {},
            stopListening = {},
            sound = { _, _, _, _ -> },
            silence = {},
            playCourse = { course },
            now = { fakeNow },
        )
        // Find a generated p1.2 score containing at least one half note before the end.
        val station = course.station("p1.2")!!
        reader.startStation(station)
        val r = assertNotNull(reader.reading)
        assertTrue(r.strictRhythm)
        assertEquals(60.0, r.bpm)

        // First note sets anchor (always clean).
        reader.press(r.note!!.pitch)
        assertEquals(1, r.clean)
        assertEquals(0, r.rhythmSlips)

        // Second note played cleanly after exactly 1 quarter beat (1000 ms at 60 BPM).
        fakeNow += 1000L
        reader.press(r.note!!.pitch)
        assertEquals(2, r.clean)
        assertEquals(0, r.rhythmSlips)

        // Third note played way too early (150 ms instead of 1000 ms) -> rhythm slip!
        fakeNow += 150L
        reader.press(r.note!!.pitch)
        assertEquals(2, r.clean)
        assertEquals(1, r.rhythmSlips)
        assertTrue(r.rhythmFeedback!!.startsWith("Zu früh"))

        // Fourth note played right on time relative to the re-anchored third note -> clean again!
        fakeNow += 1000L
        reader.press(r.note!!.pitch)
        assertEquals(3, r.clean)
        assertEquals(1, r.rhythmSlips)
        assertEquals("Im Takt!", r.rhythmFeedback)

        // Fifth note played way too late (2500 ms instead of 1000 ms) -> rhythm slip!
        fakeNow += 2500L
        reader.press(r.note!!.pitch)
        assertEquals(3, r.clean)
        assertEquals(2, r.rhythmSlips)
        assertTrue(r.rhythmFeedback!!.startsWith("Zu spät"))
    }
}

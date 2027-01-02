package widder

import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.Dispatchers
import widder.audio.AudioPlayer
import widder.audio.AudioRecorder
import widder.audio.AudioSystem
import widder.audio.MindMapAudio
import widder.audio.Pcm
import widder.audio.SilentAudio
import widder.core.FileStore
import widder.core.MapDegree
import widder.core.MindMap
import widder.core.MindMapSet
import widder.core.OwnNotes
import widder.core.Store
import widder.music.Harmony
import widder.music.Key
import widder.music.Notation
import widder.ui.AppViewModel
import widder.ui.KeyCommand
import widder.ui.MindMapLayout
import widder.ui.Screen
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MindMapTest {
    private class Files : FileStore {
        val files = mutableMapOf<String, ByteArray>()
        override val location = "memory"
        override fun read(name: String) = files[name]?.decodeToString()
        override fun write(name: String, text: String) { files[name] = text.encodeToByteArray() }
        override fun readBytes(name: String) = files[name]
        override fun writeBytes(name: String, bytes: ByteArray) { files[name] = bytes }
        override fun delete(name: String) { files.remove(name) }
        override fun exists(name: String) = name in files
        val recordings get() = files.keys.filter { it.startsWith("media/") && it.endsWith(".wav") }
    }

    /** Hands back [take], as if it had been played into the microphone. */
    private class Mic(var take: Pcm?) : AudioRecorder {
        override var isRecording = false
        override fun start() = true.also { isRecording = true }
        override fun level() = 0f
        override fun stop() = take.also { isRecording = false }
    }

    /** Silence, then a tone that dies away, then silence. */
    private fun strum(before: Double, length: Double, after: Double, gain: Float = 0.3f, rate: Int = 44_100): Pcm {
        val from = (before * rate).toInt()
        val n = (length * rate).toInt()
        return Pcm(rate, listOf(FloatArray(from + n + (after * rate).toInt()) { i ->
            val t = i - from
            if (t in 0 until n) gain * (1f - 0.9f * t / n) * sin(t / 20.0).toFloat() else 0f
        }))
    }

    private fun vm(files: Files = Files(), mic: Mic = Mic(strum(0.5, 1.0, 0.5))) = AppViewModel(
        Store(files), AudioSystem(SilentAudio.system.player, mic, { _, _ -> null }),
        live = false, main = Dispatchers.Unconfined, work = Dispatchers.Unconfined, random = Random(1),
    )

    /** Makes the current recording old enough for a key press to count. */
    private fun AppViewModel.pressStop() {
        recording!!.started -= 1000
        assertTrue(onKey(KeyCommand.SPACE))
    }

    @Test
    fun degreesAreNamedLikeTheNumeralsElsewhere() {
        for (tonic in 0 until 12) for (d in widder.core.MindMapMode.MAJOR.degrees) {
            assertEquals(d.label, Harmony.numeral(d.chord(tonic), Key(tonic, minor = false)))
            val pitches = d.pitches(48 + tonic)
            assertEquals(d.chord(tonic).pitchClasses, pitches.map { it % 12 }.toSet())
            assertTrue(pitches.first() - (48 + tonic) in -5..6, "stays near the tonic")
        }
        assertEquals(8, MapDegree.around.size)
    }

    /** Every church mode × 12 keys: valid pitches, matching Harmony numerals, clean chord names and non-overlapping layout. */
    @Test
    fun allModesHaveValidChordsNumeralsAndLayout() {
        for (mode in widder.core.MindMapMode.entries) {
            assertTrue(mode.around.size >= 6, "${mode.name} needs at least 6 surrounding degrees")
            assertEquals(mode.degrees.size, mode.degrees.distinct().size, "${mode.name} duplicate degrees")
            for (d in mode.around) {
                assertEquals(d, MindMapLayout.hit(MindMapLayout.center(d, mode.around), mode.around), "${mode.name} hit $d")
            }
            for (tonic in 0 until 12) {
                val key = mode.key(tonic)
                for (d in mode.degrees) {
                    assertEquals(d.label, Harmony.numeral(d.chord(tonic), key), "${mode.name} tonic=$tonic degree=${d.label}")
                    val pitches = d.pitches(MindMap.tonic(tonic))
                    assertEquals(d.chord(tonic).pitchClasses, pitches.map { it % 12 }.toSet(), "${mode.name} pitches")
                    assertTrue(mode.chordName(d, tonic, Notation()).isNotBlank())
                    assertTrue(mode.chordName(d, tonic, Notation(german = true)).isNotBlank())
                }
                assertTrue(mode.keyName(tonic, Notation()).isNotBlank())
                assertTrue(mode.keyName(tonic, Notation(german = true)).isNotBlank())
            }
        }
        // Explicit spot check for C Lydian (English & German) and D Dorian.
        val cLydianEn = widder.core.MindMapMode.LYDIAN.degrees.map { widder.core.MindMapMode.LYDIAN.chordName(it, 0, Notation()) }
        val cLydianDe = widder.core.MindMapMode.LYDIAN.degrees.map { widder.core.MindMapMode.LYDIAN.chordName(it, 0, Notation(german = true)) }
        assertEquals(listOf("C", "D", "Em", "F#dim", "G", "Am", "Bm"), cLydianEn)
        assertEquals(listOf("C", "D", "Em", "Fisdim", "G", "Am", "Hm"), cLydianDe)
        assertEquals("C-Lydisch", widder.core.MindMapMode.LYDIAN.keyName(0, Notation()))
        assertEquals(listOf("Dm", "Em", "F", "G", "Am", "Bdim", "C"), widder.core.MindMapMode.DORIAN.degrees.map { widder.core.MindMapMode.DORIAN.chordName(it, 2, Notation()) })
        assertEquals(listOf("Em", "F", "G", "Am", "Bdim", "C", "Dm"), widder.core.MindMapMode.PHRYGIAN.degrees.map { widder.core.MindMapMode.PHRYGIAN.chordName(it, 4, Notation()) })
        assertEquals(listOf("G", "Am", "Bdim", "C", "Dm", "Em", "F"), widder.core.MindMapMode.MIXOLYDIAN.degrees.map { widder.core.MindMapMode.MIXOLYDIAN.chordName(it, 7, Notation()) })
        assertEquals(listOf("Am", "Bdim", "C", "Dm", "Em", "E", "F", "G"), widder.core.MindMapMode.MINOR.degrees.map { widder.core.MindMapMode.MINOR.chordName(it, 9, Notation()) })
    }

    @Test
    fun chordNamesAreSpelledInTheKey() {
        fun names(tonic: Int, german: Boolean = false) = widder.core.MindMapMode.MAJOR.degrees.map { it.chordName(tonic, Notation(german = german)) }
        assertEquals(listOf("A", "Bm", "C#m", "D", "Dm", "E", "F#m", "G", "G#dim"), names(9))
        assertEquals(listOf("F", "Gm", "Am", "Bb", "Bbm", "C", "Dm", "Eb", "Edim"), names(5))
        assertEquals(listOf("A", "Hm", "Cism", "D", "Dm", "E", "Fism", "G", "Gisdim"), names(9, german = true))
    }

    /** Checks all 12 major keys (English & German) for tonic range, pitch classes and chord spelling. */
    @Test
    fun allTwelveKeysSpellAndSoundEveryDegree() {
        val expectedEn = mapOf(
            0 to listOf("C", "Dm", "Em", "F", "Fm", "G", "Am", "Bb", "Bdim"),
            1 to listOf("Db", "Ebm", "Fm", "Gb", "Gbm", "Ab", "Bbm", "B", "Cdim"),
            2 to listOf("D", "Em", "F#m", "G", "Gm", "A", "Bm", "C", "C#dim"),
            3 to listOf("Eb", "Fm", "Gm", "Ab", "Abm", "Bb", "Cm", "Db", "Ddim"),
            4 to listOf("E", "F#m", "G#m", "A", "Am", "B", "C#m", "D", "D#dim"),
            5 to listOf("F", "Gm", "Am", "Bb", "Bbm", "C", "Dm", "Eb", "Edim"),
            6 to listOf("F#", "G#m", "A#m", "B", "Bm", "C#", "D#m", "E", "Fdim"),
            7 to listOf("G", "Am", "Bm", "C", "Cm", "D", "Em", "F", "F#dim"),
            8 to listOf("Ab", "Bbm", "Cm", "Db", "Dbm", "Eb", "Fm", "Gb", "Gdim"),
            9 to listOf("A", "Bm", "C#m", "D", "Dm", "E", "F#m", "G", "G#dim"),
            10 to listOf("Bb", "Cm", "Dm", "Eb", "Ebm", "F", "Gm", "Ab", "Adim"),
            11 to listOf("B", "C#m", "D#m", "E", "Em", "F#", "G#m", "A", "A#dim"),
        )
        val expectedDe = mapOf(
            0 to listOf("C", "Dm", "Em", "F", "Fm", "G", "Am", "B", "Hdim"),
            1 to listOf("Des", "Es" + "m", "Fm", "Ges", "Gesm", "As", "Bm", "H", "Cdim"),
            2 to listOf("D", "Em", "Fism", "G", "Gm", "A", "Hm", "C", "Cisdim"),
            3 to listOf("Es", "Fm", "Gm", "As", "Asm", "B", "Cm", "Des", "Ddim"),
            4 to listOf("E", "Fism", "Gism", "A", "Am", "H", "Cism", "D", "Disdim"),
            5 to listOf("F", "Gm", "Am", "B", "Bm", "C", "Dm", "Es", "Edim"),
            6 to listOf("Fis", "Gism", "Aism", "H", "Hm", "Cis", "Dism", "E", "Fdim"),
            7 to listOf("G", "Am", "Hm", "C", "Cm", "D", "Em", "F", "Fisdim"),
            8 to listOf("As", "Bm", "Cm", "Des", "Desm", "Es", "Fm", "Ges", "Gdim"),
            9 to listOf("A", "Hm", "Cism", "D", "Dm", "E", "Fism", "G", "Gisdim"),
            10 to listOf("B", "Cm", "Dm", "Es", "Esm", "F", "Gm", "As", "Adim"),
            11 to listOf("H", "Cism", "Dism", "E", "Em", "Fis", "Gism", "A", "Aisdim"),
        )
        for (tonic in 0 until 12) {
            val midiTonic = MindMap.tonic(tonic)
            assertTrue(midiTonic in 48..59, "tonic $tonic -> $midiTonic")
            for (d in widder.core.MindMapMode.MAJOR.degrees) {
                assertEquals(d.chord(tonic).pitchClasses, d.pitches(midiTonic).map { it % 12 }.toSet(), "pitch classes $tonic ${d.label}")
                assertEquals(d.label, Harmony.numeral(d.chord(tonic), Key(tonic, minor = false)), "numeral $tonic ${d.label}")
            }
            val actualEn = widder.core.MindMapMode.MAJOR.degrees.map { it.chordName(tonic, Notation(german = false)) }
            val actualDe = widder.core.MindMapMode.MAJOR.degrees.map { it.chordName(tonic, Notation(german = true)) }
            assertEquals(expectedEn.getValue(tonic), actualEn, "English spelling for tonic $tonic")
            assertEquals(expectedDe.getValue(tonic), actualDe, "German spelling for tonic $tonic")
            for (name in actualEn + actualDe) {
                assertTrue(name.isNotBlank() && !name.contains("##") && !name.contains("bb"), "Invalid chord spelling '$name' for tonic $tonic")
            }
        }
    }

    /** With sound on: the built-in chords, then the user's own, I first and the asked one on the beat. */
    @Test
    fun quizPlaysTheBuiltInAndTheRecordedChords() {
        val played = mutableListOf<Pcm>()
        val player = object : AudioPlayer {
            override fun play(pcm: Pcm, fromSeconds: Double, onEnd: () -> Unit) { played += pcm }
            override fun stop() = Unit
            override val isPlaying = false
            override fun position() = 0.0
        }
        val vm = AppViewModel(
            Store(Files()), AudioSystem(player, Mic(strum(0.5, 1.0, 0.5, gain = 0.1f)), { _, _ -> null }),
            live = true, main = Dispatchers.Unconfined, work = Dispatchers.Unconfined, random = Random(1),
        )
        try {
            vm.startMindMap()
            assertTrue(vm.mindMapPlaying)
            vm.chooseMindMap(MapDegree.V)
            assertEquals(2, played.size)
            vm.back()
            assertFalse(vm.mindMapPlaying)

            vm.newMindMapSet()
            vm.recordMindMap(vm.collection.mindMaps.single().id, listOf(MapDegree.I, MapDegree.IV, MapDegree.V))
            repeat(3) { vm.pressStop() }
            vm.startMindMap()
            assertEquals(3, played.size)
            for (pcm in played) {
                val beat = pcm.frameAt(MindMapAudio.BEAT)
                assertTrue(pcm.peak(0, beat) > 0.2f)
                assertTrue(pcm.peak(beat, pcm.frames) > 0.2f)
            }
            // The quiet recording comes out as loud as the others, the silence around it is gone.
            assertTrue(played.last().peak() > 0.8f)
            assertTrue(played.last().peak(0, 4000) > 0.8f)
        } finally {
            vm.dispose()
        }
    }

    @Test
    fun neverAsksTheSameTwiceInARow() {
        val random = Random(4)
        var last: MapDegree? = null
        val seen = mutableSetOf<MapDegree>()
        repeat(300) {
            val next = MindMap.nextTarget(MapDegree.around, last, random)
            assertTrue(next != last)
            seen += next
            last = next
        }
        assertEquals(MapDegree.around.toSet(), seen)
    }

    @Test
    fun bubblesAreHitAndDoNotOverlap() {
        for (d in MapDegree.around) assertEquals(d, MindMapLayout.hit(MindMapLayout.center(d) + Offset(0.05f, 0.05f)))
        assertNull(MindMapLayout.hit(Offset(0.5f, 0.5f)))
        assertNull(MindMapLayout.hit(Offset(0.02f, 0.02f)))
    }

    @Test
    fun recordingsAreCutToTheChord() {
        val edit = assertNotNull(MindMapAudio.autoCut(strum(0.5, 1.0, 0.7)))
        assertEquals(0.48, edit.trimStart, 0.03)
        assertEquals(1.55, edit.trimEnd!!, 0.05)
        assertTrue(edit.normalize)
        assertNull(MindMapAudio.autoCut(Pcm(44_100, listOf(FloatArray(44_100)))))
        assertNull(MindMapAudio.autoCut(Pcm(44_100, listOf(FloatArray(0)))))
    }

    @Test
    fun secondChordStartsOnTheBeatWhateverTheLengthAndRate() {
        for (first in listOf(strum(0.0, 0.3, 0.0), strum(0.0, 5.0, 0.0, rate = 48_000))) {
            val pcm = MindMapAudio.sequence(first, strum(0.0, 4.0, 0.0))
            val beat = pcm.frameAt(MindMapAudio.BEAT)
            assertTrue(pcm.peak(beat - 20, beat) < 0.02f, "the first chord has faded out")
            assertTrue(pcm.peak(beat, beat + 200) > 0.2f)
            assertEquals(MindMapAudio.BEAT + 2.6, pcm.duration, 0.01)
        }
    }

    @Test
    fun wholeSetIsRecordedInARow() {
        val files = Files()
        val vm = vm(files)
        vm.newMindMapSet()
        val id = vm.collection.mindMaps.single().id
        assertEquals(Screen.MindMapEdit(id), vm.screen)
        vm.recordMindMap(id, widder.core.MindMapMode.MAJOR.degrees)
        // A held key repeats at once: that must not skip the chord.
        assertTrue(vm.onKey(KeyCommand.SPACE))
        assertTrue(vm.mindMapSet(id)!!.clips.isEmpty())
        repeat(9) { vm.pressStop() }
        assertNull(vm.recording)
        assertNull(vm.audioEditor, "no trimming by hand in between")
        assertEquals(widder.core.MindMapMode.MAJOR.degrees.toSet(), vm.mindMapSet(id)!!.clips.keys)
        assertEquals(9, files.recordings.size)
        // Saved, and there again after a restart.
        assertEquals(vm.collection.mindMaps, vm(files).collection.mindMaps)
        // A new take replaces the old file; deleting the set takes all of them.
        vm.recordMindMap(id, listOf(MapDegree.V))
        vm.pressStop()
        assertEquals(9, files.recordings.size)
        vm.deleteMindMapSet(id)
        assertEquals(0, files.recordings.size)
        assertNull(vm.settings.mindMapSet)
        assertEquals(Screen.Home, vm.screen)
    }

    @Test
    fun silenceIsAskedForAgain() {
        val mic = Mic(Pcm(44_100, listOf(FloatArray(44_100))))
        val vm = vm(mic = mic)
        vm.newMindMapSet()
        val id = vm.collection.mindMaps.single().id
        vm.recordMindMap(id, listOf(MapDegree.I, MapDegree.IV))
        vm.pressStop()
        assertTrue(vm.mindMapSet(id)!!.clips.isEmpty())
        assertEquals(listOf(MapDegree.IV), vm.recording!!.next, "still at the I")
        mic.take = strum(0.1, 1.0, 0.1)
        vm.pressStop()
        assertEquals(setOf(MapDegree.I), vm.mindMapSet(id)!!.clips.keys)
        vm.back()
        assertNull(vm.recording)
        assertEquals(setOf(MapDegree.I), vm.mindMapSet(id)!!.clips.keys)
    }

    @Test
    fun ownChordsAskOnlyWhatWasPlayedIn() {
        val vm = vm()
        vm.newMindMapSet()
        val id = vm.collection.mindMaps.single().id
        vm.recordMindMap(id, listOf(MapDegree.I, MapDegree.IV))
        repeat(2) { vm.pressStop() }
        vm.startMindMap()
        assertNull(vm.mindMap, "one bubble is no question")
        vm.recordMindMap(id, listOf(MapDegree.V))
        vm.pressStop()
        vm.startMindMap()
        val session = assertNotNull(vm.mindMap)
        assertEquals(listOf(MapDegree.IV, MapDegree.V), session.targets)
        vm.chooseMindMap(MapDegree.VI)
        assertNull(session.choice)
        assertEquals(MindMapSet("", "").key, session.tonic)
    }

    @Test
    fun tenRoundsCountForXpAndStatistics() {
        val vm = vm()
        val xp = vm.progress.totalXp
        vm.startMindMap()
        val session = vm.mindMap!!
        assertEquals(Screen.MindMapQuiz, vm.screen)
        repeat(MindMap.ROUNDS) { round ->
            assertEquals(round, session.round)
            vm.onKey(KeyCommand.ENTER)
            assertFalse(session.checked, "nothing chosen yet")
            // The third one wrong, the others right.
            vm.chooseMindMap(if (round == 2) MapDegree.around.first { it != session.target } else session.target)
            vm.onKey(KeyCommand.ENTER)
            assertEquals(round != 2, session.right)
            val choice = session.choice
            vm.chooseMindMap(MapDegree.around.first { it != choice })
            assertEquals(choice, session.choice, "after checking a tap only plays")
            vm.onKey(KeyCommand.ENTER)
        }
        assertTrue(session.done)
        assertEquals(9 to 10, session.correct to session.answered)
        assertEquals(xp + session.gained, vm.progress.totalXp)
        assertEquals(10, vm.progress.days[Store.learningDay()]!!.reviews)
        vm.back()
        assertNull(vm.mindMap)
    }

    private fun AppViewModel.answerRounds(n: Int) = repeat(n) {
        val session = mindMap!!
        chooseMindMap(session.target)
        checkMindMap()
        nextMindMapRound()
    }

    @Test
    fun theKeyCanStay() {
        val vm = vm()
        vm.updateSettings { it.copy(mindMapKey = 9) }
        vm.startMindMap()
        repeat(5) {
            assertEquals("A", MapDegree.I.chordName(vm.mindMap!!.tonic, Notation()))
            vm.answerRounds(1)
        }
        vm.updateSettings { it.copy(mindMapKey = null) }
        vm.startMindMap()
        val keys = List(9) { vm.mindMap!!.tonic.also { vm.answerRounds(1) } }
        assertTrue(keys.toSet().size > 2)
    }

    @Test
    fun ownNotesAreKept() {
        val files = Files()
        val vm = vm(files)
        val key = OwnNotes.of(MapDegree.V)
        vm.saveOwnNote(key, "  will nach Hause ")
        assertEquals("will nach Hause", vm.ownNote(key))
        assertEquals("will nach Hause", vm(files).ownNote(key))
        assertEquals("", vm.ownNote(OwnNotes.of(MapDegree.IV)))
        vm.saveOwnNote(key, " ")
        assertTrue(key !in vm.collection.ownNotes)
    }

    @Test
    fun aRoundTakenBackCountsOnce() {
        val vm = vm()
        vm.startMindMap()
        val s = vm.mindMap!!
        val target = s.target
        vm.chooseMindMap(MapDegree.around.first { it != target })
        vm.checkMindMap()
        val xp = vm.progress.totalXp
        vm.onKey(KeyCommand.BACKSPACE)
        assertFalse(s.checked)
        assertNull(s.choice)
        assertEquals(target, s.target)
        vm.chooseMindMap(target)
        vm.checkMindMap()
        assertTrue(s.right)
        assertEquals(0 to 1, s.correct to s.answered)
        assertEquals(xp, vm.progress.totalXp)
        assertEquals(1, s.steps.size)
        assertFalse(s.steps[0].right)
        vm.nextMindMapRound()
        assertEquals(1, s.round)
        assertFalse(s.counted)
    }

    @Test
    fun oldPathsArePlayedAgain() {
        val vm = vm()
        vm.startMindMap()
        val s = vm.mindMap!!
        vm.onKey(KeyCommand.LEFT)
        assertNull(s.looking, "nothing to look back at yet")
        vm.answerRounds(3)
        val target = s.target
        val steps = s.steps.toList()
        vm.onKey(KeyCommand.LEFT)
        assertEquals(2, s.looking)
        assertEquals(listOf(MapDegree.I, steps[2].target), s.path)
        assertEquals(steps[2].tonic, s.home)
        vm.chooseMindMap(MapDegree.around.first { it != steps[2].target })
        assertNotNull(s.strayed)
        assertEquals(0, s.walked)
        vm.chooseMindMap(steps[2].target)
        assertTrue(s.arrived)
        assertNull(s.strayed)
        vm.onKey(KeyCommand.BACKSPACE)
        assertFalse(s.arrived)
        // All in a row, dragging across a wrong bubble does no harm.
        vm.lookAtMindMapPath()
        assertEquals(listOf(MapDegree.I) + steps.map { it.target }, s.path)
        for (step in steps) {
            vm.walkMindMap(MapDegree.around.first { it != step.target }, soft = true)
            assertNull(s.strayed)
            vm.walkMindMap(step.target, soft = true)
        }
        assertTrue(s.arrived)
        vm.walkMindMap(MapDegree.II)
        assertTrue(s.arrived)
        // From the whole path one back is the last step alone, one on the first.
        vm.onKey(KeyCommand.LEFT)
        assertEquals(2 to false, s.looking to s.whole)
        vm.lookAtMindMapPath()
        vm.onKey(KeyCommand.RIGHT)
        assertEquals(0 to false, s.looking to s.whole)
        vm.lookAtMindMapPath()
        // Round and round, and back where one was, with nothing counted.
        vm.onKey(KeyCommand.ENTER)
        assertNull(s.looking)
        vm.onKey(KeyCommand.RIGHT)
        assertEquals(0, s.looking)
        repeat(3) { vm.onKey(KeyCommand.RIGHT) }
        assertNull(s.looking)
        assertEquals(target, s.target)
        assertNull(s.choice)
        assertEquals(3 to 3, s.round to s.answered)
        // After the last round too.
        vm.answerRounds(7)
        assertTrue(s.done)
        vm.lookAtMindMapPath()
        assertEquals(11, s.path.size)
        vm.leaveMindMapPath()
        assertNull(s.looking)
        assertTrue(s.done)
    }

    @Test
    fun aPathSoundsOnTheBeat() {
        val chords = List(4) { strum(0.0, 4.0, 0.0) }
        val pcm = MindMapAudio.sequence(*chords.toTypedArray())
        assertEquals(3 * MindMapAudio.BEAT + 2.6, pcm.duration, 0.01)
        for (i in 1..3) {
            val beat = pcm.frameAt(i * MindMapAudio.BEAT)
            assertTrue(pcm.peak(beat - 20, beat) < 0.02f)
            assertTrue(pcm.peak(beat, beat + 200) > 0.2f)
        }
    }
}

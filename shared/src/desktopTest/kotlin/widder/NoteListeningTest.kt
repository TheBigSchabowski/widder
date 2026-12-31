package widder

import kotlinx.coroutines.Dispatchers
import widder.audio.AudioPlayer
import widder.audio.AudioRecorder
import widder.audio.AudioSystem
import widder.audio.Pcm
import widder.audio.SilentAudio
import widder.audio.Synth
import widder.core.DirectoryStore
import widder.core.NoteExercise
import widder.core.ReadingMode
import widder.core.ReadingPiece
import widder.core.Store
import widder.music.Score
import widder.ui.AppViewModel
import widder.ui.ReadingPhase
import widder.ui.Screen
import java.nio.file.Files
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Songs played into the microphone, in real time. */
class NoteListeningTest {
    /** Hears [pcm] from the moment it starts listening. */
    private class Playing(private val pcm: Pcm) : AudioRecorder {
        private var since = 0L
        override var isRecording = false
        override val sampleRate get() = pcm.sampleRate
        private val at get() = ((System.nanoTime() - since) / 1e9 * sampleRate).toInt()
        override fun start() = true.also { since = System.nanoTime(); isRecording = true }
        override fun level(): Float {
            val end = at.coerceAtMost(pcm.frames)
            val from = (end - 1024).coerceAtLeast(0)
            return if (end <= from) 0f else sqrt((from until end).map { pcm.channels[0][it] * pcm.channels[0][it] }.average()).toFloat()
        }
        override fun latest(into: FloatArray): Int {
            val end = at
            for (i in into.indices) into[i] = pcm.channels[0].getOrElse(end - into.size + i) { 0f }
            return minOf(end, into.size)
        }
        override fun stop(): Pcm? = null.also { isRecording = false }
    }

    /** Plays the first [count] notes of the song in [lesson]; returns how many were recognised. */
    private fun play(lesson: String, count: Int, transpose: Int): Pair<Int, String?> {
        val dir = Files.createTempDirectory("widder").toFile()
        try {
            var song: Score? = null
            fun model(audio: AudioSystem) = AppViewModel(Store(DirectoryStore(dir)), audio, live = false, main = Dispatchers.Unconfined, work = Dispatchers.Unconfined)
            model(SilentAudio.system).let { vm ->
                vm.notes.start(vm.notes.course.lesson(lesson)!!)
                song = (vm.notes.session!!.queue.first { it is NoteExercise.Play } as NoteExercise.Play).score
                vm.dispose()
            }
            val part = song!!.copy(events = song.events.take(count))
            val take = Synth.render(part.sound(bpm = 110.0, transpose = transpose))
            val silent = SilentAudio.system
            val vm = model(AudioSystem(silent.player, Playing(take), silent.decoder))
            vm.notes.start(vm.notes.course.lesson(lesson)!!)
            val s = vm.notes.session!!
            s.index = s.queue.indexOfFirst { it is NoteExercise.Play }
            vm.notes.toggleListening()
            assertTrue(vm.notes.listening)
            Thread.sleep((take.duration * 1000).toLong() + 200)
            vm.notes.stopListening()
            vm.dispose()
            return s.position to s.hint
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun repeatedNotesCountOneByOne() = assertEquals(12 to null, play("1.4", 12, transpose = 0))

    /** A guitar sounds an octave below what is written. */
    @Test
    fun anyOctaveWillDo() = assertEquals(12 to null, play("8.4", 12, transpose = 0))

    @Test
    fun aWrongNoteDoesNotGoOn() = assertEquals(0, play("1.4", 2, transpose = 1).first)

    /** The reader wants the very octave a guitar sounds in, and takes nothing else for it. */
    private fun read(transpose: Int): Triple<Int, Int, Boolean> {
        val dir = Files.createTempDirectory("widder").toFile()
        try {
            val piece = ReadingPiece.songs.first { it.id == "entchen" }
            val part = piece.song!!.copy(events = piece.song.events.take(12))
            val take = Synth.render(part.sound(bpm = 120.0, transpose = transpose))
            val silent = SilentAudio.system
            val vm = AppViewModel(Store(DirectoryStore(dir)), AudioSystem(silent.player, Playing(take), silent.decoder), live = false, main = Dispatchers.Unconfined, work = Dispatchers.Unconfined)
            vm.open(Screen.NoteReader)
            vm.notes.reader.start(piece)
            assertTrue(vm.notes.listening)
            val r = vm.notes.reader.reading!!
            Thread.sleep((take.duration * 1000).toLong() + 200)
            vm.back()
            assertEquals(false, vm.notes.listening)
            vm.dispose()
            return Triple(r.played, r.clean, r.hint != null)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun theReaderFollowsAGuitar() = assertEquals(Triple(12, 12, false), read(transpose = -12))

    @Test
    fun theReaderSaysWhatWasWrong() = read(transpose = -10).let { (_, clean, said) ->
        assertEquals(0, clean)
        assertTrue(said)
    }

    /** A loudspeaker that plays nothing but keeps the time. */
    private class Clock : AudioPlayer {
        private var since = 0L
        private var length = 0.0
        var plays = 0
        override fun play(pcm: Pcm, fromSeconds: Double, onEnd: () -> Unit) {
            length = pcm.duration
            since = System.nanoTime()
            plays++
        }
        override fun stop() { length = 0.0 }
        override val isPlaying get() = position() < length
        override fun position() = (System.nanoTime() - since) / 1e9
    }

    /** Widder plays the melody and says which note sounds, does not hear itself, and then hears the answer. */
    @Test
    fun aMelodyIsPlayedThenHeard() {
        val dir = Files.createTempDirectory("widder").toFile()
        try {
            val piece = ReadingPiece.songs.first { it.id == "entchen" }
            val part = piece.song!!.copy(events = piece.song.events.take(6))
            val sound = part.sound(bpm = 104.0, transpose = -12)
            val gap = sound.last().end + 0.7
            // What the microphone picks up: Widder's own melody, then the player's.
            val take = Synth.render(sound + sound.map { it.copy(start = it.start + gap, end = it.end + gap) })
            val clock = Clock()
            val vm = AppViewModel(Store(DirectoryStore(dir)), AudioSystem(clock, Playing(take), SilentAudio.system.decoder), live = true, main = Dispatchers.Unconfined, work = Dispatchers.Default)
            vm.updateSettings { it.copy(readingMode = ReadingMode.BOTH) }
            vm.open(Screen.NoteReader)
            vm.notes.reader.start(piece)
            val r = vm.notes.reader.reading!!
            val lit = mutableSetOf<Int>()
            val end = System.nanoTime() + ((gap - 0.3) * 1e9).toLong()
            while (System.nanoTime() < end) {
                r.sounding?.let { lit += it }
                assertEquals(0, r.played, "heard itself")
                Thread.sleep(10)
            }
            assertEquals((0..5).toSet(), lit)
            assertEquals(false, vm.notes.playing)
            Thread.sleep((gap * 1000).toLong() + 300)
            assertEquals(6 to ReadingPhase.NOTES, r.played to r.phase)
            assertEquals(6, r.clean)
            vm.back()
            vm.dispose()
        } finally {
            dir.deleteRecursively()
        }
    }
}

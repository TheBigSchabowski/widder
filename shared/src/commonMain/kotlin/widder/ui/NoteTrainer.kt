package widder.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import widder.audio.AudioSystem
import widder.audio.NoteEar
import widder.audio.Synth
import widder.core.Climb
import widder.core.Fsrs
import widder.core.Grade
import widder.core.LessonKind
import widder.core.NoteCourse
import widder.core.NoteExercise
import widder.core.NoteExercises
import widder.core.NoteInstrument
import widder.core.NoteItems
import widder.core.NoteLesson
import widder.core.NotePathMode
import widder.core.NoteProgress
import widder.core.PlayCourse
import widder.core.PlayStation
import widder.core.Progress
import widder.core.RhythmCheck
import widder.core.Settings
import widder.core.counted
import widder.core.currentTimeMillis
import widder.music.Clef
import widder.music.Notation
import widder.music.Note
import widder.music.Score
import widder.music.StaffNote
import kotlin.coroutines.CoroutineContext
import kotlin.math.roundToInt
import kotlin.random.Random

/** How an exercise ended. */
data class NoteVerdict(val right: Boolean, val title: String, val detail: String)

/** One go through a lesson. Exercises that went wrong come back at the end, except in a test. */
class NoteSession(val lesson: NoteLesson, exercises: List<NoteExercise>) {
    val queue = mutableStateListOf<NoteExercise>().also { it.addAll(exercises) }
    var index by mutableIntStateOf(0)
    val exercise: NoteExercise get() = queue[looking ?: index]

    /** Set while looking back at an exercise that is over; whatever is done there is practice. */
    var looking by mutableStateOf<Int?>(null)

    /** The exercise at hand was answered; another go at it does not count. */
    var counted by mutableStateOf(false)
    val practice: Boolean get() = looking != null || counted

    /** Tasks (without the pages to read) there were at the start, and those solved. */
    val total = exercises.count { it !is NoteExercise.Info }
    var solved by mutableIntStateOf(0)
    var mistakes by mutableIntStateOf(0)
    var combo by mutableIntStateOf(0)
    var bestCombo by mutableIntStateOf(0)
    var gained by mutableIntStateOf(0)
    var verdict by mutableStateOf<NoteVerdict?>(null)
    var done by mutableStateOf(false)

    /** Only when [done]: 0 = a test not passed. */
    var stars by mutableIntStateOf(0)
    val started = currentTimeMillis()
    var seconds = 0

    /** Things asked in this lesson, and whether they went right the first time. */
    val results = mutableMapOf<String, Boolean>()

    // The exercise on screen.

    /** [NoteExercise.Pick]: the option tapped. */
    var picked by mutableStateOf<Int?>(null)

    /** [NoteExercise.Play]: which event is next, what is already struck of it, and what went wrong. */
    var position by mutableIntStateOf(0)
    val struck = mutableStateListOf<Int>()
    val missed = mutableStateListOf<Int>()
    var wrongKey by mutableStateOf<Int?>(null)
    var hint by mutableStateOf<String?>(null)
    var octaveForgiven = false

    /** [NoteExercise.Place]: the places tapped, as steps. */
    val placed = mutableStateListOf<Int>()

    /** [NoteExercise.Pairs]: the note chosen on the left, the name on the right, what is matched. */
    var left by mutableStateOf<Int?>(null)
    var right by mutableStateOf<Int?>(null)
    val matched = mutableStateListOf<Int>()
    var mismatch by mutableStateOf<Pair<Int, Int>?>(null)
    var pairSlips = 0

    /** [NoteExercise.Tap]: null before the start, then seconds into the first bar (negative while counting in). */
    var tapTime by mutableStateOf<Double?>(null)
    val taps = mutableStateListOf<Double>()
    var tapResult by mutableStateOf<RhythmCheck.Result?>(null)

    fun clearExercise() {
        verdict = null
        picked = null
        position = 0
        struck.clear()
        missed.clear()
        wrongKey = null
        hint = null
        octaveForgiven = false
        placed.clear()
        left = null
        right = null
        matched.clear()
        mismatch = null
        pairSlips = 0
        tapTime = null
        taps.clear()
        tapResult = null
    }
}

/** A minute of naming notes. */
class NoteSprint(val items: List<String>, val ends: Long) {
    var item by mutableStateOf(items.first())
    var right by mutableIntStateOf(0)
    var wrong by mutableIntStateOf(0)

    /** The letter just tapped and whether it was right, briefly. */
    var flash by mutableStateOf<Pair<Int, Boolean>?>(null)
    var left by mutableStateOf(SECONDS * 1000L)
    var done by mutableStateOf(false)
    var record by mutableStateOf(false)
    val slips = mutableStateMapOf<String, Int>()

    companion object {
        const val SECONDS = 60
    }
}

/** Reading music: the lessons, their exercises and the sprint. */
class NoteTrainer(
    private val scope: CoroutineScope,
    private val audio: AudioSystem,
    private val work: CoroutineContext,
    private val live: Boolean,
    private val random: Random,
    private val settings: () -> Settings,
    private val progress: () -> Progress,
    private val save: (Progress) -> Unit,
    private val open: (Screen) -> Unit,
    private val toast: (String) -> Unit,
    /** Frees the microphone and asks for it. */
    private val microphone: ((Boolean) -> Unit) -> Unit,
) {
    private val notation: Notation get() = Notation(german = settings().germanNotation, minorAsMin = settings().minorAsMin)
    private var courseFor: Pair<Notation, NoteCourse>? = null
    private var playCourseFor: Pair<Notation, PlayCourse>? = null

    /** Its texts name the notes, so it follows the notation set. */
    val course: NoteCourse
        get() = notation.let { n -> courseFor?.takeIf { it.first == n }?.second ?: NoteCourse(n).also { courseFor = n to it } }

    /** Guided dark play-path course; rebuilt only when note notation changes. */
    val playCourse: PlayCourse
        get() = notation.let { n -> playCourseFor?.takeIf { it.first == n }?.second ?: PlayCourse(n).also { playCourseFor = n to it } }

    /** Active path on Screen.Notes; intentionally not cleared by [close] so returning from a station keeps the dark path. */
    var pathMode by mutableStateOf(NotePathMode.QUIZ)
        private set

    /** Cycles across the three Notenlesen paths: Lernpfad ↔ Spiel-Pfad ↔ Gehör-Pfad. */
    fun stepPathMode(delta: Int) {
        val entries = NotePathMode.entries
        pathMode = entries[(pathMode.ordinal + delta).mod(entries.size)]
    }

    fun togglePathMode() = stepPathMode(1)

    fun selectPathMode(mode: NotePathMode) {
        pathMode = mode
    }

    /** Starts a station of the dark play path and opens the live instrument reader. */
    fun startPlayStation(station: PlayStation) {
        reader.startStation(station)
        open(Screen.NoteReader)
    }

    /** Starts a station of the twilight ear-only listening game and opens the live reader. */
    fun startEarStation(station: PlayStation) {
        reader.startEarStation(station)
        open(Screen.NoteReader)
    }

    /** Plays one bar of metronome clicks at [bpm] so the player hears the pulse before starting strict mode. */
    fun countIn(meter: Int, bpm: Double) {
        val beats = meter.coerceIn(2, 8)
        val beatSec = 60.0 / bpm
        val clicks = (0 until beats).map { i ->
            Note(if (i == 0) ACCENT else CLICK, i * beatSec, i * beatSec + 0.1, if (i == 0) 115 else 85, channel = 9)
        }
        play(clicks)
    }

    val state: NoteProgress get() = progress().notes

    var session by mutableStateOf<NoteSession?>(null)
        private set
    var sprint by mutableStateOf<NoteSprint?>(null)
        private set

    /** Playing from the page, on the guitar. */
    val reader = NoteReader(
        random, { notation }, settings, progress, save,
        listen = { if (!listening) toggleListening() }, stopListening = ::stopListening,
        sound = ::follow, silence = ::stopSound,
        playCourse = { playCourse },
    )

    /** Listening to a real instrument. */
    var listening by mutableStateOf(false)
        private set

    /** The pitch heard right now, as written. */
    var heard by mutableStateOf<Int?>(null)
        private set

    /** How far that is off, in cents. */
    var heardCents by mutableIntStateOf(0)
        private set

    /** Something is playing that was started here. */
    var playing by mutableStateOf(false)
        private set
    private var playCount = 0
    private var job: Job? = null

    /** Guitar music is written an octave higher than it sounds; the bass clef is always the piano's. */
    fun onGuitar(clef: Clef): Boolean = settings().noteInstrument == NoteInstrument.GUITAR && clef == Clef.TREBLE

    private fun transpose(clef: Clef) = if (onGuitar(clef)) -12 else 0

    // region sound

    fun play(score: Score, bpm: Double = 100.0) = play(score.sound(bpm, transpose(score.clef)))

    private fun play(notes: List<Note>) {
        if (!live || notes.isEmpty()) return
        val id = ++playCount
        audio.player.stop()
        playing = true
        scope.launch {
            val pcm = withContext(work) { Synth.render(notes) }
            if (id != playCount) return@launch
            audio.player.play(pcm) { scope.launch { if (id == playCount) playing = false } }
        }
    }

    /** Plays [score] moved by [transpose], telling which event sounds; ends with the last note, so one can start right away. */
    private fun follow(score: Score, bpm: Double, transpose: Int, onEvent: (Int?) -> Unit) {
        if (!live) return
        val notes = score.sound(bpm, transpose)
        val starts = score.starts.map { it * 60 / bpm }
        val end = (notes.maxOfOrNull { it.end } ?: return) + 0.12
        val id = ++playCount
        audio.player.stop()
        playing = true
        scope.launch {
            val pcm = withContext(work) { Synth.render(notes) }
            if (id != playCount) return@launch
            var over = false
            audio.player.play(pcm) { over = true }
            val began = currentTimeMillis()
            while (id == playCount && !over && currentTimeMillis() - began < (end + 2) * 1000) {
                val at = audio.player.position()
                if (at >= end) break
                onEvent(starts.indexOfLast { it <= at + 0.02 })
                delay(16)
            }
            onEvent(null)
            if (id == playCount) stopSound()
        }
    }

    fun stopSound() {
        playCount++
        playing = false
        audio.player.stop()
    }

    private fun rhythmSound(e: NoteExercise.Pick, score: Score): List<Note> {
        val beat = 60.0 / e.bpm
        val meter = score.meter ?: 4
        val start = meter * beat
        val clicks = (0 until meter + score.beats.roundToInt()).map { Note(if (it % meter == 0) ACCENT else CLICK, it * beat, it * beat + 0.1, 90, channel = 9) }
        return clicks + score.sound(e.bpm).map { it.copy(start = it.start + start, end = it.end + start) }
    }

    /** The question's sound, or the answer's once it is given. */
    fun replay() {
        val s = session ?: return
        when (val e = s.exercise) {
            is NoteExercise.Info -> e.score?.let { play(it) }
            is NoteExercise.Pick -> if (e.ear || s.verdict != null) e.sound?.let { if (e.rhythm) play(rhythmSound(e, it)) else play(it, e.bpm) }
            is NoteExercise.Play -> if (e.song || s.verdict != null) play(e.score, if (e.song) 108.0 else 100.0)
            is NoteExercise.Place -> if (s.verdict != null) play(Score.of(*e.targets.toTypedArray(), clef = e.clef))
            is NoteExercise.Pairs, is NoteExercise.Tap -> Unit
        }
    }

    // endregion

    // region lesson

    fun start(lesson: NoteLesson) {
        val make = NoteExercises(notation, random, guitar = settings().noteInstrument == NoteInstrument.GUITAR)
        session = NoteSession(lesson, lesson.build(make, random))
        open(Screen.NoteLesson)
        shown()
    }

    fun startReview() {
        if (state.items.isEmpty()) toast("Mach erst eine Lektion, dann gibt es etwas aufzufrischen") else start(course.review(state))
    }

    private fun shown() {
        val e = session?.exercise ?: return
        if (e is NoteExercise.Info || (e is NoteExercise.Pick && e.ear)) replay()
        // Without the keys on screen there is only the instrument to answer with.
        if (e is NoteExercise.Play && !settings().lessonKeys && !listening && e.score.events.all { it.notes.size <= 1 }) toggleListening()
    }

    /** Leaving the lesson or the sprint. */
    fun close() {
        stopSound()
        stopListening()
        job?.cancel()
        reader.close()
        session = null
        sprint = null
    }

    private fun judge(right: Boolean, title: String? = null, detail: String? = null, sound: Boolean = true) {
        val s = session ?: return
        if (s.verdict != null) return
        val e = s.exercise
        if (s.practice) {
            s.verdict = NoteVerdict(right, title ?: if (right) PRAISE.random(random) else "Noch nicht", detail ?: e.explain)
            if (sound) replay()
            return
        }
        s.counted = true
        for (item in e.items) if (item !in s.results) s.results[item] = right && NoteItems.noteOf(item)?.step !in s.missed
        if (right) {
            s.combo++
            s.bestCombo = maxOf(s.bestCombo, s.combo)
            s.solved++
        } else {
            s.combo = 0
            s.mistakes++
            // It comes back at the end - a test counts what it saw.
            if (s.lesson.kind != LessonKind.TEST) s.queue.add(e.again(random)) else s.solved++
        }
        val xp = if (right) 5 + minOf(s.combo, 5) else 1
        s.gained += xp
        save(progress().counted(right, xp).let { p -> if (right) p.copy(notes = p.notes.copy(climbed = p.notes.climbed + Climb.TASK)) else p })
        s.verdict = NoteVerdict(right, title ?: if (right) PRAISE.random(random) else "Noch nicht", detail ?: e.explain)
        if (sound) replay()
    }

    /** From the page to read, or from the verdict, to what comes next. */
    fun next() {
        val s = session ?: return
        if (s.looking != null) {
            look(1)
            return
        }
        if (s.done || (!s.counted && s.exercise !is NoteExercise.Info)) return
        stopSound()
        if (s.index + 1 >= s.queue.size) {
            finish(s)
            return
        }
        s.clearExercise()
        s.counted = false
        s.index++
        shown()
    }

    /** Wipes the answer: the exercise can be tried once more, for practice. */
    fun reset() {
        val s = session ?: return
        if (s.done) return
        job?.cancel()
        stopSound()
        s.clearExercise()
        shown()
    }

    /** To the exercise before ([by] = -1) or after, as far as the lesson has come. */
    fun look(by: Int) {
        val s = session ?: return
        val at = (s.looking ?: s.index) + by
        if (s.done || at !in 0..s.index) return
        s.looking = at.takeIf { it < s.index }
        reset()
    }

    /** Gives up on the exercise and shows the answer. */
    fun skip() {
        if (session?.exercise is NoteExercise.Info) next() else judge(false, "So wäre es richtig")
    }

    private fun finish(s: NoteSession) {
        stopListening()
        val passed = s.lesson.kind != LessonKind.TEST || s.mistakes <= NoteCourse.TEST_MISTAKES
        s.stars = when {
            !passed -> 0
            s.mistakes == 0 -> 3
            s.mistakes <= 2 -> 2
            else -> 1
        }
        s.seconds = ((currentTimeMillis() - s.started) / 1000).toInt()
        var p = progress()
        // Each thing gets one grade per lesson, however often it was asked.
        val items = s.results.entries.fold(p.notes.items) { map, (item, right) -> map + (item to Fsrs.review(map[item], if (right) Grade.GOOD else Grade.AGAIN, currentTimeMillis())) }
        var notes = p.notes.copy(items = items)
        if (passed) {
            val bonus = 10 * s.stars
            s.gained += bonus
            p = p.copy(totalXp = p.totalXp + bonus)
            notes = course.finish(s.lesson.id, s.stars, notes)
        }
        save(p.copy(notes = notes))
        s.done = true
        if (passed) play(listOf(60, 64, 67, 72).mapIndexed { i, n -> Note(n + 12, i * 0.09, 0.9, 80) })
    }

    // endregion

    // region answers

    fun pick(option: Int) {
        val s = session ?: return
        val e = s.exercise as? NoteExercise.Pick ?: return
        if (s.verdict != null || option !in e.options.indices) return
        s.picked = option
        // One has just heard the question; a second time would only be in the way.
        judge(option == e.right, sound = !(e.ear && option == e.right))
    }

    /** A key or fret for the written [pitch]; [soft] = from the microphone, where slips happen. */
    fun press(pitch: Int, soft: Boolean = false) {
        val s = session ?: return
        val e = s.exercise as? NoteExercise.Play ?: return
        if (s.verdict != null) return
        if (!soft) play(listOf(Note(pitch + transpose(e.score.clef), 0.0, 0.6, 95)))
        val wanted = e.score.events[s.position].notes
        val name = { p: Int -> nameLike(p, wanted) }
        s.wrongKey = null
        val hit = wanted.firstOrNull { (if (soft) it.pitch % 12 == pitch % 12 else it.pitch == pitch) && it.pitch !in s.struck }
        if (hit != null) {
            s.hint = null
            s.struck.add(hit.pitch)
            if (s.struck.size < wanted.size) return
            advance(s, e, silent = soft)
            return
        }
        if (pitch in s.struck) return
        if (wanted.any { it.pitch % 12 == pitch % 12 } && !s.octaveForgiven) {
            s.octaveForgiven = true
            s.hint = "Richtiger Ton, falsche Oktave – such ihn ${if (wanted.minOf { it.pitch } > pitch) "höher" else "tiefer"}"
            return
        }
        s.wrongKey = pitch
        wanted.filter { it.pitch !in s.struck }.forEach { if (it.step !in s.missed) s.missed.add(it.step) }
        if (e.score.events.size == 1) {
            judge(false, "Das war ${name(pitch)}", sound = false)
        } else {
            s.slips++
            s.hint = "Das war ${name(pitch)}"
        }
    }

    private var NoteSession.slips: Int
        get() = pairSlips
        set(value) {
            pairSlips = value
        }

    /** Names a key the way its neighbours in the exercise are written. */
    private fun nameLike(pitch: Int, wanted: List<StaffNote>): String {
        val flat = wanted.any { it.alter < 0 }
        val natural = (0..69).map(::StaffNote).firstOrNull { it.pitch == pitch }
        return (natural ?: (0..69).map { StaffNote(it, if (flat) -1 else 1) }.first { it.pitch == pitch }).name(notation)
    }

    private fun advance(s: NoteSession, e: NoteExercise.Play, silent: Boolean) {
        s.struck.clear()
        var at = s.position + 1
        while (at < e.score.events.size && e.score.events[at].isRest) at++
        s.position = at
        if (at < e.score.events.size) return
        val notes = e.score.events.count { !it.isRest }
        val clean = s.slips * 5 <= notes
        val detail = when {
            notes == 1 -> e.explain
            s.slips == 0 -> "Kein einziger Fehlgriff."
            s.slips == 1 -> "Ein Fehlgriff auf $notes Noten."
            else -> "${s.slips} Fehlgriffe auf $notes Noten."
        }
        // The key just played sounds already.
        judge(clean, title = if (clean) null else "Durchgekommen – nochmal sauberer", detail = detail, sound = false)
        if (silent) heard = null
    }

    /** Puts a note on the staff or takes it away again; a single one just moves. */
    fun place(step: Int) {
        val s = session ?: return
        val e = s.exercise as? NoteExercise.Place ?: return
        if (s.verdict != null) return
        val adding = step !in s.placed
        if (e.targets.size == 1) s.placed.clear()
        if (adding) {
            if (s.placed.size >= e.targets.size) s.placed.removeAt(0)
            s.placed.add(step)
            // Its sound would give a single note away to a good ear; a chord is meant to be built by ear too.
            if (e.targets.size > 1) play(Score.of(*s.placed.sorted().map { StaffNote(it) }.toTypedArray(), clef = e.clef))
        } else {
            s.placed.remove(step)
        }
    }

    fun checkPlaced() {
        val s = session ?: return
        val e = s.exercise as? NoteExercise.Place ?: return
        if (s.placed.size != e.targets.size) return
        val steps = s.placed.toSet()
        val right = if (e.anyOctave) steps.map { it.mod(7) }.toSet() == e.targets.map { it.letter }.toSet() else steps == e.targets.map { it.step }.toSet()
        val detail = when {
            right && e.anyOctave -> StaffNote(s.placed[0]).let { "${it.fullName(notation)} liegt ${e.clef.describe(it)}." }
            !right && e.targets.size == 1 -> "Das wäre ein ${StaffNote(s.placed[0]).name(notation)}. ${e.explain}"
            else -> e.explain
        }
        judge(right, detail = detail)
    }

    fun pairLeft(index: Int) {
        val s = session ?: return
        val e = s.exercise as? NoteExercise.Pairs ?: return
        if (index in s.matched || s.verdict != null) return
        s.left = index
        s.mismatch = null
        play(e.pairs[index].second)
        match(s, e)
    }

    /** [index] counts the pairs, not the places on the right. */
    fun pairRight(index: Int) {
        val s = session ?: return
        val e = s.exercise as? NoteExercise.Pairs ?: return
        if (index in s.matched || s.verdict != null) return
        s.right = index
        s.mismatch = null
        match(s, e)
    }

    private fun match(s: NoteSession, e: NoteExercise.Pairs) {
        val l = s.left ?: return
        val r = s.right ?: return
        s.left = null
        s.right = null
        if (l != r) {
            s.pairSlips++
            s.mismatch = l to r
            if (!s.practice) s.results[e.pairs[l].first] = false
            return
        }
        s.matched.add(l)
        if (s.matched.size == e.pairs.size) judge(s.pairSlips <= 1, detail = if (s.pairSlips == 0) "Alle auf Anhieb." else "Verwechselt: ${s.pairSlips}×", sound = false)
    }

    // endregion

    // region rhythm

    fun startTapping() {
        val s = session ?: return
        val e = s.exercise as? NoteExercise.Tap ?: return
        if (s.verdict != null) return
        stopListening()
        s.taps.clear()
        s.tapResult = null
        val beat = 60.0 / e.bpm
        val meter = e.score.meter ?: 4
        val total = meter + e.score.beats.roundToInt()
        val clicks = (0 until total).map { Note(if (it % meter == 0) ACCENT else CLICK, it * beat, it * beat + 0.1, if (it < meter) 110 else 80, channel = 9) } +
            // Silence at the end, so the clock runs on until the last bar is over.
            Note(CLICK, total * beat, total * beat + 0.1, 0, channel = 9)
        s.tapTime = -meter * beat
        if (!live) return
        job?.cancel()
        val id = ++playCount
        playing = true
        job = scope.launch {
            val pcm = withContext(work) { Synth.render(clicks) }
            if (id != playCount) return@launch
            audio.player.play(pcm)
            // The clock is the sound as it is heard, so a slow output does not make every tap late.
            val end = total * beat + 0.15
            val began = currentTimeMillis()
            while (id == playCount && session === s && audio.player.position() < end && currentTimeMillis() - began < (end + 2) * 1000) {
                s.tapTime = audio.player.position() - meter * beat
                delay(16)
            }
            if (id != playCount || session !== s) return@launch
            playing = false
            finishTapping()
        }
    }

    fun tap(now: Double? = null) {
        val s = session ?: return
        val e = s.exercise as? NoteExercise.Tap ?: return
        if (s.tapTime == null || s.verdict != null) return
        val meter = e.score.meter ?: 4
        val at = now ?: (audio.player.position() - meter * 60.0 / e.bpm)
        // Tapping along while it counts in is fine and does not count.
        if (at > -60.0 / e.bpm * 0.4) s.taps.add(at)
    }

    fun finishTapping() {
        val s = session ?: return
        val e = s.exercise as? NoteExercise.Tap ?: return
        val result = RhythmCheck.check(e.score, e.bpm, s.taps.toList())
        s.tapResult = result
        s.tapTime = null
        val detail = when {
            s.taps.isEmpty() -> "Kein Tipp angekommen. Nach dem Vorzählen bei jeder Note einmal tippen."
            result.right && result.extra == 0 && result.hits.all { it } -> "Alle ${result.hits.size} Noten getroffen."
            else -> "${result.hits.count { it }} von ${result.hits.size} getroffen" + (if (result.extra > 0) ", ${result.extra} zu viel" else "") + "."
        }
        judge(result.right, title = if (result.right) null else "Nicht ganz im Takt", detail = detail, sound = false)
    }

    // endregion

    // region microphone

    fun toggleListening() {
        if (listening) {
            stopListening()
            return
        }
        microphone { granted ->
            when {
                !granted -> toast("Ohne Mikrofon-Erlaubnis kann Widder nicht zuhören")
                !audio.recorder.listen() -> toast("Kein Mikrofon gefunden")
                else -> {
                    listening = true
                    stopSound()
                    scope.launch { listen() }
                }
            }
        }
    }

    fun stopListening() {
        if (!listening) return
        listening = false
        heard = null
        audio.recorder.stop()
    }

    /** Looks about 40 times a second, for the lesson or for the reader. */
    private suspend fun listen() {
        val recorder = audio.recorder
        val ear = NoteEar(recorder.sampleRate, settings().practice.tuning, QUIET)
        val frame = FloatArray(ear.frameSize)
        var held = 0
        var deafUntil = 0L
        while (listening) {
            val n = recorder.latest(frame)
            val e = session?.exercise as? NoteExercise.Play
            val waiting = reader.reading?.note != null || (e != null && session?.verdict == null)
            // What Widder plays itself is not an answer.
            if (!waiting || (playing && audio.player.isPlaying)) {
                if (playing) deafUntil = currentTimeMillis() + AFTER_SOUND
                ear.reset()
                heard = null
                delay(25)
                continue
            }
            if (currentTimeMillis() < deafUntil) {
                delay(25)
                continue
            }
            withContext(work) { ear.hear(frame, n) }
            if (!listening) break
            val shift = if (reader.reading != null) -reader.octave else transpose(e!!.score.clef)
            heard = ear.pitch?.let { it - shift }
            heardCents = ear.cents
            if (reader.reading != null) reader.hear(ear) else session?.takeIf { it.verdict == null }?.let { s ->
                val wanted = e!!.score.events[s.position].notes.filter { it.pitch !in s.struck }
                val pitch = ear.pitch
                // Any octave will do here: the lesson is about the name.
                val hit = wanted.firstOrNull { ear.hears(it.pitch + shift) } ?: wanted.firstOrNull { ear.fresh && pitch!! % 12 == (it.pitch + shift) % 12 }
                held = if (hit == null && ear.fresh && pitch != null) held + 1 else 0
                if (hit != null) {
                    ear.take(pitch?.takeIf { it % 12 == (hit.pitch + shift) % 12 } ?: (hit.pitch + shift))
                    press(hit.pitch, soft = true)
                } else if (held == LONG_WRONG) {
                    // Held for a while: meant that way. It is noted, but nobody is stopped by a noisy room.
                    s.hint = "Ich höre ${nameLike(pitch!! - shift, wanted)}"
                    wanted.forEach { if (it.step !in s.missed) s.missed.add(it.step) }
                }
            }
            delay(25)
        }
    }

    // endregion

    // region sprint

    fun startSprint() {
        val items = course.sprintNotes(state)
        val s = NoteSprint(items, currentTimeMillis() + NoteSprint.SECONDS * 1000L)
        s.item = items.random(random)
        val again = sprint != null
        sprint = s
        if (!again) open(Screen.NoteSprint)
        if (!live) return
        job?.cancel()
        job = scope.launch {
            while (sprint === s && !s.done) {
                s.left = (s.ends - currentTimeMillis()).coerceAtLeast(0)
                if (s.left == 0L) endSprint()
                delay(50)
            }
        }
    }

    /** [letter] 0 = C ... 6 = B. */
    fun sprintAnswer(letter: Int) {
        val s = sprint ?: return
        if (s.done) return
        val note = NoteItems.noteOf(s.item)!!
        val right = note.letter == letter
        s.flash = letter to right
        if (!right) {
            s.wrong++
            s.slips[s.item] = (s.slips[s.item] ?: 0) + 1
            return
        }
        s.right++
        play(Score.of(note, clef = NoteItems.clefOf(s.item), value = widder.music.NoteValue.QUARTER), bpm = 180.0)
        s.item = s.items.filter { it != s.item }.random(random)
    }

    fun endSprint() {
        val s = sprint ?: return
        if (s.done) return
        s.done = true
        val score = s.score
        s.record = score > state.sprintBest
        val p = progress()
        if (s.right + s.wrong == 0) return
        save(p.copy(notes = p.notes.copy(sprintBest = maxOf(score, p.notes.sprintBest))).counted(s.right >= s.wrong, score))
    }

    // endregion

    /** A letter on the computer's keyboard: names the note or plays it; ⇧ makes it sharp. */
    fun type(char: Char, shift: Boolean): Boolean {
        val upper = char.uppercaseChar()
        val letter = when (upper) {
            in 'A'..'G' -> "CDEFGAB".indexOf(upper)
            'H' -> 6
            else -> return false
        }
        sprint?.let {
            sprintAnswer(letter)
            return true
        }
        if (reader.reading != null) return reader.type(letter, shift)
        val s = session ?: return false
        if (s.done || s.verdict != null) return false
        when (val e = s.exercise) {
            is NoteExercise.Play -> {
                val target = e.score.events[s.position].notes.firstOrNull { it.pitch !in s.struck } ?: return false
                // The letter says the name; the octave is the written one.
                val typed = (-1..1).map { StaffNote(letter + 7 * (target.octave + it), if (shift) 1 else 0) }.minBy { kotlin.math.abs(it.pitch - target.pitch) }
                press(typed.pitch)
                return true
            }
            is NoteExercise.Pick -> {
                val name = StaffNote(28 + letter, if (shift) 1 else 0).name(notation)
                val index = e.options.indexOfFirst { it.text == name }
                if (index < 0) return false
                pick(index)
                return true
            }
            else -> return false
        }
    }

    fun onKey(key: KeyCommand): Boolean {
        sprint?.let {
            if (key == KeyCommand.ENTER && it.done) startSprint() else return false
            return true
        }
        reader.reading?.let { r ->
            val station = r.station
            if (station != null) {
                when (key) {
                    KeyCommand.SPACE -> if (playing) stopSound() else reader.playPart()
                    KeyCommand.REPLAY -> reader.playPart()
                    KeyCommand.BACKSPACE -> if (r.played > 0) reader.restart() else return false
                    KeyCommand.ENTER -> when {
                        r.earOnly && r.phase == ReadingPhase.SOLVED -> reader.proceed()
                        r.done -> {
                            val next = if (r.earnedStars > 0) playCourse.nextAfter(station.id) else null
                            if (r.earOnly) reader.startEarStation(next ?: station) else reader.startStation(next ?: station)
                        }
                        else -> return false
                    }
                    else -> return false
                }
                return true
            }
            when (key) {
                KeyCommand.SPACE -> if (r.phase == ReadingPhase.EAR) reader.playPart() else reader.reveal()
                KeyCommand.REPLAY -> reader.playPart()
                KeyCommand.BACKSPACE -> if (r.played > 0) reader.restart() else return false
                KeyCommand.ENTER -> if (r.done) reader.start(r.piece) else return false
                else -> return false
            }
            return true
        }
        val s = session ?: return false
        if (s.done) return false
        val e = s.exercise
        when (key) {
            KeyCommand.LEFT -> look(-1)
            KeyCommand.RIGHT -> look(1)
            KeyCommand.BACKSPACE -> reset()
            KeyCommand.ENTER -> when {
                s.verdict != null || e is NoteExercise.Info -> next()
                e is NoteExercise.Place && (!s.practice || s.placed.size == e.targets.size) -> checkPlaced()
                s.practice -> next()
                e is NoteExercise.Tap && s.tapTime == null -> startTapping()
                else -> return false
            }
            KeyCommand.SPACE -> when {
                e is NoteExercise.Tap && s.verdict == null -> if (s.tapTime == null) startTapping() else tap()
                else -> replay()
            }
            KeyCommand.REPLAY -> replay()
            KeyCommand.ONE -> pick(0)
            KeyCommand.TWO -> pick(1)
            KeyCommand.THREE -> pick(2)
            KeyCommand.FOUR -> pick(3)
            else -> return false
        }
        return true
    }

    companion object {
        /** Drum sounds of [Synth]: the kick for the one, a tick for the others. */
        private const val ACCENT = 36
        private const val CLICK = 42

        /** Looks (25 ms and up) a wrong pitch has to stay to be mentioned. */
        private const val LONG_WRONG = 9

        /** The end of its own sound still hangs in the room and in the microphone's buffer that long, in ms. */
        private const val AFTER_SOUND = 200L

        /** An unplugged guitar at arm's length from a phone is quiet. */
        private const val QUIET = 0.004f
        private val PRAISE = listOf("Richtig!", "Sauber!", "Stark!", "Genau!", "Sitzt!", "Passt!")
    }
}

/** Guessing does not pay: every slip costs one. */
val NoteSprint.score: Int get() = (right - wrong).coerceAtLeast(0)

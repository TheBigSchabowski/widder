package widder.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import widder.audio.NoteEar
import widder.core.Climb
import widder.core.Fsrs
import widder.core.Grade
import widder.core.NoteInstrument
import widder.core.NoteItems
import widder.core.PlayCourse
import widder.core.PlayStation
import widder.core.Progress
import widder.core.ReadingMode
import widder.core.ReadingPiece
import widder.core.Settings
import widder.core.counted
import widder.core.currentTimeMillis
import widder.music.Clef
import widder.music.KeySignature
import widder.music.Notation
import widder.music.Score
import widder.music.StaffNote
import kotlin.math.abs
import kotlin.random.Random

/** What the part at hand is played from; [SOLVED] = it is done and shown for a moment. */
enum class ReadingPhase { NOTES, EAR, SOLVED }

/** Something to be happy about; [big] with confetti. */
class Cheer(val text: String, val big: Boolean)

/** Playing one piece from the page or by ear, optionally as a guided [station] on the play or ear-only path. */
class Reading(
    val piece: ReadingPiece,
    val mode: ReadingMode,
    score: Score,
    parts: List<IntRange>,
    val station: PlayStation? = null,
    /** Third path mode: hear the phrase without notation, play it back, then reveal the staff until the user taps Weiter. */
    val earOnly: Boolean = false,
    /** When true, the written note durations are checked strictly against [bpm] during [ReadingPhase.NOTES]. */
    val strictRhythm: Boolean = false,
    val bpm: Double = 92.0,
) {
    var score by mutableStateOf(score)
    /** Counts the pages, so the screen knows a new one from the old. */
    var page by mutableIntStateOf(0)
    var position by mutableIntStateOf(0)

    /** The score in parts to hear and play one by one; with [ReadingMode.NOTES] it is one. */
    var parts by mutableStateOf(parts)
    var part by mutableIntStateOf(0)
    var phase by mutableStateOf(if (mode == ReadingMode.NOTES) ReadingPhase.NOTES else ReadingPhase.EAR)
    val range: IntRange get() = parts[part]

    /** The part at hand as a score of its own. */
    val shown: Score get() = if (parts.size == 1) score else score.copy(events = score.events.slice(range), pickup = if (part == 0) score.pickup else 0.0)

    /** The event that sounds while Widder plays, counted in [shown]. */
    var sounding by mutableStateOf<Int?>(null)

    /** Ever new melodies to repeat: three lives, and they get longer. */
    val echo: Boolean get() = mode == ReadingMode.EAR && piece.song == null
    var lives by mutableIntStateOf(LIVES)

    /** Melodies repeated with at most one slip. */
    var melodies by mutableIntStateOf(0)
    var slips = 0

    /** Places on this page that did not go right at once. */
    val missed = mutableStateListOf<Int>()

    /** The wrong note just played, as it would be written, and what to say about it. */
    var ghost by mutableStateOf<StaffNote?>(null)
    var hint by mutableStateOf<String?>(null)

    /** Which note it is and where it lies is shown. */
    var revealed by mutableStateOf(false)
    var octaveSaid = false
    var wrongHere = 0

    var played by mutableIntStateOf(0)
    var clean by mutableIntStateOf(0)
    var streak by mutableIntStateOf(0)
    var bestStreak by mutableIntStateOf(0)
    var done by mutableStateOf(false)

    /** True when the end of a piece/station was reached normally (not aborted via "Fertig"). */
    var completed by mutableStateOf(false)

    /** Stars awarded for a finished play-path or ear-path station (0..3; 0 means failed test or aborted). */
    var earnedStars by mutableIntStateOf(0)

    /** Strict rhythm timing state for the current phrase (reset on each new phrase). */
    var rhythmAnchorMs by mutableStateOf<Long?>(null)
    var rhythmBeatStartMs by mutableStateOf<Long?>(null)
    var prevNotePos by mutableIntStateOf(-1)
    var rhythmSlips by mutableIntStateOf(0)
    var rhythmFeedback by mutableStateOf<String?>(null)

    /** Metres climbed since the start. */
    var meters by mutableIntStateOf(0)
    var cheer by mutableStateOf<Cheer?>(null)

    /** The note to play now, as written. */
    val note: StaffNote? get() = if (done || phase == ReadingPhase.SOLVED) null else score.events.getOrNull(position)?.notes?.firstOrNull()

    /** How often each note was asked from the page and went wrong. */
    val asked = mutableMapOf<StaffNote, Int>()
    val wrong = mutableMapOf<StaffNote, Int>()

    /** How far the right notes were off, in cents. */
    val cents = mutableListOf<Int>()

    /** The time from the first note to the last. */
    var began = 0L
    var latest = 0L
    var gained by mutableIntStateOf(0)

    /** What is already counted for the day. */
    var settledPlayed = 0
    var settledClean = 0
    var settledMeters by mutableIntStateOf(0)

    val share: Int get() = if (played == 0) 0 else 100 * clean / played
    val perMinute: Int get() = if (played < 2 || latest <= began) 0 else ((played - 1) * 60_000L / (latest - began)).toInt()

    /** How far the guitar is off as a whole, once that can be told. */
    val detuned: Int? get() = cents.takeIf { it.size >= 6 }?.sorted()?.let { it[it.size / 2] }?.takeIf { abs(it) >= 15 }

    companion object {
        const val LIVES = 3
    }
}

/**
 * Shows or plays notes and waits until each is played on the guitar or piano - heard through the
 * microphone, or tapped on the screen.
 */
class NoteReader(
    private val random: Random,
    private val notation: () -> Notation,
    private val settings: () -> Settings,
    private val progress: () -> Progress,
    private val save: (Progress) -> Unit,
    private val listen: () -> Unit,
    private val stopListening: () -> Unit,
    /** Plays a score at a tempo, moved by semitones, and tells which event sounds. */
    private val sound: (Score, Double, Int, (Int?) -> Unit) -> Unit,
    private val silence: () -> Unit,
    private val playCourse: () -> PlayCourse,
    /** Injectable clock so strict rhythm checks can be unit-tested deterministically. */
    private val now: () -> Long = ::currentTimeMillis,
) {
    var reading by mutableStateOf<Reading?>(null)
        private set

    // Guards against a ringing string carrying across a phrase/phase boundary into the next note.
    private var earResetPending = false
    private var pauseEarUntil = 0L

    private fun pauseEar(ms: Long = 320L) {
        earResetPending = true
        pauseEarUntil = now() + ms
    }

    val onPiano: Boolean get() = settings().readingInstrument == NoteInstrument.PIANO

    /** Guitar music is written an octave above its sound. */
    val octave: Int get() = if (onPiano) 0 else 12

    /** All the metres, those of now included. */
    val height: Int get() = progress().notes.climbed + (reading?.let { it.meters - it.settledMeters } ?: 0)

    fun best(piece: ReadingPiece, mode: ReadingMode): Int? = progress().notes.readingBest[bestKey(piece, mode)]

    private fun bestKey(piece: ReadingPiece, mode: ReadingMode) = if (mode == ReadingMode.NOTES) piece.id else "${piece.id}:${mode.name}"

    fun start(piece: ReadingPiece) {
        settle()
        val mode = settings().readingMode
        begin(piece, mode, if (mode == ReadingMode.EAR && piece.song == null) piece.echo(random, FIRST_MELODY) else piece.page(random))
    }

    /** Starts a guided [station] from the dark play path on the real instrument. */
    fun startStation(station: PlayStation) {
        settle()
        val s = settings()
        val score = station.build(random)
        val mode = if (s.playPathListenFirst) ReadingMode.BOTH else ReadingMode.NOTES
        val bpm = s.playPathBpm?.toDouble() ?: station.bpm
        begin(station.toPiece(score), mode, score, station, earOnly = false, strictRhythm = s.playPathStrictRhythm, bpm = bpm)
    }

    /** Starts a guided [station] in the third (ear-only) game path: hear first, reveal notation after. */
    fun startEarStation(station: PlayStation) {
        settle()
        val score = station.build(random)
        begin(station.toPiece(score), ReadingMode.EAR, score, station, earOnly = true, strictRhythm = false, bpm = station.bpm)
    }

    /** From the top again: the same notes, or a new first melody to repeat. */
    fun restart() {
        val r = reading ?: return
        if (r.echo) return start(r.piece)
        settle()
        silence()
        begin(r.piece, r.mode, r.score, r.station, earOnly = r.earOnly, strictRhythm = r.strictRhythm, bpm = r.bpm)
    }

    private fun begin(
        piece: ReadingPiece,
        mode: ReadingMode,
        score: Score,
        station: PlayStation? = null,
        earOnly: Boolean = false,
        strictRhythm: Boolean = false,
        bpm: Double = if (piece.song != null) 104.0 else 92.0,
    ) {
        val parts = if (station != null && (mode == ReadingMode.BOTH || earOnly)) {
            val groupBars = if (earOnly) station.earPhraseBars else station.phraseBars
            val bars = score.bars
            score.events.indices.groupBy { bars[it] / groupBars }.values.map { it.first()..it.last() }
        } else {
            partsOf(piece, mode, score)
        }
        val r = Reading(piece, mode, score, parts, station, earOnly = earOnly, strictRhythm = strictRhythm, bpm = bpm)
        reading = r
        pauseEar(0L)
        skipRests(r)
        listen()
        if (mode != ReadingMode.NOTES) playPart()
    }

    private fun partsOf(piece: ReadingPiece, mode: ReadingMode, score: Score) =
        if (mode == ReadingMode.NOTES || (mode == ReadingMode.EAR && piece.song == null)) listOf(score.events.indices) else piece.phrases(score)

    /** Back to what there is to play. */
    fun choose() {
        settle()
        silence()
        stopListening()
        reading = null
    }

    /** To hear the part at hand: the melody to repeat, or how the notes go. */
    fun playPart() {
        val r = reading ?: return
        if (r.done) return
        sound(r.shown, r.bpm, -octave) { r.sounding = it }
    }

    /** One look of the [ear] while a note is awaited. */
    fun hear(ear: NoteEar) {
        if (earResetPending) {
            ear.reset()
            earResetPending = false
        }
        if (now() < pauseEarUntil) return
        val r = reading ?: return
        val pitch = (r.note ?: return).pitch - octave
        if (ear.hears(pitch)) {
            if (ear.pitch == pitch) r.cents += ear.cents
            ear.take(pitch)
            right(r)
        } else {
            ear.other()?.let { judge(it + octave) }
        }
    }

    /** Tapped on the screen or typed. */
    fun press(pitch: Int) {
        val r = reading ?: return
        val note = r.note ?: return
        sound(Score.of(if (pitch == note.pitch) note else spell(pitch, r.score.key), value = widder.music.NoteValue.QUARTER), 100.0, -octave) {}
        judge(pitch)
    }

    private fun judge(pitch: Int) {
        val r = reading ?: return
        val note = r.note ?: return
        if (pitch == note.pitch) return right(r)
        val higher = if (note.pitch > pitch) "höher" else "tiefer"
        if (pitch.mod(12) == note.pitch.mod(12)) {
            // Once more the same: nobody shall be stuck on an octave.
            if (r.octaveSaid) {
                miss(r)
                return right(r)
            }
            r.octaveSaid = true
            r.ghost = note.copy(step = note.step + 7 * ((pitch - note.pitch) / 12))
            r.hint = "Richtiger Ton, falsche Oktave – such ihn $higher"
            return
        }
        miss(r)
        r.wrongHere++
        val ghost = spell(pitch, r.score.key)
        r.ghost = ghost
        // By ear one wants to find it oneself: the direction comes with the second slip.
        r.hint = "Das war ${ghost.name(notation())} – " + if (r.phase == ReadingPhase.EAR && r.wrongHere == 1) "hör in dich rein" else "such $higher"
    }

    /** The note went wrong or needed help; counted once per place. */
    private fun miss(r: Reading) {
        if (r.position in r.missed) return
        r.missed += r.position
        r.streak = 0
        r.slips++
        if (r.phase == ReadingPhase.NOTES) r.note?.let { r.wrong[it] = (r.wrong[it] ?: 0) + 1 }
    }

    /** Shows the note and where it lies. That does not count as read - only the first of a melody is free. */
    fun reveal() {
        val r = reading ?: return
        if (r.note == null || r.revealed) return
        r.revealed = true
        if (r.phase == ReadingPhase.NOTES || r.position != firstOf(r)) miss(r)
    }

    /** The first note to play of the part at hand. */
    fun firstOf(r: Reading): Int = r.range.firstOrNull { !r.score.events[it].isRest } ?: r.range.first

    private fun right(r: Reading) {
        val t = now()
        if (r.played == 0) r.began = t
        r.latest = t
        // Check written note duration relative to the previous note when strict rhythm mode is active.
        if (r.strictRhythm && r.phase == ReadingPhase.NOTES) {
            if (r.prevNotePos < 0) {
                r.rhythmAnchorMs = t
                r.rhythmBeatStartMs = t
                r.prevNotePos = r.position
                r.rhythmFeedback = "Im Takt – los geht's (${r.bpm.toInt()} BPM)"
            } else {
                if (r.position !in r.missed) {
                    val expectedBeats = r.score.starts[r.position] - r.score.starts[r.prevNotePos]
                    val expectedSec = expectedBeats * (60.0 / r.bpm)
                    val actualSec = (t - (r.rhythmAnchorMs ?: t)) / 1000.0
                    val tolerance = maxOf(0.18, minOf(0.32, expectedSec * 0.30))
                    when {
                        actualSec < expectedSec - tolerance -> {
                            r.rhythmSlips++
                            miss(r)
                            r.rhythmFeedback = "Zu früh! ${durationName(r.score.events[r.prevNotePos])} abwarten"
                        }
                        actualSec > expectedSec + tolerance -> {
                            r.rhythmSlips++
                            miss(r)
                            r.rhythmFeedback = "Zu spät! Im Takt (${r.bpm.toInt()} BPM) bleiben"
                        }
                        else -> r.rhythmFeedback = "Im Takt!"
                    }
                }
                // Re-anchor after every accepted note so one slip does not cascade through the whole piece.
                r.rhythmAnchorMs = t
                r.prevNotePos = r.position
            }
        }
        if (r.phase == ReadingPhase.NOTES) r.note?.let { r.asked[it] = (r.asked[it] ?: 0) + 1 }
        r.played++
        val clean = r.position !in r.missed
        if (clean) {
            r.clean++
            r.streak++
            r.bestStreak = maxOf(r.bestStreak, r.streak)
        }
        climb(r, if (!clean) Climb.SLOW_NOTE else if (r.streak >= Climb.DOUBLE_FROM) 2 * Climb.NOTE else Climb.NOTE)
        r.position++
        skipRests(r)
        r.ghost = null
        r.hint = null
        r.revealed = false
        r.octaveSaid = false
        r.wrongHere = 0
        if (r.position > r.range.last) partDone(r)
    }

    private fun durationName(event: widder.music.ScoreEvent): String {
        val base = event.value.label
        return if (event.dotted) "punktierte $base" else base
    }

    private fun resetRhythmPhrase(r: Reading) {
        r.prevNotePos = -1
        r.rhythmAnchorMs = null
        r.rhythmBeatStartMs = null
        r.rhythmFeedback = null
    }

    private fun climb(r: Reading, meters: Int) {
        val before = height
        r.meters += meters
        val reached = Climb.reached(before, before + meters)
        if (reached != null) r.cheer = Cheer(reached, big = true)
        else if (r.streak == Climb.DOUBLE_FROM) r.cheer = Cheer("${r.streak}er-Serie! Ab jetzt doppelte Höhe", big = false)
        else if (r.streak > 0 && r.streak % 25 == 0) r.cheer = Cheer("${r.streak}er-Serie!", big = false)
    }

    private fun partDone(r: Reading) {
        when {
            // One page after the other, without a break.
            r.mode == ReadingMode.NOTES -> proceed()
            // Heard and played: now the same from the page.
            r.phase == ReadingPhase.EAR && r.mode == ReadingMode.BOTH -> {
                r.phase = ReadingPhase.NOTES
                r.position = r.range.first
                r.missed.removeAll { it in r.range }
                resetRhythmPhrase(r)
                pauseEar()
                skipRests(r)
            }
            else -> {
                if (r.slips <= 1) {
                    r.melodies++
                    if (r.echo) climb(r, 2 * Climb.NOTE)
                } else if (r.echo) r.lives--
                r.phase = ReadingPhase.SOLVED
                settle()
            }
        }
    }

    /** On to the next part or page, or to the end. */
    fun proceed() {
        val r = reading ?: return
        if (r.done || (r.mode != ReadingMode.NOTES && r.phase != ReadingPhase.SOLVED)) return
        r.slips = 0
        if (r.lives <= 0) return finish()
        if (r.part < r.parts.lastIndex) {
            r.part++
        } else {
            if (r.piece.song != null) {
                r.completed = true
                return finish()
            }
            settle()
            val last = r.score.events.last().notes.firstOrNull()
            r.score = if (r.echo) r.piece.echo(random, (FIRST_MELODY + r.melodies / 2).coerceAtMost(LONGEST_MELODY)) else r.piece.page(random, last, r.wrong)
            r.part = 0
            r.parts = partsOf(r.piece, r.mode, r.score)
            r.missed.clear()
            r.page++
        }
        r.position = r.range.first
        resetRhythmPhrase(r)
        pauseEar()
        skipRests(r)
        if (r.mode != ReadingMode.NOTES) {
            r.phase = ReadingPhase.EAR
            playPart()
        }
    }

    private fun skipRests(r: Reading) {
        while (r.score.events.getOrNull(r.position)?.isRest == true) r.position++
    }

    /** Ends with the result; with nothing played there is none. */
    fun finish() {
        val r = reading ?: return
        if (r.played == 0) return choose()
        settle()
        silence()
        stopListening()
        r.done = true
        // Only what the course has already asked is remembered: new notes are its business.
        val now = currentTimeMillis()
        var p = progress()
        val items = r.asked.keys.fold(p.notes.items) { map, note ->
            val item = NoteItems.note(note.toString(), Clef.TREBLE)
            val old = map[item] ?: return@fold map
            map + (item to Fsrs.review(old, if ((r.wrong[note] ?: 0) * 4 > r.asked.getValue(note)) Grade.AGAIN else Grade.GOOD, now))
        }
        var notes = if (items != p.notes.items) p.notes.copy(items = items) else p.notes
        // Award station stars and bonus XP only when the station was played all the way through.
        val station = r.station
        if (station != null && r.completed) {
            val course = playCourse()
            val stars = course.starsFor(r.share, station.kind)
            r.earnedStars = stars
            if (stars > 0) {
                val bonus = 10 * stars
                r.gained += bonus
                p = p.copy(totalXp = p.totalXp + bonus)
                notes = if (r.earOnly) course.finishEar(station.id, stars, notes) else course.finish(station.id, stars, notes)
            }
        }
        if (notes != p.notes || (station != null && r.earnedStars > 0)) save(p.copy(notes = notes))
    }

    /** Counts what was played since the last time: two XP for each note right at once. */
    fun settle() {
        val r = reading ?: return
        val played = r.played - r.settledPlayed
        if (played == 0) return
        val clean = r.clean - r.settledClean
        val meters = r.meters - r.settledMeters
        r.settledPlayed = r.played
        r.settledClean = r.clean
        val xp = 2 * clean + (played - clean)
        r.gained += xp
        val p = progress().counted(clean * 2 >= played, xp)
        val key = bestKey(r.piece, r.mode)
        val best = maxOf(if (r.echo) r.melodies else r.bestStreak, p.notes.readingBest[key] ?: 0)
        save(p.copy(notes = p.notes.copy(readingBest = p.notes.readingBest + (key to best), climbed = p.notes.climbed + meters)))
        r.settledMeters = r.meters
    }

    /** Leaving the screen. */
    fun close() {
        settle()
        reading = null
    }

    /** The letter typed, in the octave nearest to the note asked. */
    fun type(letter: Int, sharp: Boolean): Boolean {
        val note = reading?.note ?: return false
        press((-1..1).map { StaffNote(letter + 7 * (note.octave + it), if (sharp) 1 else 0).pitch }.minBy { abs(it - note.pitch) })
        return true
    }

    /** "G-Saite, 2. Bund", the lowest place on the neck; for the piano where it stands on the staff. */
    fun placeOf(note: StaffNote): String {
        if (onPiano) return Clef.TREBLE.describe(note)
        val string = GUITAR_STRINGS.indexOfFirst { it <= note.pitch }
        if (string < 0) return ""
        val open = spell(GUITAR_STRINGS[string], 0).name(notation())
        val name = when (string) { 0 -> "hohe $open-Saite"; 5 -> "tiefe $open-Saite"; else -> "$open-Saite" }
        val fret = note.pitch - GUITAR_STRINGS[string]
        return if (fret == 0) "$name leer" else "$name, $fret. Bund"
    }

    /** How [pitch] would be written in [key]: as one of its notes, else with a sign like the key's. */
    private fun spell(pitch: Int, key: Int): StaffNote {
        val steps = (0..69)
        steps.map { StaffNote(it, KeySignature.alter(key, it % 7)) }.firstOrNull { it.pitch == pitch }?.let { return it }
        steps.map(::StaffNote).firstOrNull { it.pitch == pitch }?.let { return it }
        return steps.map { StaffNote(it, if (key < 0) -1 else 1) }.first { it.pitch == pitch }
    }

    companion object {
        /** With [widder.core.ReadingHelp.LATER]. */
        const val HELP_AFTER = 5000L

        private const val FIRST_MELODY = 3
        private const val LONGEST_MELODY = 9
    }
}

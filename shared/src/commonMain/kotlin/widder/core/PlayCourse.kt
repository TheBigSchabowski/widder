package widder.core

import widder.music.KeySignature
import widder.music.Notation
import widder.music.NoteValue
import widder.music.Score
import widder.music.ScoreEvent
import widder.music.StaffNote
import kotlin.math.abs
import kotlin.random.Random

/** Which of the three parallel paths is shown on the Notenlesen screen. */
enum class NotePathMode {
    /** Classic bright learning path with mixed recognition, placement, rhythm and listening tasks. */
    QUIZ,

    /** Night-themed hands-on path: every station is played directly on the real instrument. */
    PLAY,

    /** Twilight-themed listening game: hear each phrase, play it back, then reveal the notation and result. */
    EAR,
}

/**
 * One station on the dark play path. It either plays a [fixed] song or generates a fresh
 * melodic sight-reading exercise of [bars] bars (4/4) from [notes] and [keys].
 *
 * When [opening] is set, those written notes always come first so beginners start predictably
 * (for example C4, D4, E4 on station p1.1).
 */
class PlayStation(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: LessonKind,
    val notes: List<StaffNote>,
    val fixed: Score? = null,
    val bars: Int = 4,
    private val keys: List<Int> = listOf(0),
    private val opening: List<StaffNote> = emptyList(),
    /** Bars grouped together when played in "Erst hören, dann spielen" mode. */
    val phraseBars: Int = 1,
    /** Bars grouped together per round in the ear-only listening game path. */
    val earPhraseBars: Int = if (kind == LessonKind.SONG) 2 else 1,
    /** When true, generated exercises mix in half notes on beats 1 or 3 so strict rhythm mode tests durations. */
    val rhythmic: Boolean = false,
    /** Playback tempo in BPM for previewing and listening first. */
    val bpm: Double = 92.0,
) {
    /**
     * Generates a playable score for the station. Every generated note lies within standard
     * guitar range (written E3..E6, MIDI 52..88), avoids consecutive octave jumps of the same
     * letter (so ringing strings don't confuse [widder.audio.NoteEar]), and ends on a half note
     * so every 4/4 bar adds up cleanly to 4 beats.
     */
    fun build(random: Random): Score {
        fixed?.let { return it }
        val key = keys.random(random)
        val pool = notes
            .map { it.copy(alter = KeySignature.alter(key, it.letter)) }
            .filter { it.pitch in LOWEST_PITCH..HIGHEST_PITCH }
        val totalBeats = bars * 4
        val fillBeats = (totalBeats - 2).coerceAtLeast(1)
        val events = mutableListOf<ScoreEvent>()
        var beat = 0
        var previous: StaffNote? = null

        // Place the predictable opening motif first, adapted to the chosen key signature.
        for (raw in opening) {
            if (beat >= fillBeats) break
            val altered = raw.copy(alter = KeySignature.alter(key, raw.letter))
            val note = if (altered.pitch in LOWEST_PITCH..HIGHEST_PITCH) altered else pool.first()
            events += ScoreEvent(listOf(note), NoteValue.QUARTER)
            beat += 1
            previous = note
        }

        // Fill the remaining beats with a weighted melodic walk favouring steps and thirds.
        // When rhythmic mode is enabled, occasionally insert a half note on beat 1 or 3 (even beats)
        // so players practice holding durations instead of only quarter notes.
        while (beat < fillBeats) {
            val next = pickNext(pool, previous, random)
            val canHalf = rhythmic && beat % 2 == 0 && beat + 2 <= fillBeats && random.nextInt(4) == 0
            val value = if (canHalf) NoteValue.HALF else NoteValue.QUARTER
            events += ScoreEvent(listOf(next), value)
            beat += if (canHalf) 2 else 1
            previous = next
        }

        // Close the final bar with a half note, preferring a stable chord tone of the key's tonic.
        val home = KeySignature.major(key).tonic
        val restCandidates = pool.filter { note ->
            (previous == null || note.letter != previous.letter || note.step == previous.step) &&
                (note.pitch - home).mod(12) in TONIC_TRIAD
        }
        val ending = restCandidates
            .minByOrNull { note -> previous?.let { abs(note.step - it.step) } ?: 0 }
            ?: pickNext(pool, previous, random)
        events += ScoreEvent(listOf(ending), NoteValue.HALF)

        return Score(events, key = key, meter = 4)
    }

    /** Wraps the generated or fixed [score] into a [ReadingPiece] for the existing [widder.ui.NoteReader]. */
    fun toPiece(score: Score): ReadingPiece = ReadingPiece(id, title, subtitle, notes, song = score)

    private fun pickNext(pool: List<StaffNote>, previous: StaffNote?, random: Random): StaffNote {
        val currentIndex = previous?.let { p -> pool.indexOfFirst { it.step == p.step } } ?: -1
        val options = pool.filter { note ->
            previous == null || note.letter != previous.letter || note.step == previous.step
        }.ifEmpty { pool }
        val weights = options.map { note ->
            val distance = if (currentIndex < 0) 1 else abs(pool.indexOf(note) - currentIndex)
            when (distance) {
                0 -> 0.45
                1 -> 3.2
                2 -> 1.6
                3, 4 -> 0.65
                else -> 0.15
            }
        }
        var roll = random.nextDouble() * weights.sum()
        options.forEachIndexed { index, note ->
            roll -= weights[index]
            if (roll <= 0.0) return note
        }
        return options.last()
    }

    companion object {
        /** Open low E as written for guitar (E3 = 52) up to 12th fret high E (E6 = 88). */
        const val LOWEST_PITCH = 52
        const val HIGHEST_PITCH = 88
        private val TONIC_TRIAD = setOf(0, 4, 7)
    }
}

/** One themed unit on the dark play path. */
class PlayUnit(
    val title: String,
    val subtitle: String,
    val stations: List<PlayStation>,
)

/**
 * Guided course for playing written music directly on the guitar (or piano), starting with C-D-E
 * and progressing through all six strings, accidentals, key signatures and higher positions.
 */
class PlayCourse(private val notation: Notation) {
    private fun nm(name: String) = StaffNote.parse(name).name(notation)
    private fun notes(spec: String) = spec.split(' ').map(StaffNote::parse)
    private fun range(from: String, to: String) =
        (StaffNote.parse(from).step..StaffNote.parse(to).step).map(::StaffNote)

    val units: List<PlayUnit> = listOf(
        PlayUnit(
            "Erste Töne: C, D, E bis G",
            "Direkt auf dem Griffbrett starten",
            listOf(
                PlayStation(
                    "p1.1", "C, D und E", "Deine ersten drei Töne auf der Gitarre", LessonKind.LESSON,
                    notes("C4 D4 E4"), bars = 3, opening = notes("C4 D4 E4 D4"), bpm = 84.0,
                ),
                PlayStation(
                    "p1.2", "Wechsel mit C, D, E", "Sicher zwischen den ersten drei Tönen wechseln", LessonKind.LESSON,
                    notes("C4 D4 E4"), bars = 4, opening = notes("C4 E4 D4 E4"), rhythmic = true, bpm = 88.0,
                ),
                PlayStation(
                    "p1.3", "F und G dazu", "Die fünf Töne der ersten Lage", LessonKind.LESSON,
                    notes("C4 D4 E4 F4 G4"), bars = 4, opening = notes("C4 D4 E4 F4"), rhythmic = true, bpm = 88.0,
                ),
                PlayStation(
                    "p1.4", "Hänschen klein", "Dein erstes Lied komplett nachspielen", LessonKind.SONG,
                    notes("C4 D4 E4 F4 G4"), fixed = NoteCourse.HAENSCHEN, phraseBars = 2, bpm = 96.0,
                ),
                PlayStation(
                    "p1.5", "Test: C bis G", "Alle fünf Töne flüssig vom Blatt", LessonKind.TEST,
                    range("C4", "G4"), bars = 6, phraseBars = 2, rhythmic = true, bpm = 90.0,
                ),
            ),
        ),
        PlayUnit(
            "Bis zum hohen C",
            "Die ganze Oktave auf drei Saiten",
            listOf(
                PlayStation(
                    "p2.1", "A und ${nm("B4")}", "Zwei neue Töne auf der G- und H-Saite", LessonKind.LESSON,
                    range("E4", "B4"), bars = 4, opening = notes("G4 A4 B4 A4"),
                ),
                PlayStation(
                    "p2.2", "Das hohe C", "Die C-Dur-Oktave wird komplett", LessonKind.LESSON,
                    range("C4", "C5"), bars = 4, opening = notes("G4 A4 B4 C5"),
                ),
                PlayStation(
                    "p2.3", "Alle meine Entchen", "Mit dem neuen A", LessonKind.SONG,
                    range("C4", "A4"), fixed = NoteCourse.ENTCHEN, phraseBars = 2, bpm = 100.0,
                ),
                PlayStation(
                    "p2.4", "Morgen kommt der Weihnachtsmann", "Achte auf den Sprung von C nach G", LessonKind.SONG,
                    range("C4", "A4"), fixed = NoteCourse.TWINKLE, phraseBars = 2, bpm = 100.0,
                ),
                PlayStation(
                    "p2.5", "Test: Eine Oktave", "C4 bis C5 sicher spielen", LessonKind.TEST,
                    range("C4", "C5"), bars = 6, phraseBars = 2,
                ),
            ),
        ),
        PlayUnit(
            "Die dünnen Saiten",
            "Oben im System bis zum hohen G",
            listOf(
                PlayStation(
                    "p3.1", "Hohes D und E", "Bis zur leeren hohen E-Saite", LessonKind.LESSON,
                    range("B4", "E5"), bars = 4, opening = notes("B4 C5 D5 E5"),
                ),
                PlayStation(
                    "p3.2", "Bis zum hohen G", "Bund 0 bis 3 auf der hohen E-Saite", LessonKind.LESSON,
                    range("B4", "G5"), bars = 4, opening = notes("D5 E5 F5 G5"),
                ),
                PlayStation(
                    "p3.3", "Stille Nacht", "Im Dreivierteltakt bis zum hohen D", LessonKind.SONG,
                    range("E4", "D5"), fixed = NoteCourse.STILLE_NACHT, phraseBars = 2, bpm = 92.0,
                ),
                PlayStation(
                    "p3.4", "Test: Dünne Saiten", "G4 bis G5 flüssig greifen", LessonKind.TEST,
                    range("G4", "G5"), bars = 6, phraseBars = 2,
                ),
            ),
        ),
        PlayUnit(
            "Tiefe Saiten",
            "Hilfslinien bis zur tiefen E-Saite",
            listOf(
                PlayStation(
                    "p4.1", "Tiefes ${nm("B3")} und A", "Runter bis zur leeren A-Saite", LessonKind.LESSON,
                    range("A3", "E4"), bars = 4, opening = notes("C4 B3 A3 B3"),
                ),
                PlayStation(
                    "p4.2", "G, F und tiefes E", "Hilfslinien bis zur tiefen E-Saite", LessonKind.LESSON,
                    range("E3", "C4"), bars = 4, opening = notes("G3 F3 E3 F3"),
                ),
                PlayStation(
                    "p4.3", "Bruder Jakob", "Mit Achteln und dem tiefen G", LessonKind.SONG,
                    range("G3", "A4"), fixed = NoteCourse.JAKOB, phraseBars = 2, bpm = 100.0,
                ),
                PlayStation(
                    "p4.4", "Tiefer Riff", "Groove auf den dicken Saiten", LessonKind.SONG,
                    range("E3", "B3"), fixed = NoteCourse.RIFF, phraseBars = 2, bpm = 100.0,
                ),
                PlayStation(
                    "p4.5", "Test: Tiefe Saiten", "E3 bis E4 sicher vom Blatt", LessonKind.TEST,
                    range("E3", "E4"), bars = 6, phraseBars = 2,
                ),
            ),
        ),
        PlayUnit(
            "Die ganze erste Lage",
            "Alle sechs Saiten frei verbinden",
            listOf(
                PlayStation(
                    "p5.1", "Leere Saiten & Nachbarn", "Orientierung über das ganze Griffbrett", LessonKind.LESSON,
                    notes("E3 G3 A3 C4 D4 E4 G4 A4 B4 C5 E5"), bars = 5,
                ),
                PlayStation(
                    "p5.2", "Ode an die Freude", "Beethovens Thema sicher durchspielen", LessonKind.SONG,
                    range("C4", "G4"), fixed = NoteCourse.ODE, phraseBars = 2, bpm = 104.0,
                ),
                PlayStation(
                    "p5.3", "Quer durch die erste Lage", "Sprünge und Läufe über alle Saiten", LessonKind.LESSON,
                    range("E3", "G5"), bars = 6,
                ),
                PlayStation(
                    "p5.4", "Test: Erste Lage", "E3 bis G5 ohne Stocken", LessonKind.TEST,
                    range("E3", "G5"), bars = 8, phraseBars = 2,
                ),
            ),
        ),
        PlayUnit(
            "Vorzeichen: Kreuz und B",
            "Halbtöne sicher greifen",
            listOf(
                PlayStation(
                    "p6.1", "G-Dur & F♯", "Ein Kreuz am Anfang der Zeile", LessonKind.LESSON,
                    range("G4", "G5"), keys = listOf(1), bars = 4,
                ),
                PlayStation(
                    "p6.2", "F-Dur & ${nm("Bb4")}", "Ein B am Anfang der Zeile", LessonKind.LESSON,
                    range("F4", "F5"), keys = listOf(-1), bars = 4,
                ),
                PlayStation(
                    "p6.3", "Greensleeves", "Mit G♯ als Leitton", LessonKind.SONG,
                    range("E4", "F5"), fixed = NoteCourse.GREENSLEEVES, phraseBars = 2, bpm = 96.0,
                ),
                PlayStation(
                    "p6.4", "Test: Kreuz und B", "Wechselnde Tonarten mit 1–2 Vorzeichen", LessonKind.TEST,
                    range("E3", "G5"), keys = listOf(1, 2, -1, -2), bars = 6, phraseBars = 2,
                ),
            ),
        ),
        PlayUnit(
            "Tonarten vom Blatt",
            "Mehrere Vorzeichen im Griff",
            listOf(
                PlayStation(
                    "p7.1", "D-Dur (2♯)", "F♯ und C♯ direkt im Gefühl", LessonKind.LESSON,
                    range("D4", "G5"), keys = listOf(2), bars = 5,
                ),
                PlayStation(
                    "p7.2", "Ode in D-Dur", "Bekanntes Stück in neuer Tonart", LessonKind.SONG,
                    range("D4", "A4"), fixed = NoteCourse.ODE_D, phraseBars = 2, bpm = 104.0,
                ),
                PlayStation(
                    "p7.3", "A-Dur (3♯) & ${nm("Bb4")}-Dur (2♭)", "Mehrere Vorzeichen sicher lesen", LessonKind.LESSON,
                    range("E3", "G5"), keys = listOf(3, -2), bars = 5,
                ),
                PlayStation(
                    "p7.4", "Test: Tonarten", "Kreuz- und B-Tonarten gemischt", LessonKind.TEST,
                    range("E3", "G5"), keys = listOf(1, 2, 3, 4, -1, -2, -3), bars = 6, phraseBars = 2,
                ),
            ),
        ),
        PlayUnit(
            "Höhere Lagen bis zum 12. Bund",
            "Über den 4. Bund hinaus",
            listOf(
                PlayStation(
                    "p8.1", "Mittlere Lage (A4–A5)", "Oben auf dem Hals orientieren", LessonKind.LESSON,
                    range("A4", "A5"), bars = 5,
                ),
                PlayStation(
                    "p8.2", "Bis zum 12. Bund", "Hohe Töne bis zum E6", LessonKind.LESSON,
                    range("C5", "E6"), bars = 5,
                ),
                PlayStation(
                    "p8.3", "Meisterprobe", "Das ganze Griffbrett mit Vorzeichen", LessonKind.TEST,
                    range("E3", "E6"), keys = listOf(0, 1, 2, -1), bars = 8, phraseBars = 2,
                ),
            ),
        ),
    )

    val stations: List<PlayStation> get() = units.flatMap { it.stations }

    fun station(id: String): PlayStation? = stations.firstOrNull { it.id == id }

    fun unitOf(id: String): PlayUnit? = units.firstOrNull { unit -> unit.stations.any { it.id == id } }

    /** The next station that has not been completed yet on the play path, or null when done. */
    fun next(progress: NoteProgress): PlayStation? = nextIn(progress.playStars)

    /** The next station that has not been completed yet on the ear-only path, or null when done. */
    fun nextEar(progress: NoteProgress): PlayStation? = nextIn(progress.earStars)

    private fun nextIn(stars: Map<String, Int>): PlayStation? = stations.firstOrNull { it.id !in stars }

    /** The station directly after [id], regardless of completion state. */
    fun nextAfter(id: String): PlayStation? {
        val index = stations.indexOfFirst { it.id == id }
        return if (index in 0 until stations.lastIndex) stations[index + 1] else null
    }

    /** Done, next up, or the test of the current unit so experienced players can skip ahead. */
    fun isOpen(id: String, progress: NoteProgress): Boolean = isOpenIn(id, progress.playStars)

    /** Same unlock rule as [isOpen], tracked separately for the ear-only path. */
    fun isOpenEar(id: String, progress: NoteProgress): Boolean = isOpenIn(id, progress.earStars)

    private fun isOpenIn(id: String, stars: Map<String, Int>): Boolean {
        if (id in stars) return true
        val next = nextIn(stars) ?: return true
        return id == next.id || unitOf(next.id)?.stations?.lastOrNull()?.id == id
    }

    /** Calculates stars (0..3) from the percentage of notes played cleanly on the first try. */
    fun starsFor(share: Int, kind: LessonKind): Int = if (kind == LessonKind.TEST) {
        when {
            share >= 95 -> 3
            share >= 88 -> 2
            share >= 80 -> 1
            else -> 0
        }
    } else {
        when {
            share >= 95 -> 3
            share >= 80 -> 2
            else -> 1
        }
    }

    /** Records [stars] for station [id] on the play path; a passed test settles its entire unit. */
    fun finish(id: String, stars: Int, progress: NoteProgress): NoteProgress =
        progress.copy(playStars = finishIn(id, stars, progress.playStars))

    /** Records [stars] for station [id] on the ear-only path; a passed test settles its entire unit. */
    fun finishEar(id: String, stars: Int, progress: NoteProgress): NoteProgress =
        progress.copy(earStars = finishIn(id, stars, progress.earStars))

    private fun finishIn(id: String, stars: Int, existing: Map<String, Int>): Map<String, Int> {
        val station = station(id) ?: return existing
        if (stars <= 0) return existing
        val settled = if (station.kind == LessonKind.TEST) {
            unitOf(id)?.stations.orEmpty()
                .filter { it.id !in existing }
                .associate { it.id to 1 }
        } else {
            emptyMap()
        }
        val best = maxOf(stars, existing[id] ?: 0)
        return existing + settled + (id to best)
    }
}

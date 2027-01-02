package widder.core

import kotlinx.serialization.Serializable
import widder.music.Clef
import widder.music.Notation
import widder.music.NoteValue
import widder.music.Quality
import widder.music.Score
import widder.music.StaffChord
import widder.music.StaffNote
import kotlin.random.Random

/** What the notes are played on in the lessons. */
@Serializable
enum class NoteInstrument(val label: String) { PIANO("Klavier"), GUITAR("Gitarre") }

/** How far one is in reading music. */
@Serializable
data class NoteProgress(
    /** Finished lessons with their best stars, 1..3. */
    val stars: Map<String, Int> = emptyMap(),
    /** The memory of each note, chord, key ... (see [NoteItems]). */
    val items: Map<String, ReviewState> = emptyMap(),
    /** Most notes named in a minute. */
    val sprintBest: Int = 0,
    /** The longest run of notes read at once, by [ReadingPiece]. */
    val readingBest: Map<String, Int> = emptyMap(),
    /** Metres climbed (see [Climb]). */
    val climbed: Int = 0,
    /** Finished stations of the dark play path with their best stars (1..3). */
    val playStars: Map<String, Int> = emptyMap(),
    /** Finished stations of the ear-only play path (listen-first game) with their best stars (1..3). */
    val earStars: Map<String, Int> = emptyMap(),
)

enum class LessonKind { LESSON, SONG, TEST, REVIEW }

/** [build] makes the exercises anew each time. */
class NoteLesson(val id: String, val title: String, val kind: LessonKind, val build: (NoteExercises, Random) -> List<NoteExercise>)

class NoteUnit(val title: String, val subtitle: String, val lessons: List<NoteLesson>, /** What the test asks and the review can bring back. */ val items: List<String>)

/** The way from the first line to reading chords, keys and two clefs. */
class NoteCourse(private val notation: Notation) {
    private fun n(names: String, clef: Clef = Clef.TREBLE) = names.split(' ').map { NoteItems.note(it, clef) }
    private fun nm(name: String) = StaffNote.parse(name).name(notation)
    private fun one(name: String, clef: Clef = Clef.TREBLE) = Score.of(StaffNote.parse(name), clef = clef)
    private fun info(title: String, text: String, score: Score? = null, labels: List<String> = emptyList()) = NoteExercise.Info(title, text, score, labels)

    /** The notes with their names below. */
    private fun named(title: String, text: String, notes: String, clef: Clef = Clef.TREBLE): NoteExercise.Info {
        val list = notes.split(' ').map(StaffNote::parse)
        return info(title, text, Score.line(list, clef), list.map { it.name(notation) })
    }

    private fun chordInfo(title: String, text: String, chords: List<StaffChord>) =
        info(title, text, Score(chords.map { widder.music.ScoreEvent(it.notes, NoteValue.HALF) }), chords.map { it.name(notation) })

    /**
     * [new] things come first and often, [known] ones in between; [extra] are listening and playing
     * tasks spread over the second half.
     */
    private fun learn(
        id: String, title: String, intro: List<NoteExercise>, new: List<String>, known: List<String> = emptyList(), count: Int = 11,
        extra: NoteExercises.(Random) -> List<NoteExercise?> = { emptyList() },
    ) = NoteLesson(id, title, LessonKind.LESSON) { make, random ->
        val pool = (new + known).distinct()
        val more = make.extra(random).filterNotNull()
        val plan = mutableListOf<String>()
        // Each new thing twice at first, then mixed with what is known.
        plan += new
        plan += new.shuffled(random)
        while (plan.size < count - more.size) {
            val from = if (known.isNotEmpty() && plan.size % 2 == 0) known else new
            plan += from.filter { it != plan.last() }.ifEmpty { from }.random(random)
        }
        val turns = mutableMapOf<String, Int>()
        val asked = plan.map { item ->
            val turn = turns.getOrElse(item) { if (item in new) 0 else random.nextInt(4) }
            turns[item] = turn + 1
            make.forItem(item, pool, turn)
        }.toMutableList<NoteExercise>()
        more.forEachIndexed { i, e -> asked.add((asked.size / 2 + (i + 1) * asked.size / (2 * more.size)).coerceAtMost(asked.size), e) }
        intro + asked
    }

    private fun song(id: String, title: String, text: String, score: Score) = NoteLesson(id, title, LessonKind.SONG) { make, _ ->
        val items = score.events.flatMap { it.notes }.distinct().map { NoteItems.note(it.toString(), score.clef) }
        listOf(info(title, text, score)) +
            items.take(3).mapIndexed { i, item -> make.nameNote(item, items).takeIf { i < 3 } }.filterNotNull() +
            NoteExercise.Play("Spiel „$title“", items, score, song = true)
    }

    /** Asks everything of the unit once around; three mistakes are allowed. */
    private fun test(id: String, items: List<String>, extra: NoteExercises.(Random) -> List<NoteExercise?> = { emptyList() }) =
        NoteLesson(id, "Test", LessonKind.TEST) { make, random ->
            val more = make.extra(random).filterNotNull()
            val plan = generateSequence { items.shuffled(random) }.take(12).flatten().take(TEST_SIZE - more.size).toList()
            (plan.map { make.forItem(it, items, random.nextInt(12)) } + more).shuffled(random)
        }

    private val quarters = NoteItems.value(NoteValue.QUARTER)
    private val halves = NoteItems.value(NoteValue.HALF)
    private val wholes = NoteItems.value(NoteValue.WHOLE)
    private val eighths = NoteItems.value(NoteValue.EIGHTH)

    private val first = n("C4 D4 E4 F4 G4")
    private val upper = n("A4 B4 C5")
    private val high = n("D5 E5 F5 G5 A5")
    private val low = n("B3 A3 G3 F3 E3")
    private val signs = n("F#4 C#5 G#4 Bb4 Eb5")
    private val bassTop = n("F3 G3 A3 B3 C4", Clef.BASS)
    private val bassLow = n("G2 A2 B2 C3 D3 E3", Clef.BASS)
    private val triads = listOf("C4" to Quality.MAJOR, "F4" to Quality.MAJOR, "G4" to Quality.MAJOR).map { (r, q) -> NoteItems.chord(r, q) }
    private val minors = listOf("D4", "E4", "A4").map { NoteItems.chord(it, Quality.MINOR) }
    private val coloured = listOf(
        NoteItems.chord("D4"), NoteItems.chord("E4"), NoteItems.chord("A4"), NoteItems.chord("Bb4"),
        NoteItems.chord("C4", Quality.MINOR), NoteItems.chord("G4", Quality.MINOR),
    )
    private val inverted = listOf("C4" to Quality.MAJOR, "G4" to Quality.MAJOR, "A4" to Quality.MINOR).flatMap { (r, q) -> listOf(NoteItems.chord(r, q, 1), NoteItems.chord(r, q, 2)) }
    private val sevenths = listOf("C4" to Quality.MAJ7, "D4" to Quality.MINOR7, "E4" to Quality.MINOR7, "F4" to Quality.MAJ7, "G4" to Quality.DOM7, "A4" to Quality.MINOR7)
        .map { (r, q) -> NoteItems.chord(r, q) }

    private fun chordsOf(items: List<String>) = items.mapNotNull(NoteItems::chordOf)

    private fun rhythm(text: String, meter: Int = 4) = Score.parse(text.split(' ').joinToString(" ") { if (it.startsWith("r")) it else "B4*$it" }, meter = meter)

    private val simple = listOf("1 1 1 1", "2 1 1", "1 1 2", "2 2", "1 2 1", "4").map { rhythm(it) }
    private val withRests = listOf("1 r 1 r", "1 1 r 1", "2 r*2", "r 1 1 1", "1 r 2").map { rhythm(it) }
    private val withEighths = listOf(".5 .5 1 1 1", "1 .5 .5 1 1", ".5 .5 .5 .5 2", "1 1 .5 .5 1", "2 .5 .5 1").map { rhythm(it) }
    private val withDots = listOf("1.5 .5 1 1", "3 1", "1.5 .5 2", "1 1 1.5 .5").map { rhythm(it) }

    private fun tap(rhythms: List<Score>, random: Random, bars: Int = 2, bpm: Double = 80.0): NoteExercise.Tap {
        val picked = List(bars) { rhythms.random(random) }
        return NoteExercise.Tap("Tipp den Rhythmus mit", Score(picked.flatMap { it.events }, meter = picked[0].meter), bpm)
    }

    val units: List<NoteUnit> = listOf(
        NoteUnit(
            "Die ersten Töne", "Linien, Räume und C bis ${nm("G4")}",
            listOf(
                NoteLesson("1.1", "Hoch und tief", LessonKind.LESSON) { make, random ->
                    fun lineOrSpace(name: String): NoteExercise {
                        val note = StaffNote.parse(name)
                        val line = Clef.TREBLE.position(note) % 2 == 0
                        return NoteExercise.Pick(
                            "Wo sitzt die Note?", emptyList(), listOf(PickOption("Auf einer Linie"), PickOption("Zwischen zwei Linien")), if (line) 0 else 1,
                            score = one(name), sound = one(name),
                            explain = if (line) "Die Linie geht mitten durch den Notenkopf." else "Der Kopf liegt im Raum zwischen zwei Linien.",
                        )
                    }
                    fun higher(names: List<String>): NoteExercise {
                        val shuffled = names.shuffled(random)
                        val top = names.maxBy { StaffNote.parse(it).step }
                        return NoteExercise.Pick(
                            "Welche Note klingt am höchsten?", emptyList(), shuffled.map { PickOption(score = one(it)) }, shuffled.indexOf(top),
                            sound = Score.line(names.map(StaffNote::parse).sortedBy { it.step }), explain = "Je weiter oben auf dem System, desto höher der Ton.",
                        )
                    }
                    fun direction(notes: String): NoteExercise {
                        val up = notes.split(' ').map(StaffNote::parse)
                        val shapes = listOf(up, up.reversed(), listOf(up[0], up.last(), up[0])).shuffled(random)
                        val right = shapes.indices.random(random)
                        return NoteExercise.Pick(
                            "Hör zu: Welches Bild passt?", emptyList(), shapes.map { PickOption(score = Score.line(it)) }, right,
                            ear = true, sound = Score.line(shapes[right]), explain = "Noten sind eine Zeichnung der Melodie: rauf ist rauf, runter ist runter.",
                        )
                    }
                    listOf(
                        info("Fünf Linien, mehr nicht", "Noten sind ein Bild von dem, was du hörst. Links nach rechts ist die Zeit, unten nach oben die Tonhöhe. Dein Ohr kann das schon – jetzt lernen es die Augen.", Score.parse("E4 G4 B4 D5", meter = null)),
                        lineOrSpace("G4"), lineOrSpace("A4"), higher(listOf("E4", "C5", "G4")), direction("E4 G4 B4"),
                        lineOrSpace("C5"), direction("F4 A4 C5"), higher(listOf("F4", "A4", "D5")), lineOrSpace("D5"), direction("G4 A4 B4"),
                    )
                },
                learn(
                    "1.2", "C, D und E",
                    listOf(
                        named("Drei Töne nebeneinander", "C hängt auf einer eigenen kleinen Linie unter dem System. D klebt direkt unter der untersten Linie, E sitzt drauf. Jeder Platz weiter ist der nächste Ton.", "C4 D4 E4"),
                    ),
                    n("C4 D4 E4"),
                ) { listOf(hearMelody(n("C4 D4 E4")), playLine(n("C4 D4 E4"), 3)) },
                learn(
                    "1.3", "F und ${nm("G4")}",
                    listOf(
                        named("G ist dein Anker", "Der Schlüssel vorne heißt auch G-Schlüssel: Sein Bauch kringelt sich genau um die zweite Linie – das ist das G. Direkt darunter im Raum liegt F.", "F4 G4"),
                    ),
                    n("F4 G4"), n("C4 D4 E4"),
                ) { listOf(notePairs(first), hearMelody(first), playLine(first, 4)) },
                song("1.4", "Hänschen klein", "Dein erstes Stück – nur mit C, D, E, F und G. Hör es dir an und spiel es dann in deinem Tempo nach.", HAENSCHEN),
                test("1.5", first) { listOf(notePairs(first), hearMelody(first), playLine(first, 4)) },
            ),
            first,
        ),
        NoteUnit(
            "Bis zum hohen C", "Die Oktave wird voll",
            listOf(
                learn(
                    "2.1", "A und ${nm("B4")}",
                    listOf(named("Über dem G geht es weiter", "A liegt im Raum über dem G, ${nm("B4")} genau auf der mittleren Linie." + if (notation.german) "" else " (In deutschen Noten heißt das B „H“ – das lässt sich in den Einstellungen umstellen.)", "G4 A4 B4")),
                    n("A4 B4"), first,
                ) { listOf(hearMelody(first + n("A4 B4")), playLine(first + n("A4 B4"), 4)) },
                learn(
                    "2.2", "Das hohe C",
                    listOf(named("Wieder C", "Eine Oktave über dem ersten C: im dritten Raum. Gleicher Name, doppelte Frequenz.", "C4 C5")),
                    n("C5"), first + n("A4 B4"),
                ) { listOf(notePairs(first + upper), hearMelody(first + upper), playLine(upper, 4)) },
                learn(
                    "2.3", "Die Räume: F A C E",
                    listOf(named("Vier Räume, ein Wort", "Die Zwischenräume von unten nach oben ergeben FACE. Damit hast du vier Noten auf einen Blick.", "F4 A4 C5 E5")),
                    n("F4 A4 C5 E5"), n("G4 B4"),
                ) { listOf(notePairs(n("F4 A4 C5 E5"))) },
                song("2.4", "Alle meine Entchen", "Jetzt kommt das A dazu.", ENTCHEN),
                song("2.5", "Morgen kommt der Weihnachtsmann", "Die gleiche Melodie wie „Twinkle, Twinkle“. Achte auf den Sprung von C nach G.", TWINKLE),
                test("2.6", first + upper) { listOf(notePairs(first + upper), hearMelody(first + upper, 4), playLine(first + upper, 5)) },
            ),
            first + upper,
        ),
        NoteUnit(
            "Wie lange klingt das?", "Ganze, Halbe, Viertel und Pausen",
            listOf(
                learn(
                    "3.1", "Viertel, Halbe, Ganze",
                    listOf(
                        info("Die Form sagt die Länge", "Gefüllter Kopf mit Hals: 1 Schlag. Hohler Kopf mit Hals: 2 Schläge. Hohler Kopf ohne Hals: 4 Schläge.", Score.parse("A4 A4*2 A4*4", meter = null), listOf("1", "2", "4")),
                    ),
                    listOf(quarters, halves, wholes), count = 9,
                ) { r -> listOf(hearRhythm(simple), tap(simple.take(1) + simple.take(3), r, 1), hearRhythm(simple)) },
                NoteLesson("3.2", "Mitklopfen", LessonKind.LESSON) { make, r ->
                    listOf(
                        info("Vier Klicks, dann du", "Der Strich trennt die Takte, vorne steht der Takt: 4 Schläge pro Takt. Nach vier Klicks tippst du bei jeder Note einmal.", rhythm("1 1 1 1 2 2")),
                        tap(simple.take(1), r, 1), make.hearRhythm(simple), tap(simple.take(3), r), make.hearRhythm(simple), tap(simple, r), tap(simple, r, bpm = 96.0),
                    )
                },
                learn(
                    "3.3", "Pausen",
                    listOf(info("Stille wird auch geschrieben", "Die Viertelpause sieht aus wie ein Blitz. Die halbe Pause liegt auf der Linie, die ganze hängt darunter.", Score.parse("r r*2 r*4", meter = null), listOf("1", "2", "4"))),
                    listOf(NoteItems.value(NoteValue.QUARTER, "r"), NoteItems.value(NoteValue.HALF, "r"), NoteItems.value(NoteValue.WHOLE, "r")), listOf(quarters, halves, wholes), count = 11,
                ) { r -> listOf(hearRhythm(withRests), tap(withRests, r, 1), tap(simple + withRests, r)) },
                test("3.4", listOf(quarters, halves, wholes, NoteItems.value(NoteValue.QUARTER, "r"), NoteItems.value(NoteValue.HALF, "r"), NoteItems.value(NoteValue.WHOLE, "r"))) { r ->
                    listOf(hearRhythm(simple), hearRhythm(withRests), tap(simple, r), tap(simple + withRests, r))
                },
            ),
            listOf(quarters, halves, wholes, NoteItems.value(NoteValue.QUARTER, "r"), NoteItems.value(NoteValue.HALF, "r"), NoteItems.value(NoteValue.WHOLE, "r")),
        ),
        NoteUnit(
            "Abstände sehen", "Intervalle erkennen, ohne zu zählen",
            listOf(
                learn(
                    "4.1", "Sekunde und Terz",
                    listOf(info("Schritt oder Sprung?", "Wer flüssig liest, liest Abstände. Die Sekunde geht zum Nachbarn, die Terz überspringt genau einen Platz.", Score.parse("G4 A4 G4 B4", meter = null), listOf("Sekunde", "", "Terz", ""))),
                    listOf(NoteItems.interval(2), NoteItems.interval(3)), count = 9,
                ) { listOf(hearMelody(first + upper), playLine(first + upper, 5)) },
                learn(
                    "4.2", "Quarte und Quinte",
                    listOf(info("Ungerade bleibt gleich", "Terz, Quinte und Septime bleiben auf derselben Sorte: Linie zu Linie, Raum zu Raum. Sekunde, Quarte, Sexte und Oktave wechseln.", Score.parse("E4 A4 E4 B4", meter = null), listOf("Quarte", "", "Quinte", ""))),
                    listOf(NoteItems.interval(4), NoteItems.interval(5)), listOf(NoteItems.interval(2), NoteItems.interval(3)),
                ) { listOf(hearMelody(first + upper), playLine(first + upper, 5)) },
                learn(
                    "4.3", "Sexte, Septime, Oktave",
                    listOf(info("Die weiten Sprünge", "Die Oktave ist gut zu merken: einer auf der Linie, einer im Raum, dazwischen drei Linien Luft.", Score.parse("E4 C5 E4 D5 E4 E5", meter = null), listOf("Sexte", "", "Septime", "", "Oktave", ""))),
                    listOf(NoteItems.interval(6), NoteItems.interval(7), NoteItems.interval(8)), listOf(NoteItems.interval(3), NoteItems.interval(4), NoteItems.interval(5)), count = 12,
                ),
                test("4.4", (2..8).map(NoteItems::interval)) { listOf(hearMelody(first + upper, 4), playLine(first + upper, 5)) },
            ),
            (2..8).map(NoteItems::interval),
        ),
        NoteUnit(
            "Akkorde lesen", "Was du schon kennst, als Bild",
            listOf(
                learn(
                    "5.1", "C, F und G",
                    listOf(chordInfo("Der Schneemann", "Ein Dreiklang in Grundstellung ist ein Turm aus Terzen: drei Linien oder drei Räume direkt übereinander. Der unterste Ton gibt dem Akkord den Namen – mehr musst du nicht lesen.", chordsOf(triads))),
                    triads,
                ) { listOf(hearChords(triads), hearChords(triads)) },
                learn(
                    "5.2", "Dm, Em und Am",
                    listOf(chordInfo("Gleiche Türme, Moll", "Ohne Vorzeichen stehen auf D, E und A Moll-Akkorde. Das Bild ist dasselbe, nur der unterste Ton entscheidet.", chordsOf(minors))),
                    minors, triads, count = 12,
                ) { listOf(hearChords(triads + minors), hearChords(triads + minors)) },
                NoteLesson("5.3", "Folgen lesen", LessonKind.LESSON) { make, r ->
                    val all = triads + minors
                    listOf(
                        chordInfo("I – vi – IV – V", "So sieht eine Folge aus, die du tausendmal gehört hast: C – Am – F – G.", listOf(all[0], all[5], all[1], all[2]).mapNotNull(NoteItems::chordOf)),
                    ) + List(3) { make.hearChords(all) } + make.hearChords(all, 3) + all.shuffled(r).take(4).mapIndexed { i, c -> make.forItem(c, all, i) } + make.hearChords(all, 3)
                },
                test("5.4", triads + minors) { listOf(hearChords(triads + minors), hearChords(triads + minors, 3), hearChords(triads + minors, 3)) },
            ),
            triads + minors,
        ),
        NoteUnit(
            "Das obere System", "D bis zum hohen A",
            listOf(
                learn(
                    "6.1", "Das hohe D und E", listOf(named("Weiter nach oben", "D liegt auf der vierten Linie, E im obersten Raum.", "C5 D5 E5")), n("D5 E5"), upper,
                ) { listOf(hearMelody(upper + n("D5 E5")), playLine(upper + n("D5 E5"), 4)) },
                learn(
                    "6.2", "F, ${nm("G5")} und A ganz oben",
                    listOf(named("Die Spitze", "F sitzt auf der obersten Linie, G direkt darüber, A bekommt oben die erste Hilfslinie – das Spiegelbild vom tiefen C.", "F5 G5 A5")),
                    n("F5 G5 A5"), upper + n("D5 E5"), count = 12,
                ) { listOf(notePairs(upper + high), hearMelody(high)) },
                learn(
                    "6.3", "Die fünf Linien",
                    listOf(named("Von unten nach oben", "E – G – ${nm("B4")} – D – F: „Es Geht ${if (notation.german) "Hurtig" else "Bald"} Durch Felder“. Linien so, Räume mit FACE – damit steht das ganze System.", "E4 G4 B4 D5 F5")),
                    n("E4 G4 B4 D5 F5"), n("F4 A4 C5 E5"), count = 12,
                ) { listOf(notePairs(first + upper + high), playLine(first + upper + high, 6)) },
                song("6.4", "Stille Nacht", "Drei Schläge pro Takt, und oben geht es bis zum D.", STILLE_NACHT),
                test("6.5", upper + high) { listOf(notePairs(upper + high), hearMelody(high, 4), playLine(upper + high, 6)) },
            ),
            upper + high,
        ),
        NoteUnit(
            "Achtel und Punkte", "Der Groove kommt dazu",
            listOf(
                learn(
                    "7.1", "Achtelnoten",
                    listOf(info("Zwei pro Schlag", "Eine Achtel hat ein Fähnchen, zwei bekommen einen Balken. Zähl „1 und 2 und“.", Score.parse("A4*.5 A4 A4*.5 A4*.5 A4", meter = null))),
                    listOf(eighths), listOf(quarters, halves, wholes), count = 10,
                ) { r -> listOf(hearRhythm(withEighths), tap(withEighths, r, 1), hearRhythm(withEighths), tap(withEighths, r)) },
                learn(
                    "7.2", "Der Punkt",
                    listOf(info("Punkt = die Hälfte dazu", "Eine punktierte Halbe dauert 2 + 1 = 3 Schläge, eine punktierte Viertel 1 + ½ = 1½.", Score.parse("A4*3 A4*1.5", meter = null), listOf("3", "1½"))),
                    listOf(NoteItems.value(NoteValue.HALF, "d"), NoteItems.value(NoteValue.QUARTER, "d")), listOf(eighths, quarters, halves), count = 11,
                ) { r -> listOf(hearRhythm(withDots), tap(withDots, r, 1), hearRhythm(withDots), tap(withDots + withEighths, r)) },
                song("7.3", "Ode an die Freude", "Beethoven, mit genau einer punktierten Viertel am Ende jeder Zeile.", ODE),
                test("7.4", listOf(eighths, NoteItems.value(NoteValue.HALF, "d"), NoteItems.value(NoteValue.QUARTER, "d"), quarters, halves)) { r ->
                    listOf(hearRhythm(withEighths), hearRhythm(withDots), tap(withEighths, r), tap(withDots, r), tap(withEighths + withDots, r, bpm = 92.0))
                },
            ),
            listOf(eighths, NoteItems.value(NoteValue.HALF, "d"), NoteItems.value(NoteValue.QUARTER, "d")),
        ),
        NoteUnit(
            "Tiefe Töne", "Hilfslinien bis zur tiefen E-Saite",
            listOf(
                learn(
                    "8.1", "${nm("B3")} und A",
                    listOf(named("Unter dem C", "${nm("B3")} hängt unter der ersten Hilfslinie, A sitzt auf der zweiten. In Gitarrennoten ist das A die leere A-Saite.", "C4 B3 A3")),
                    n("B3 A3"), first,
                ) { listOf(hearMelody(n("C4 D4 E4 B3 A3")), playLine(n("C4 D4 E4 B3 A3"), 4)) },
                learn(
                    "8.2", "${nm("G3")}, F und E",
                    listOf(named("Bis ganz nach unten", "Merk dir das E unter der dritten Hilfslinie: Das ist in Gitarrennoten die leere tiefe E-Saite.", "G3 F3 E3")),
                    n("G3 F3 E3"), n("B3 A3 C4"), count = 12,
                ) { listOf(notePairs(low + n("C4")), hearMelody(low)) },
                song("8.3", "Bruder Jakob", "Mit Achteln im dritten Teil und dem tiefen G im letzten.", JAKOB),
                song("8.4", "Tiefer Riff", "Ein kleiner Riff ganz unten – klingt auf der Gitarre am besten.", RIFF),
                test("8.5", low + n("C4 D4")) { listOf(notePairs(low + n("C4")), hearMelody(low, 4), playLine(low + first, 6)) },
            ),
            low,
        ),
        NoteUnit(
            "Kreuz und B", "Die schwarzen Tasten",
            listOf(
                learn(
                    "9.1", "Kreuze",
                    listOf(named("♯ macht einen Halbton höher", "Das Kreuz steht vor der Note und gilt bis zum Taktende. Auf der Gitarre: ein Bund weiter.", "F4 F#4 C5 C#5 G4 G#4")),
                    n("F#4 C#5 G#4"), n("F4 C5 G4"),
                ) { listOf(playLine(n("F#4 G4 A4 C#5 D5"), 5)) },
                learn(
                    "9.2", "Das ♭",
                    listOf(named("♭ macht einen Halbton tiefer", "Vor dem B ergibt es ${nm("Bb4")}, vor dem E ${nm("Eb5")}." + if (notation.german) "" else " Achtung bei deutschen Noten: Dort heißt genau dieser Ton einfach „B“.", "B4 Bb4 E5 Eb5")),
                    n("Bb4 Eb5"), n("F#4 C#5 B4 E5"),
                ) { listOf(playLine(n("F4 G4 A4 Bb4 C5"), 5), notePairs(signs + n("F4 A4"))) },
                learn(
                    "9.3", "Akkorde mit Vorzeichen",
                    listOf(chordInfo("Dur oder Moll?", "Jetzt entscheidet das Vorzeichen: D–F–A ist Dm, mit F♯ wird es D. Der Turm bleibt gleich.", listOf(StaffChord(StaffNote.parse("D4"), Quality.MINOR), StaffChord(StaffNote.parse("D4"), Quality.MAJOR), StaffChord(StaffNote.parse("C4"), Quality.MAJOR), StaffChord(StaffNote.parse("C4"), Quality.MINOR)))),
                    coloured, minors + triads, count = 13,
                ) { listOf(hearChords(coloured + minors)) },
                song("9.4", "Greensleeves", "In a-Moll, mit dem G♯ kurz vor dem Schluss – hör, wie es zum A zieht.", GREENSLEEVES),
                test("9.5", signs + coloured) { listOf(playLine(n("F#4 G4 A4 C#5 D5"), 5), hearChords(coloured + minors)) },
            ),
            signs + coloured,
        ),
        NoteUnit(
            "Tonarten", "Vorzeichen am Zeilenanfang",
            listOf(
                learn(
                    "10.1", "G, D und A",
                    listOf(info("Kreuze für die ganze Zeile", "Stehen Vorzeichen direkt nach dem Schlüssel, gelten sie überall. Der Ton über dem letzten Kreuz ist der Grundton: Ein Kreuz (F♯) → G-Dur.", Score(emptyList(), key = 1))),
                    listOf(1, 2, 3).map(NoteItems::key), listOf(NoteItems.key(0)), count = 11,
                ),
                learn(
                    "10.2", "F, ${nm("Bb4")} und ${nm("Eb5")}",
                    listOf(info("Und mit ♭", "Hier ist das vorletzte ♭ der Grundton. Nur F-Dur mit seinem einen ♭ musst du auswendig wissen.", Score(emptyList(), key = -2))),
                    listOf(-1, -2, -3).map(NoteItems::key), listOf(1, 2, 3).map(NoteItems::key), count = 12,
                ),
                learn(
                    "10.3", "E und ${nm("Ab4")}",
                    listOf(info("Vier Vorzeichen", "Der Trick funktioniert weiter: Bei E-Dur ist das letzte Kreuz D♯, bei ${widder.music.KeySignature.major(-4).name(notation)} das vorletzte ♭ der Grundton.", Score(emptyList(), key = 4))),
                    listOf(4, -4).map(NoteItems::key), listOf(1, 2, 3, -1, -2, -3).map(NoteItems::key), count = 11,
                ),
                song("10.4", "Ode in D-Dur", "Dieselbe Melodie, zwei Kreuze: Jedes F ist jetzt ein F♯, ohne dass es davorsteht.", ODE_D),
                test("10.5", (listOf(0) + (1..4) + (-4..-1)).map(NoteItems::key)),
            ),
            ((1..4) + (-4..-1)).map(NoteItems::key),
        ),
        NoteUnit(
            "Umkehrungen & Septakkorde", "Voicings vom Blatt",
            listOf(
                learn(
                    "11.1", "Umkehrungen",
                    listOf(chordInfo("Such die Lücke", "Ist der Turm nicht mehr gleichmäßig, steckt eine Quarte drin. Ihr oberer Ton ist der Grundton.", listOf(0, 1, 2).map { StaffChord(StaffNote.parse("C4"), Quality.MAJOR, it) })),
                    inverted, triads, count = 14,
                ) { listOf(hearChords(inverted + triads)) },
                learn(
                    "11.2", "Septakkorde",
                    listOf(chordInfo("Noch ein Stockwerk", "Vier Töne im Terzturm: ein Septakkord. Unten steht wieder der Name.", chordsOf(sevenths).take(5))),
                    sevenths, triads, count = 14,
                ) { listOf(hearChords(sevenths)) },
                NoteLesson("11.3", "II – V – I", LessonKind.LESSON) { make, r ->
                    listOf(chordInfo("Der Jazz-Klassiker", "Dm7 – G7 – Cmaj7, so steht es im Heft.", listOf(sevenths[1], sevenths[4], sevenths[0]).mapNotNull(NoteItems::chordOf))) +
                        make.hearChords(sevenths) + make.hearChords(sevenths + triads) + (sevenths + inverted).shuffled(r).take(6).mapIndexed { i, c -> make.forItem(c, sevenths + inverted, i) } +
                        make.hearChords(sevenths, 3) + make.hearChords(sevenths, 3)
                },
                test("11.4", inverted + sevenths) { listOf(hearChords(sevenths, 3), hearChords(inverted + triads)) },
            ),
            inverted + sevenths,
        ),
        NoteUnit(
            "Der Bassschlüssel", "Die linke Hand und der Bass",
            listOf(
                learn(
                    "12.1", "F ist der Anker",
                    listOf(named("Zwei Punkte um das F", "Der Bassschlüssel heißt auch F-Schlüssel: Seine Punkte liegen über und unter der F-Linie. Das C ganz oben auf der Hilfslinie ist dasselbe C, das im Violinschlüssel unten hängt.", "F3 C4", Clef.BASS)),
                    n("F3 G3 C4", Clef.BASS), count = 11,
                ) { listOf(playLine(n("F3 G3 C4", Clef.BASS), 4)) },
                learn(
                    "12.2", "A, ${nm("B3")} und die Mitte",
                    listOf(named("Zwischen F und C", "Oben: A auf der obersten Linie, ${nm("B3")} direkt darüber. Mitte: D auf der dritten Linie, E im Raum darüber.", "D3 E3 A3 B3", Clef.BASS)),
                    n("A3 B3 D3 E3", Clef.BASS), n("F3 G3 C4", Clef.BASS), count = 13,
                ) { listOf(notePairs(bassTop), hearMelody(bassTop)) },
                learn(
                    "12.3", "Unten: G bis C",
                    listOf(named("Das Fundament", "G auf der untersten Linie, dann A, ${nm("B2")}, C. Die Räume heißen A – C – E – G.", "G2 A2 B2 C3", Clef.BASS)),
                    n("G2 A2 B2 C3", Clef.BASS), bassTop, count = 13,
                ) { listOf(notePairs(bassLow), playLine(bassLow, 5)) },
                song("12.4", "Walking Bass", "Ein Ton pro Schlag über C – Am – F – G. Der erste Ton im Takt ist immer der Grundton.", WALKING),
                test("12.5", bassLow + bassTop) { listOf(notePairs(bassLow + bassTop), hearMelody(bassLow, 4), playLine(bassLow + bassTop, 6)) },
            ),
            (bassLow + bassTop).distinct(),
        ),
    )

    val lessons: List<NoteLesson> get() = units.flatMap { it.lessons }

    fun lesson(id: String): NoteLesson? = lessons.firstOrNull { it.id == id }

    fun unitOf(id: String): NoteUnit? = units.firstOrNull { u -> u.lessons.any { it.id == id } }

    /** The next lesson that is not done; null when everything is. */
    fun next(progress: NoteProgress): NoteLesson? = lessons.firstOrNull { it.id !in progress.stars }

    /** Done, up next, or the test of the unit one is in - to skip what one can already do. */
    fun isOpen(id: String, progress: NoteProgress): Boolean {
        if (id in progress.stars) return true
        val next = next(progress) ?: return true
        return id == next.id || unitOf(next.id)!!.lessons.last().id == id
    }

    /** The finished lesson; a test that is passed settles its whole unit. */
    fun finish(id: String, stars: Int, progress: NoteProgress): NoteProgress {
        val lesson = lesson(id) ?: return progress
        val settled = if (lesson.kind == LessonKind.TEST) unitOf(id)!!.lessons.filter { it.id !in progress.stars }.associate { it.id to 1 } else emptyMap()
        return progress.copy(stars = progress.stars + settled + (id to maxOf(stars, progress.stars[id] ?: 0)))
    }

    /** What is due or shakiest, for a lesson made of nothing else. */
    fun reviewItems(progress: NoteProgress, now: Long = currentTimeMillis()): List<String> =
        progress.items.entries.sortedWith(compareBy({ it.value.due > now }, { it.value.stability })).map { it.key }.take(REVIEW_ITEMS)

    fun dueCount(progress: NoteProgress, now: Long = currentTimeMillis()): Int = progress.items.values.count { it.due <= now }

    fun review(progress: NoteProgress): NoteLesson = NoteLesson("review", "Auffrischen", LessonKind.REVIEW) { make, random ->
        val items = reviewItems(progress)
        val known = progress.items.keys.toList()
        val asked = (items + items.take(4)).mapIndexed { i, item -> make.forItem(item, known, if (i < items.size) random.nextInt(4) else i) }
        val notes = known.filter { it[0] == 'n' && NoteItems.clefOf(it) == Clef.TREBLE }
        val chords = known.filter { it[0] == 'c' }
        (asked.shuffled(random) + listOfNotNull(make.notePairs(known), if (notes.size >= 3) make.hearMelody(notes) else null, if (chords.size >= 3) make.hearChords(chords) else null))
    }

    /** The notes the sprint asks: the learned ones without signs, or the first five. */
    fun sprintNotes(progress: NoteProgress): List<String> =
        progress.items.keys.filter { it.startsWith("n:") && NoteItems.noteOf(it)!!.alter == 0 }.takeIf { it.size >= 5 } ?: first

    companion object {
        const val TEST_SIZE = 14
        const val TEST_MISTAKES = 3
        private const val REVIEW_ITEMS = 9

        // Traditional tunes and Beethoven; all in the public domain. The riff and the walking bass are Widder's own.
        val HAENSCHEN = Score.parse("G4 E4 E4*2 F4 D4 D4*2 C4 D4 E4 F4 G4 G4 G4*2 G4 E4 E4*2 F4 D4 D4*2 C4 E4 G4 G4 C4*4")
        val ENTCHEN = Score.parse("C4 D4 E4 F4 G4*2 G4*2 A4 A4 A4 A4 G4*4 A4 A4 A4 A4 G4*4 F4 F4 F4 F4 E4*2 E4*2 D4 D4 D4 D4 C4*4")
        val TWINKLE = Score.parse("C4 C4 G4 G4 A4 A4 G4*2 F4 F4 E4 E4 D4 D4 C4*2 G4 G4 F4 F4 E4 E4 D4*2")
        val STILLE_NACHT = Score.parse("G4*1.5 A4*.5 G4 E4*3 G4*1.5 A4*.5 G4 E4*3 D5*2 D5 B4*3 C5*2 C5 G4*3", meter = 3)
        val ODE = Score.parse("E4 E4 F4 G4 G4 F4 E4 D4 C4 C4 D4 E4 E4*1.5 D4*.5 D4*2 E4 E4 F4 G4 G4 F4 E4 D4 C4 C4 D4 E4 D4*1.5 C4*.5 C4*2")
        val ODE_D = Score.parse("F#4 F#4 G4 A4 A4 G4 F#4 E4 D4 D4 E4 F#4 F#4*1.5 E4*.5 E4*2 F#4 F#4 G4 A4 A4 G4 F#4 E4 D4 D4 E4 F#4 E4*1.5 D4*.5 D4*2", key = 2)
        val JAKOB = Score.parse("C4 D4 E4 C4 C4 D4 E4 C4 E4 F4 G4*2 E4 F4 G4*2 G4*.5 A4*.5 G4*.5 F4*.5 E4 C4 G4*.5 A4*.5 G4*.5 F4*.5 E4 C4 C4 G3 C4*2 C4 G3 C4*2")
        val RIFF = Score.parse("E3 E3 G3 A3 E3 G3 A3*2 E3 E3 G3 A3 B3 A3 G3 E3 A3 G3 F3 G3 E3*4")
        val GREENSLEEVES = Score.parse("A4 C5*2 D5 E5*1.5 F5*.5 E5 D5*2 B4 G4*1.5 A4*.5 B4 C5*2 A4 A4*1.5 G#4*.5 A4 B4*2 G#4 E4*2", meter = 3, pickup = 1.0)
        val WALKING = Score.parse("C3 E3 G3 E3 A2 C3 E3 C3 F3 E3 D3 C3 G2 A2 B2 D3 C3*4", clef = Clef.BASS)
    }
}

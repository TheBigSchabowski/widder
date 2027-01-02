package widder.core

import widder.music.Chord
import widder.music.Clef
import widder.music.KeySignature
import widder.music.Notation
import widder.music.NoteValue
import widder.music.Quality
import widder.music.Score
import widder.music.ScoreEvent
import widder.music.StaffChord
import widder.music.StaffNote
import kotlin.math.abs
import kotlin.random.Random

/** One thing to tap in a [NoteExercise.Pick]: words or a piece of staff. */
data class PickOption(val text: String? = null, val score: Score? = null)

/** What a lesson in reading music consists of, one screen each. */
sealed interface NoteExercise {
    val prompt: String

    /** What this trains (see [NoteItems]); its memory decides what comes back for review. */
    val items: List<String>

    /** Why the answer is what it is, shown afterwards. */
    val explain: String

    /** The same task again, with the answers in another order. */
    fun again(random: Random): NoteExercise = this

    /** Something new, to read (and hear) before it is asked. */
    data class Info(
        override val prompt: String,
        val text: String,
        val score: Score? = null,
        /** Written under the notes, one per event. */
        val labels: List<String> = emptyList(),
    ) : NoteExercise {
        override val items get() = emptyList<String>()
        override val explain get() = ""
    }

    /** Choosing the right one of a few answers. */
    data class Pick(
        override val prompt: String,
        override val items: List<String>,
        val options: List<PickOption>,
        val right: Int,
        /** The notes the question is about. */
        val score: Score? = null,
        /** Listening is the question: it plays by itself; otherwise the sound comes with the answer. */
        val ear: Boolean = false,
        val sound: Score? = null,
        val bpm: Double = 100.0,
        /** What it sounds like is a rhythm: one repeated note with a click. */
        val rhythm: Boolean = false,
        override val explain: String = "",
    ) : NoteExercise {
        override fun again(random: Random): NoteExercise {
            val order = options.indices.shuffled(random)
            return copy(options = order.map { options[it] }, right = order.indexOf(right))
        }
    }

    /** Reading the notes and playing them on the keys, the fretboard or a real instrument. */
    data class Play(
        override val prompt: String,
        override val items: List<String>,
        val score: Score,
        val song: Boolean = false,
        override val explain: String = "",
    ) : NoteExercise

    /** Putting notes onto the empty staff. */
    data class Place(
        override val prompt: String,
        override val items: List<String>,
        val targets: List<StaffNote>,
        val clef: Clef = Clef.TREBLE,
        /** Any octave counts, as long as it is the right letter; chords need their exact shape. */
        val anyOctave: Boolean = false,
        override val explain: String = "",
    ) : NoteExercise

    /** Finding the name to each note. */
    data class Pairs(
        override val prompt: String,
        val pairs: List<Triple<String, Score, String>>,
        /** The order of the names on the right. */
        val order: List<Int>,
    ) : NoteExercise {
        override val items get() = pairs.map { it.first }
        override val explain get() = ""
        override fun again(random: Random) = copy(pairs = pairs.shuffled(random), order = order.shuffled(random))
    }

    /** Tapping a written rhythm along with the click. */
    data class Tap(override val prompt: String, val score: Score, val bpm: Double = 80.0) : NoteExercise {
        override val items get() = emptyList<String>()
        override val explain get() = ""
    }
}

/**
 * What the memory keeps track of, as short texts: "n:T:C4" a note in the treble clef, "c:C4:MINOR:1" a
 * chord by root, quality and inversion, "i:5" the distance of a fifth, "k:-2" a key signature, "v:HALF",
 * "v:QUARTER:r" and "v:HALF:d" a note value, a rest and a dotted note.
 */
object NoteItems {
    fun note(name: String, clef: Clef = Clef.TREBLE) = "n:${clef.name[0]}:$name"
    fun chord(root: String, quality: Quality = Quality.MAJOR, inversion: Int = 0) = "c:$root:${quality.name}:$inversion"
    fun interval(number: Int) = "i:$number"
    fun key(fifths: Int) = "k:$fifths"
    fun value(value: NoteValue, suffix: String = "") = "v:${value.name}" + if (suffix.isEmpty()) "" else ":$suffix"

    fun clefOf(item: String): Clef = if (item.startsWith("n:B")) Clef.BASS else Clef.TREBLE
    fun noteOf(item: String): StaffNote? = if (item.startsWith("n:")) StaffNote.parse(item.substringAfterLast(':')) else null

    fun chordOf(item: String): StaffChord? {
        if (!item.startsWith("c:")) return null
        val (_, root, quality, inversion) = item.split(':')
        return StaffChord(StaffNote.parse(root), Quality.valueOf(quality), inversion.toInt())
    }

    /** What it is called, for the list of things that need practice. */
    fun label(item: String, notation: Notation): String {
        val parts = item.split(':')
        return when (parts[0]) {
            "n" -> noteOf(item)!!.fullName(notation) + if (parts[1] == "B") " (Bass)" else ""
            "c" -> chordOf(item)!!.name(notation)
            "i" -> INTERVALS.getValue(parts[1].toInt())
            "k" -> KeySignature.major(parts[1].toInt()).name(notation)
            else -> valueName(item)
        }
    }

    fun valueName(item: String): String {
        val parts = item.split(':')
        val value = NoteValue.valueOf(parts[1])
        return when (parts.getOrNull(2)) {
            "r" -> value.restLabel
            "d" -> "Punktierte " + value.label
            else -> value.label
        }
    }

    val INTERVALS = mapOf(1 to "Prime", 2 to "Sekunde", 3 to "Terz", 4 to "Quarte", 5 to "Quinte", 6 to "Sexte", 7 to "Septime", 8 to "Oktave")
}

/** Makes exercises for the things to learn. */
class NoteExercises(private val notation: Notation, private val random: Random, private val guitar: Boolean = false) {
    private fun name(n: StaffNote) = n.name(notation)

    private fun <T> choices(right: T, wrong: List<T>, count: Int = 4): Pair<List<T>, Int> {
        val all = (wrong.distinct().filter { it != right }.take(count - 1) + right).shuffled(random)
        return all to all.indexOf(right)
    }

    private fun where(note: StaffNote, clef: Clef) = "${note.fullName(notation)} liegt ${clef.describe(note)}."

    /** One exercise for [item]; [turn] goes through the kinds, [pool] is what else has been learned. */
    fun forItem(item: String, pool: List<String>, turn: Int): NoteExercise = when (item[0]) {
        'n' -> note(item, pool, turn)
        'c' -> chord(item, pool, turn)
        'i' -> interval(item, pool, turn)
        'k' -> key(item, pool, turn)
        else -> value(item, pool, turn)
    }

    // region notes

    fun note(item: String, pool: List<String>, turn: Int): NoteExercise = when (turn % 4) {
        0 -> nameNote(item, pool)
        1 -> playNote(item)
        2 -> findNote(item, pool)
        else -> placeNote(item)
    }

    fun nameNote(item: String, pool: List<String>): NoteExercise.Pick {
        val note = NoteItems.noteOf(item)!!
        val clef = NoteItems.clefOf(item)
        // First what one mixes up: the neighbours, a line further up or down, the same letter without its sign.
        val near = listOf(-1, 1, 2, -2, 3, -3).map { StaffNote(note.step + it) }
        val learned = pool.mapNotNull(NoteItems::noteOf)
        val wrong = (listOfNotNull(StaffNote(note.step).takeIf { note.alter != 0 }) + (near.filter { n -> learned.any { it.letter == n.letter } } + near).distinct().take(4).shuffled(random))
            .map(::name)
        val (options, right) = choices(name(note), wrong)
        return NoteExercise.Pick(
            "Welche Note ist das?", listOf(item), options.map { PickOption(it) }, right,
            score = Score.of(note, clef = clef), sound = Score.of(note, clef = clef), explain = where(note, clef),
        )
    }

    fun findNote(item: String, pool: List<String>): NoteExercise.Pick {
        val note = NoteItems.noteOf(item)!!
        val clef = NoteItems.clefOf(item)
        val learned = pool.filter { NoteItems.clefOf(it) == clef }.mapNotNull(NoteItems::noteOf).filter { it.letter != note.letter }
        val near = listOf(-2, 2, -1, 1).map { StaffNote(note.step + it) }
        val wrong = (learned.shuffled(random).sortedBy { abs(it.step - note.step) }.take(3) + near).distinct().take(3).shuffled(random)
        val (options, right) = choices(note, wrong, 3)
        return NoteExercise.Pick(
            "Wo steht ${name(note)}?", listOf(item), options.map { PickOption(score = Score.of(it, clef = clef)) }, right,
            sound = Score.of(note, clef = clef), explain = where(note, clef),
        )
    }

    fun playNote(item: String): NoteExercise.Play {
        val note = NoteItems.noteOf(item)!!
        val clef = NoteItems.clefOf(item)
        return NoteExercise.Play("Spiel diese Note", listOf(item), Score.of(note, clef = clef), explain = where(note, clef))
    }

    fun placeNote(item: String): NoteExercise {
        val note = NoteItems.noteOf(item)!!
        // A staff that is tapped has no sharps to choose from.
        if (note.alter != 0) return playNote(item)
        val clef = NoteItems.clefOf(item)
        // The middle octave is just "C"; the others say where, and then it has to be there.
        val side = note.octave - if (clef == Clef.TREBLE) 4 else 3
        val which = if (side < 0) "tiefes " else if (side > 0) "hohes " else ""
        return NoteExercise.Place("Setz ein $which${name(note)} ins System", listOf(item), listOf(note), clef, anyOctave = side == 0, explain = where(note, clef))
    }

    /** Four notes, four names. */
    fun notePairs(pool: List<String>): NoteExercise.Pairs? {
        val picked = pool.filter { it[0] == 'n' }.shuffled(random).distinctBy { NoteItems.noteOf(it)!!.let { n -> n.letter to n.alter } }.take(4)
        if (picked.size < 3) return null
        return NoteExercise.Pairs(
            "Was gehört zusammen?",
            picked.map { Triple(it, Score.of(NoteItems.noteOf(it)!!, clef = NoteItems.clefOf(it)), name(NoteItems.noteOf(it)!!)) },
            picked.indices.shuffled(random),
        )
    }

    /** Listening to a few notes and finding them on paper: the ear shows the eye the way. */
    fun hearMelody(pool: List<String>, length: Int = 3): NoteExercise.Pick {
        val clef = NoteItems.clefOf(pool.first())
        val notes = pool.filter { NoteItems.clefOf(it) == clef }.mapNotNull(NoteItems::noteOf).distinct().sortedBy { it.step }
        fun walk(): List<StaffNote> {
            var at = notes.indices.random(random)
            return List(length) {
                notes[at].also {
                    val jump = listOf(-3, -2, -1, -1, 0, 1, 1, 2, 3).random(random)
                    at = (at + jump).let { n -> if (n in notes.indices) n else (at - jump).coerceIn(notes.indices) }
                }
            }
        }
        val options = generateSequence { walk() }.take(200).filter { it.distinct().size > 1 }.distinct().take(3).toList()
        val right = options.indices.random(random)
        val shape = options[right]
        return NoteExercise.Pick(
            "Hör zu: Welche Noten sind das?", emptyList(), options.map { PickOption(score = Score.line(it, clef)) }, right,
            ear = true, sound = Score.line(shape, clef), explain = "Zu hören war " + shape.joinToString(" – ") { name(it) } + ".",
        )
    }

    /** A few learned notes in a row. */
    fun playLine(pool: List<String>, length: Int = 4): NoteExercise.Play {
        val clef = NoteItems.clefOf(pool.first())
        val items = pool.filter { it[0] == 'n' && NoteItems.clefOf(it) == clef }
        val picked = mutableListOf<String>()
        while (picked.size < length) picked += items.filter { it != picked.lastOrNull() }.ifEmpty { items }.random(random)
        return NoteExercise.Play("Spiel die Noten der Reihe nach", picked.distinct(), Score.line(picked.map { NoteItems.noteOf(it)!! }, clef))
    }

    // endregion

    // region chords

    fun chord(item: String, pool: List<String>, turn: Int): NoteExercise = when (turn % 4) {
        0 -> nameChord(item, pool)
        1 -> buildChord(item, pool)
        2 -> findChord(item, pool)
        else -> if (guitar) nameChord(item, pool) else playChord(item)
    }

    private fun otherChords(chord: StaffChord, pool: List<String>): List<StaffChord> {
        val learned = pool.mapNotNull(NoteItems::chordOf)
        val turned = learned.filter { it.root.letter == chord.root.letter }
        val neighbours = listOf(-2, 2, -1, 1).mapNotNull { by ->
            val root = StaffNote(chord.root.step + by)
            // The chord on that step without any signs: minor on D, E and A.
            val quality = when (chord.quality) {
                Quality.MAJOR, Quality.MINOR -> if (root.letter in setOf(1, 2, 5)) Quality.MINOR else Quality.MAJOR.takeIf { root.letter != 6 }
                else -> null
            }
            quality?.let { StaffChord(root, it, chord.inversion) }
        }
        return (turned.shuffled(random) + (learned + neighbours).shuffled(random)).filter { it.chord != chord.chord }.distinctBy { it.chord }
    }

    private fun chordHint(chord: StaffChord): String {
        val notes = chord.notes.joinToString(" – ") { name(it) }
        return when {
            chord.inversion == 0 -> "${chord.name(notation)} von unten nach oben: $notes. Ganz unten steht der Grundton."
            chord.notes.size == 3 -> "${chord.name(notation)} von unten nach oben: $notes. Grundton ist der obere Ton der größeren Lücke (Quarte): ${name(chord.root)}."
            else -> "${chord.name(notation)} von unten nach oben: $notes. Grundton ist der obere der zwei Nachbartöne: ${name(chord.root)}."
        }
    }

    fun nameChord(item: String, pool: List<String>): NoteExercise.Pick {
        val chord = NoteItems.chordOf(item)!!
        val (options, right) = choices(chord.name(notation), otherChords(chord, pool).map { it.name(notation) })
        val score = Score.of(*chord.notes.toTypedArray())
        return NoteExercise.Pick("Welcher Akkord steht hier?", listOf(item), options.map { PickOption(it) }, right, score = score, sound = score, explain = chordHint(chord))
    }

    fun findChord(item: String, pool: List<String>): NoteExercise.Pick {
        val chord = NoteItems.chordOf(item)!!
        val (options, right) = choices(chord, otherChords(chord, pool), 3)
        return NoteExercise.Pick(
            "Wo steht ${chord.name(notation)}?", listOf(item), options.map { PickOption(score = Score.of(*it.notes.toTypedArray())) }, right,
            sound = Score.of(*chord.notes.toTypedArray()), explain = chordHint(chord),
        )
    }

    /**
     * Builds a chord on the staff. When the chord uses accidentals (no sharp/flat picker on the
     * tappable staff) we fall back to naming it on guitar – forwarding [pool] so contrasting
     * major/minor options (like D vs. Dm in unit 9.3) stay available as distractors.
     */
    fun buildChord(item: String, pool: List<String> = emptyList()): NoteExercise {
        val chord = NoteItems.chordOf(item)!!
        if (chord.notes.any { it.alter != 0 }) return if (guitar) nameChord(item, pool) else playChord(item)
        return NoteExercise.Place("Bau ${chord.name(notation)} aus ${chord.notes.size} Noten", listOf(item), chord.notes, explain = chordHint(chord))
    }

    fun playChord(item: String): NoteExercise.Play {
        val chord = NoteItems.chordOf(item)!!
        return NoteExercise.Play("Greif diesen Akkord", listOf(item), Score.of(*chord.notes.toTypedArray()), explain = chordHint(chord))
    }

    /** Two or three chords to hear; which staff shows them? */
    fun hearChords(pool: List<String>, length: Int = 2): NoteExercise.Pick {
        val chords = pool.mapNotNull(NoteItems::chordOf)
        val first = chords.random(random)
        val options = generateSequence { listOf(first) + List(length - 1) { chords.random(random) } }.take(300)
            .filter { list -> list.zipWithNext().all { (a, b) -> a.chord != b.chord } }.distinct().take(3).toList()
        val right = options.indices.random(random)
        fun score(list: List<StaffChord>) = Score(list.map { ScoreEvent(it.notes, NoteValue.HALF) })
        return NoteExercise.Pick(
            "Hör zu: Welche Akkorde sind das?", emptyList(), options.map { PickOption(score = score(it)) }, right,
            ear = true, sound = score(options[right]), bpm = 90.0, explain = "Zu hören war " + options[right].joinToString(" → ") { it.name(notation) } + ".",
        )
    }

    // endregion

    // region intervals

    fun interval(item: String, pool: List<String>, turn: Int): NoteExercise {
        val number = item.substringAfter(':').toInt()
        val known = pool.filter { it[0] == 'i' }.map { it.substringAfter(':').toInt() }
        fun pair(n: Int): Score {
            // Between C4 and F5, so that nothing hangs far below or above the staff.
            val low = StaffNote((28..(39 - n)).random(random))
            return Score.line(listOf(low, StaffNote(low.step + n - 1)))
        }
        val others = (known + listOf(number - 1, number + 1, number + 2, number - 2)).filter { it in 1..8 && it != number }.distinct()
        val explain = when (number) {
            2 -> "Sekunde: der nächste Platz – von der Linie in den Zwischenraum daneben."
            3 -> "Terz: von Linie zu Linie oder von Raum zu Raum, genau ein Platz bleibt frei."
            5 -> "Quinte: zwei Terzen – wieder Linie zu Linie oder Raum zu Raum, eine Linie (oder ein Raum) dazwischen."
            else -> "${NoteItems.INTERVALS[number]}: vom ersten Ton an gezählt der $number. Platz" +
                if (number % 2 == 0) " – einer auf der Linie, einer im Raum." else " – beide auf Linien oder beide in Räumen."
        }
        if (turn % 2 == 1 && others.size >= 2) {
            val (options, right) = choices(number, others.take(4).shuffled(random), 3)
            val scores = options.map(::pair)
            return NoteExercise.Pick(
                "Wo siehst du eine ${NoteItems.INTERVALS[number]}?", listOf(item), scores.map { PickOption(score = it) }, right,
                sound = scores[right], explain = explain,
            )
        }
        val score = pair(number)
        val (options, right) = choices(number, others.take(4).shuffled(random))
        return NoteExercise.Pick(
            "Wie weit liegen die Töne auseinander?", listOf(item), options.map { PickOption(NoteItems.INTERVALS[it]) }, right,
            score = score, sound = score, explain = explain,
        )
    }

    // endregion

    // region key signatures

    fun key(item: String, pool: List<String>, turn: Int): NoteExercise.Pick {
        val fifths = item.substringAfter(':').toInt()
        val known = pool.filter { it[0] == 'k' }.map { it.substringAfter(':').toInt() }
        val others = (known + listOf(fifths - 1, fifths + 1, -fifths, fifths + 2)).filter { it in -5..5 && it != fifths }.distinct().take(4).shuffled(random)
        val signs = KeySignature.letters(fifths).joinToString(", ") { name(StaffNote(28 + it, if (fifths > 0) 1 else -1)) }
        val major = KeySignature.major(fifths).name(notation)
        val explain = when {
            fifths == 0 -> "Ohne Vorzeichen: C-Dur (oder a-Moll)."
            fifths > 0 -> "$major hat $signs. Trick: Das letzte Kreuz ist der Ton direkt unter dem Grundton."
            fifths == -1 -> "$major hat nur $signs – das eine b muss man sich merken."
            else -> "$major hat $signs. Trick: Das vorletzte b ist der Grundton."
        }
        val tonic = generateSequence(28) { it + 1 }.map { StaffNote(it).let { n -> n.copy(alter = KeySignature.alter(fifths, n.letter)) } }.first { it.pitch % 12 == KeySignature.major(fifths).tonic }
        val sound = Score.of(*StaffChord(tonic, Quality.MAJOR).notes.toTypedArray())
        fun signature(k: Int) = Score(emptyList(), key = k)
        return when (turn % 3) {
            0 -> {
                val (options, right) = choices(fifths, others)
                NoteExercise.Pick("Welche Dur-Tonart ist das?", listOf(item), options.map { PickOption(KeySignature.major(it).name(notation)) }, right, score = signature(fifths), sound = sound, explain = explain)
            }
            1 -> {
                val (options, right) = choices(fifths, others, 3)
                NoteExercise.Pick("Wo steht $major?", listOf(item), options.map { PickOption(score = signature(it)) }, right, sound = sound, explain = explain)
            }
            else -> {
                // The next sign that would come is the one people wrongly expect.
                val changed = KeySignature.letters(fifths)
                val letter = if (changed.isEmpty()) 3 else changed.random(random)
                val plain = (0..6).filter { it !in changed }.shuffled(random)
                if (changed.isEmpty() || plain.size < 3) return key(item, pool, 0)
                val sharp = fifths > 0
                val (options, right) = choices(letter, plain)
                NoteExercise.Pick(
                    if (sharp) "Welcher Ton wird hier immer erhöht?" else "Welcher Ton wird hier immer erniedrigt?", listOf(item),
                    options.map { PickOption(name(StaffNote(28 + it))) }, right, score = signature(fifths), sound = sound, explain = explain,
                )
            }
        }
    }

    // endregion

    // region note values and rhythm

    private fun valueScore(item: String): Score {
        val parts = item.split(':')
        val value = NoteValue.valueOf(parts[1])
        val rest = parts.getOrNull(2) == "r"
        return Score(listOf(ScoreEvent(if (rest) emptyList() else listOf(StaffNote.parse("A4")), value, dotted = parts.getOrNull(2) == "d")))
    }

    fun value(item: String, pool: List<String>, turn: Int): NoteExercise.Pick {
        val score = valueScore(item)
        val beats = score.beats
        val known = pool.filter { it[0] == 'v' && it != item }.ifEmpty { NoteValue.entries.map { NoteItems.value(it) }.filter { it != item } }
        val label = NoteItems.valueName(item)
        val explain = "$label: ${beatsText(beats)}."
        val sound = score.takeIf { !it.events[0].isRest }
        return when (turn % 3) {
            0 -> {
                val (options, right) = choices(label, known.shuffled(random).map(NoteItems::valueName))
                NoteExercise.Pick("Wie heißt das Zeichen?", listOf(item), options.map { PickOption(it) }, right, score = score, sound = sound, explain = explain)
            }
            1 -> {
                val (options, right) = choices(beats, listOf(4.0, 2.0, 1.0, 0.5, 3.0, 1.5).filter { b -> b in listOf(4.0, 2.0, 1.0) || known.any { valueScore(it).beats == b } }.shuffled(random))
                NoteExercise.Pick(if (sound == null) "Wie lange ist hier Stille?" else "Wie lange klingt diese Note?", listOf(item), options.map { PickOption(beatsText(it)) }, right, score = score, sound = sound, explain = explain)
            }
            else -> {
                val (options, right) = choices(item, known.shuffled(random), 3)
                NoteExercise.Pick("Wo ist die „$label“?", listOf(item), options.map { PickOption(score = valueScore(it)) }, right, sound = sound, explain = explain)
            }
        }
    }

    private fun beatsText(beats: Double) = when (beats) {
        0.5 -> "ein halber Schlag"
        1.0 -> "1 Schlag"
        1.5 -> "1½ Schläge"
        else -> "${beats.toInt()} Schläge"
    }

    /** One of [rhythms] sounds; which is it? */
    fun hearRhythm(rhythms: List<Score>): NoteExercise.Pick {
        val options = rhythms.shuffled(random).take(3)
        val right = options.indices.random(random)
        return NoteExercise.Pick(
            "Hör zu: Welcher Rhythmus ist das?", emptyList(), options.map { PickOption(score = it) }, right,
            ear = true, sound = options[right], bpm = 92.0, rhythm = true, explain = "Zähl die Klicks mit: Lange Noten halten über mehrere Schläge.",
        )
    }

    // endregion
}

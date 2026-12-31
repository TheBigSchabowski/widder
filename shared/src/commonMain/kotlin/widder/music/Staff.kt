package widder.music

import kotlin.math.abs

/**
 * A note as it is written: [step] counts the white keys (C4 = 28, D4 = 29 ...), [alter] is its
 * sharp (+1) or flat (-1). F♯ and G♭ are the same key but different places on the staff.
 */
data class StaffNote(val step: Int, val alter: Int = 0) {
    /** 0 = C ... 6 = B. */
    val letter: Int get() = step.mod(7)
    val octave: Int get() = step.floorDiv(7)

    /** MIDI pitch; middle C (C4) is 60. */
    val pitch: Int get() = 12 * (octave + 1) + NATURALS[letter] + alter

    /** "F#", in German notation "Fis"; B natural is "H" there. */
    fun name(notation: Notation = Notation()): String {
        val l = "CDEFGAB"[letter].toString()
        if (!notation.german) return l + accidental(alter)
        return when {
            l == "B" -> when (alter) { 0 -> "H"; -1 -> "B"; 1 -> "His"; else -> "H" + accidental(alter) }
            alter == 1 -> l + "is"
            alter == -1 -> if (l == "E" || l == "A") l + "s" else l + "es"
            else -> l + accidental(alter)
        }
    }

    /** With the octave: "C4". */
    fun fullName(notation: Notation = Notation()): String = name(notation) + octave

    /** The way [parse] reads it, whatever notation is set. */
    override fun toString(): String = "CDEFGAB"[letter] + accidental(alter) + octave

    companion object {
        private val NATURALS = intArrayOf(0, 2, 4, 5, 7, 9, 11)

        private fun accidental(alter: Int) = if (alter >= 0) "#".repeat(alter) else "b".repeat(-alter)

        /** "C4", "F#5", "Bb3" (always English names). */
        fun parse(text: String): StaffNote {
            val letter = "CDEFGAB".indexOf(text[0])
            require(letter >= 0) { "No note: $text" }
            val rest = text.drop(1)
            return StaffNote(rest.trimStart('#', 'b').toInt() * 7 + letter, rest.count { it == '#' } - rest.count { it == 'b' })
        }
    }
}

/** [bottom] is the step of the lowest line. */
enum class Clef(val label: String, val bottom: Int) {
    TREBLE("Violinschlüssel", 30),
    BASS("Bassschlüssel", 18);

    /** Lines and spaces counted from the lowest line: 0 = that line, 1 = the space above, 8 = the top line. */
    fun position(note: StaffNote): Int = note.step - bottom

    fun noteAt(position: Int, alter: Int = 0) = StaffNote(bottom + position, alter)

    /** "auf der 2. Linie", "im 1. Zwischenraum", "auf der 1. Hilfslinie unter dem System" ... */
    fun describe(note: StaffNote): String {
        val p = position(note)
        return when {
            p in 0..8 -> if (p % 2 == 0) "auf der ${p / 2 + 1}. Linie von unten" else "im ${p / 2 + 1}. Zwischenraum von unten"
            p == -1 -> "direkt unter der untersten Linie"
            p == 9 -> "direkt über der obersten Linie"
            else -> {
                val line = (if (p < 0) -p else p - 8) / 2
                val side = if (p < 0) "unter" else "über"
                if (p % 2 == 0) "auf der $line. Hilfslinie $side dem System" else "$side der $line. Hilfslinie $side dem System"
            }
        }
    }
}

/** Key signatures by the number of sharps (positive) or flats (negative). */
object KeySignature {
    /** Letters in the order their sharps appear; flats come the other way round. */
    private val SHARPS = intArrayOf(3, 0, 4, 1, 5, 2, 6)

    /** Where the signs lie in the treble clef, as positions; the bass clef has them two lower. */
    private val SHARP_POSITIONS = intArrayOf(8, 5, 9, 6, 3, 7, 4)
    private val FLAT_POSITIONS = intArrayOf(4, 7, 3, 6, 2, 5, 1)

    fun letters(fifths: Int): List<Int> = if (fifths >= 0) SHARPS.take(fifths) else SHARPS.reversed().take(-fifths)

    fun alter(fifths: Int, letter: Int): Int = when (letter) {
        !in letters(fifths) -> 0
        else -> if (fifths > 0) 1 else -1
    }

    fun positions(fifths: Int, clef: Clef): List<Int> =
        (if (fifths >= 0) SHARP_POSITIONS else FLAT_POSITIONS).take(abs(fifths)).map { if (clef == Clef.BASS) it - 2 else it }

    /** The major key with this signature: 2 = D. */
    fun major(fifths: Int): Key = Key((fifths * 7).mod(12), minor = false)

    fun minor(fifths: Int): Key = Key((fifths * 7 + 9).mod(12), minor = true)
}

enum class NoteValue(val label: String, val beats: Double) {
    WHOLE("Ganze Note", 4.0),
    HALF("Halbe Note", 2.0),
    QUARTER("Viertelnote", 1.0),
    EIGHTH("Achtelnote", 0.5);

    val restLabel: String
        get() = when (this) { WHOLE -> "Ganze Pause"; HALF -> "Halbe Pause"; QUARTER -> "Viertelpause"; EIGHTH -> "Achtelpause" }
}

/** Notes struck together; none = a rest. */
data class ScoreEvent(val notes: List<StaffNote>, val value: NoteValue = NoteValue.QUARTER, val dotted: Boolean = false) {
    val beats: Double get() = value.beats * if (dotted) 1.5 else 1.0
    val isRest: Boolean get() = notes.isEmpty()
}

/** A line of written music. Without a [meter] it has no bar lines. */
data class Score(
    val events: List<ScoreEvent>,
    val clef: Clef = Clef.TREBLE,
    /** Sharps (+) or flats (-) after the clef. */
    val key: Int = 0,
    /** Quarters per bar. */
    val meter: Int? = null,
    /** Quarters before the first full bar. */
    val pickup: Double = 0.0,
) {
    /** When each event starts, in quarters. */
    val starts: List<Double> get() = events.runningFold(0.0) { at, e -> at + e.beats }.dropLast(1)

    val beats: Double get() = events.sumOf { it.beats }

    /** The bar of each event, counted from 0. */
    val bars: List<Int>
        get() {
            val m = meter ?: return events.map { 0 }
            val shift = if (pickup > 0) m - pickup else 0.0
            return starts.map { ((it + shift + 1e-6) / m).toInt() }
        }

    /** As sound: [bpm] quarters per minute, moved by [transpose] semitones. */
    fun sound(bpm: Double = 100.0, transpose: Int = 0): List<Note> {
        val beat = 60.0 / bpm
        return events.zip(starts).flatMap { (e, start) ->
            e.notes.map { Note(it.pitch + transpose, start * beat, (start + e.beats * 0.95) * beat, 90) }
        }
    }

    companion object {
        /** One note or chord on its own. */
        fun of(vararg notes: StaffNote, clef: Clef = Clef.TREBLE, value: NoteValue = NoteValue.WHOLE) =
            Score(listOf(ScoreEvent(notes.toList(), value)), clef)

        /** Quarters one after the other, without a meter. */
        fun line(notes: List<StaffNote>, clef: Clef = Clef.TREBLE) = Score(notes.map { ScoreEvent(listOf(it)) }, clef)

        /**
         * "E4 F#4*.5 r D4*1.5 C4+E4+G4*2": notes with their length in quarters (1 when left out), r is a rest,
         * + strikes notes together, | is only there to be read.
         */
        fun parse(text: String, clef: Clef = Clef.TREBLE, key: Int = 0, meter: Int? = 4, pickup: Double = 0.0): Score {
            val events = text.split(' ', '\n').filter { it.isNotBlank() && it != "|" }.map { token ->
                val beats = token.substringAfter('*', "1").toDouble()
                val names = token.substringBefore('*')
                val value = NoteValue.entries.first { it.beats == beats || it.beats * 1.5 == beats }
                ScoreEvent(if (names == "r") emptyList() else names.split('+').map(StaffNote::parse), value, dotted = value.beats != beats)
            }
            return Score(events, clef, key, meter, pickup)
        }
    }
}

/** A chord as it stands on the staff: stacked in thirds from [root], the lowest [inversion] notes moved up an octave. */
data class StaffChord(val root: StaffNote, val quality: Quality, val inversion: Int = 0) {
    val notes: List<StaffNote>
        get() {
            val stacked = quality.intervals.map { interval ->
                // How many white keys above the root the note is written: a third is always two, a fifth four.
                val steps = when (interval) {
                    0 -> 0
                    1, 2 -> 1
                    3, 4 -> 2
                    5 -> 3
                    6, 7, 8 -> 4
                    9 -> if (quality == Quality.DIM7) 6 else 5
                    10, 11 -> 6
                    else -> 7 + (interval - 12) * 7 / 12
                }
                val natural = StaffNote(root.step + steps)
                natural.copy(alter = root.pitch + interval - natural.pitch)
            }
            return stacked.drop(inversion) + stacked.take(inversion).map { it.copy(step = it.step + 7) }
        }

    val chord: Chord get() = Chord(root.pitch % 12, quality, if (inversion == 0) null else notes.first().pitch % 12)

    /** Spelled like on the staff: "F#m", "Bb/D". */
    fun name(notation: Notation): String {
        val symbol = Chord(0, quality).name(notation).removePrefix("C")
        return root.name(notation) + symbol + if (inversion == 0) "" else "/" + notes.first().name(notation)
    }
}

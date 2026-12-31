package widder.core

import kotlinx.serialization.Serializable
import widder.music.KeySignature
import widder.music.NoteValue
import widder.music.Score
import widder.music.ScoreEvent
import widder.music.StaffNote
import kotlin.random.Random

/** When the reader shows where a note lies on the neck. */
@Serializable
enum class ReadingHelp(val label: String) { NEVER("Nie"), LATER("Nach 5 s"), ALWAYS("Immer") }

/** How a piece is played. */
@Serializable
enum class ReadingMode(val label: String, val text: String) {
    NOTES("Nach Noten", "Die Noten stehen da, du spielst sie."),
    BOTH("Erst hören, dann Noten", "Stück für Stück: Du hörst ein paar Töne und spielst sie nach Gehör – dann dieselben nach Noten."),
    EAR("Nach Gehör", "Eine Melodie kommt, du spielst sie nach. Danach siehst du, wie sie aussieht."),
}

/** Something to play from the page on the guitar: a [song], or [notes] in ever new lines. */
class ReadingPiece(val id: String, val title: String, val text: String, val notes: List<StaffNote>, val song: Score? = null, private val keys: List<Int> = listOf(0), private val walk: Boolean = true) {
    /**
     * A new page that goes on after [last]. Notes that went wrong ([shaky]: how often) come more often.
     */
    fun page(random: Random, last: StaffNote? = null, shaky: Map<StaffNote, Int> = emptyMap()): Score {
        song?.let { return it }
        val key = keys.random(random)
        // A flat may push the lowest one off the neck.
        val pool = notes.map { it.copy(alter = KeySignature.alter(key, it.letter)) }.filter { it.pitch >= LOWEST }
        var before = last
        val line = List(PAGE_BARS * 4) {
            val from = before
            val at = from?.let { f -> pool.indexOfFirst { it.step == f.step } } ?: -1
            // The same letter in another octave right after would be hard to tell from its ringing string.
            val options = pool.filter { from == null || (it.letter != from.letter || it.step == from.step) }
            val next = options.weighted(random) { n ->
                val far = if (at < 0 || !walk) 2 else kotlin.math.abs(pool.indexOf(n) - at)
                // Mostly steps and thirds, like a tune; now and then a leap.
                val near = when (far) { 0 -> if (walk) 0.5 else 0.1; 1 -> 3.0; 2 -> 1.6; 3, 4 -> 0.6; else -> 0.12 }
                near * (1 + 1.5 * (shaky[n] ?: 0).coerceAtMost(3))
            }
            before = next
            ScoreEvent(listOf(next))
        }
        return Score(line, key = key, meter = 4)
    }

    /** A tune of [count] notes to play back by ear, in a key and coming to rest at its end. */
    fun echo(random: Random, count: Int): Score {
        val line = page(random)
        val notes = line.events.take(count).map { it.notes[0] }.toMutableList()
        if (walk) {
            // The home chord of the key: there a tune sounds finished.
            val home = KeySignature.major(line.key).tonic
            val before = notes[count - 2]
            line.events.map { it.notes[0] }.plus(this.notes.map { it.copy(alter = KeySignature.alter(line.key, it.letter)) })
                .filter { it.pitch >= LOWEST && (it.pitch - home).mod(12) in listOf(0, 4, 7) && it.step != before.step && it.letter != before.letter }
                .minByOrNull { kotlin.math.abs(it.step - before.step) }?.let { notes[count - 1] = it }
        }
        val events = mutableListOf<ScoreEvent>()
        while (events.size < count) {
            val left = count - events.size
            // Now and then two quick ones, never the last.
            val quick = left > 2 && random.nextInt(4) == 0
            repeat(if (quick) 2 else 1) { events += ScoreEvent(listOf(notes[events.size]), if (quick) NoteValue.EIGHTH else if (left == 1) NoteValue.HALF else NoteValue.QUARTER) }
        }
        return Score(events, key = line.key)
    }

    /** The parts to hear and play one by one: a bar of an exercise, two of a song. */
    fun phrases(score: Score): List<IntRange> {
        val bars = score.bars
        return score.events.indices.groupBy { bars[it] / if (song != null) 2 else 1 }.values.map { it.first()..it.last() }
    }

    private fun <T> List<T>.weighted(random: Random, weight: (T) -> Double): T {
        val weights = map(weight)
        var left = random.nextDouble() * weights.sum()
        forEachIndexed { i, item ->
            left -= weights[i]
            if (left <= 0) return item
        }
        return last()
    }

    companion object {
        const val PAGE_BARS = 8

        /** The open low E as written, E3. */
        private const val LOWEST = 52

        private fun range(from: String, to: String) = (StaffNote.parse(from).step..StaffNote.parse(to).step).map(::StaffNote)
        private fun song(id: String, title: String, score: Score) = ReadingPiece(id, title, "", score.events.flatMap { it.notes }.distinct(), score)

        /** From the open strings up the neck; written as guitar music is, an octave above the sound. */
        val exercises = listOf(
            ReadingPiece("open", "Leere Saiten", "Sechs Noten, kein Griff", listOf("E3", "A3", "D4", "G4", "B4", "E5").map(StaffNote::parse), walk = false),
            ReadingPiece("thin", "Die zwei dünnen Saiten", "Oben im System, Bund 0–3", range("B4", "G5")),
            ReadingPiece("middle", "Die zwei mittleren Saiten", "Mitten im System, Bund 0–3", range("D4", "A4")),
            ReadingPiece("thick", "Die zwei dicken Saiten", "Unter dem System, Bund 0–3", range("E3", "C4")),
            ReadingPiece("first", "Die ganze erste Lage", "Alle sechs Saiten, Bund 0–3", range("E3", "G5")),
            ReadingPiece("keys", "Mit Vorzeichen", "Erste Lage in wechselnden Tonarten", range("E3", "G5"), keys = listOf(1, 2, 3, 4, -1, -2, -3)),
            ReadingPiece("neck", "Bis zum 12. Bund", "Das ganze Griffbrett", range("E3", "E6")),
        )

        /** The same for the piano, where notes sound as written. */
        val pianoExercises = listOf(
            ReadingPiece("p-five", "Fünf Töne", "C bis G, der Daumen liegt auf dem mittleren C", range("C4", "G4")),
            ReadingPiece("p-octave", "Eine Oktave", "Vom mittleren C bis zum nächsten", range("C4", "C5")),
            ReadingPiece("p-two", "Zwei Oktaven", "Bis über das System hinaus", range("C4", "C6")),
            ReadingPiece("p-keys", "Mit Vorzeichen", "Schwarze Tasten in wechselnden Tonarten", range("C4", "G5"), keys = listOf(1, 2, 3, 4, -1, -2, -3)),
        )

        val songs = listOf(
            song("haenschen", "Hänschen klein", NoteCourse.HAENSCHEN),
            song("entchen", "Alle meine Entchen", NoteCourse.ENTCHEN),
            song("twinkle", "Morgen kommt der Weihnachtsmann", NoteCourse.TWINKLE),
            song("ode", "Ode an die Freude", NoteCourse.ODE),
            song("jakob", "Bruder Jakob", NoteCourse.JAKOB),
            song("riff", "Tiefer Riff", NoteCourse.RIFF),
            song("stille", "Stille Nacht", NoteCourse.STILLE_NACHT),
            song("ode-d", "Ode in D-Dur", NoteCourse.ODE_D),
            song("greensleeves", "Greensleeves", NoteCourse.GREENSLEEVES),
        )
    }
}

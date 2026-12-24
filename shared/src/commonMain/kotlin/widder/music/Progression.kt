package widder.music

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** One chord of a progression, relative to the tonic so that every key works. */
@Serializable
data class ChordStep(
    /** Semitones of the root above the tonic, 0..11. */
    val offset: Int,
    val quality: Quality,
    /** How long it lasts, in bars. */
    val bars: Double = 1.0,
    /** Another bass note, in semitones above the tonic; null = the root. */
    val bass: Int? = null,
) {
    fun chord(tonic: Int): Chord = Chord((tonic + offset) % 12, quality, bass?.let { (tonic + it) % 12 })

    companion object {
        /** The lengths offered for a chord. */
        val LENGTHS = listOf(0.25, 0.5, 1.0, 2.0, 4.0)

        /** Stretching stops here: a chord held longer is no progression any more. */
        const val LONGEST = 16.0

        fun of(chord: Chord, tonic: Int, bars: Double = 1.0) =
            ChordStep((chord.root - tonic + 12) % 12, chord.quality, bars, chord.bass?.let { (it - tonic + 12) % 12 })
    }
}

/** A chord progression that repeats: "I V vi IV", a blues, one the user wrote. */
@Serializable
data class Progression(
    val name: String,
    val steps: List<ChordStep>,
    /** The tonic chord is minor: the key is called "a-Moll" and the degrees count from minor. */
    val minor: Boolean = false,
    val mode: Mode? = null,
) {
    val bars: Double get() = steps.sumOf { it.bars }

    /** How long every chord lasts, null when they differ. */
    val stepLength: Double? get() = steps.map { it.bars }.distinct().singleOrNull()

    /** Every chord [factor] times as long, so a blues keeps its form; null if one would leave the grid of quarter bars or get too long. */
    fun stretched(factor: Double): Progression? = copy(steps = steps.map { it.copy(bars = it.bars * factor) })
        .takeIf { p -> p.steps.all { it.bars in ChordStep.LENGTHS.first()..ChordStep.LONGEST && it.bars * 4 % 1.0 == 0.0 } }

    /** The same progression, whatever the lengths of its chords. */
    fun sameChords(other: Progression) =
        name == other.name && minor == other.minor && mode == other.mode && steps.map { it.copy(bars = 1.0) } == other.steps.map { it.copy(bars = 1.0) }

    fun key(tonic: Int) = Key(tonic, minor, mode)

    /** The chart of it, bars separated by "|", as [Progressions.parse] reads it. */
    fun chart(tonic: Int, notation: Notation = Notation()): String {
        val key = key(tonic)
        // Quarter bars: the chord's name where it starts, null while it is held.
        val cells = steps.flatMap { s -> List((s.bars * 4).roundToInt()) { q -> if (q == 0) key.chordName(s.chord(tonic), notation) else null } }
        return cells.chunked(4).joinToString(" | ") { bar ->
            // The shares [Progressions.parse] gives one to four chords in a bar; take the first that no chord starts inside of.
            val starts = when {
                bar.drop(1).all { it == null } -> listOf(0)
                bar.size < 4 -> bar.indices.filter { it == 0 || bar[it] != null }
                bar[1] == null && bar[3] == null -> listOf(0, 2)
                bar[1] == null -> listOf(0, 2, 3)
                else -> listOf(0, 1, 2, 3)
            }
            starts.joinToString(" ") { bar[it] ?: "%" }
        }
    }
}

/** How the notation spells the chords of this key: C#m in A major, Bbm in Ab major. */
fun Key.spelling(): Spelling {
    val major = (tonic + when {
        mode != null -> when (mode) { Mode.DORIAN -> 10; Mode.PHRYGIAN -> 8; Mode.LYDIAN -> 7; Mode.MIXOLYDIAN -> 5 }
        minor -> 3
        else -> 0
    }) % 12
    return when (major) {
        7, 2, 9, 4, 11, 6 -> Spelling.SHARPS
        5, 10, 3, 8, 1 -> Spelling.FLATS
        else -> Spelling.MIXED
    }
}

/**
 * The chord's name as this key has it: borrowed chords flat (Bb, the bVI in D major), the leading
 * tone of a minor key sharp (G#dim in A minor).
 */
fun Key.chordName(chord: Chord, notation: Notation = Notation()): String = chord.name(notation.copy(spelling = spellingOf(chord.root)))

private fun Key.spellingOf(root: Int): Spelling {
    val offset = (root - tonic + 12) % 12
    return when {
        offset in scale -> spelling()
        offset == 11 -> Spelling.SHARPS
        offset == 1 || offset == 3 || offset == 8 || offset == 10 -> Spelling.FLATS
        else -> spelling()
    }
}

/** The chord's notes from the root up, each on its own letter: E G# B, not E Ab B. */
fun Key.toneNames(chord: Chord, notation: Notation = Notation()): List<String> {
    val root = Chord.noteName(chord.root, Notation(spelling = spellingOf(chord.root)))
    val intervals = chord.quality.intervals
    return intervals.map { interval ->
        val pitch = (chord.root + interval) % 12
        // How many letters above the root.
        val steps = when (interval % 12) {
            0 -> 0
            1, 2 -> 1
            // Beside a major third it is a raised ninth.
            3 -> if (4 in intervals) 1 else 2
            4 -> 2
            5 -> 3
            6, 7, 8 -> 4
            9 -> if (chord.quality == Quality.DIM7) 6 else 5
            else -> 6
        }
        val letter = (LETTERS.indexOf(root[0]) + steps) % 7
        when ((pitch - NATURALS[letter] + 18) % 12 - 6) {
            0 -> if (notation.german && LETTERS[letter] == 'B') "H" else LETTERS[letter].toString()
            1 -> (if (notation.german && LETTERS[letter] == 'B') "H" else LETTERS[letter].toString()) + if (notation.german) "is" else "#"
            -1 -> when {
                !notation.german -> "${LETTERS[letter]}b"
                LETTERS[letter] == 'B' -> "B"
                LETTERS[letter] == 'A' || LETTERS[letter] == 'E' -> "${LETTERS[letter]}s"
                else -> "${LETTERS[letter]}es"
            }
            // Double accidentals are for theory books.
            else -> Chord.noteName(pitch, notation)
        }
    }.distinct()
}

private const val LETTERS = "CDEFGAB"
private val NATURALS = listOf(0, 2, 4, 5, 7, 9, 11)

/** Richer or plainer chords for the same progression. */
@Serializable
enum class ChordColor(val label: String) {
    WRITTEN("Wie notiert"), POWER("Powerchords"), TRIADS("Dreiklänge"), SEVENTHS("Septakkorde"), NINTHS("Mit None"), ;

    /** The step in this colour; sevenths and ninths are taken from the key, so V becomes a dominant and I a maj7. */
    fun apply(step: ChordStep, key: Key): ChordStep {
        val q = step.quality
        val third = when {
            4 in q.intervals -> 4
            3 in q.intervals -> 3
            else -> null
        }
        if (this == WRITTEN) return step
        // Diminished and augmented chords have no fifth to make a power chord of.
        if (this == POWER) return if (7 in q.intervals) step.copy(quality = Quality.POWER, bass = null) else step
        val triad = when {
            third == null -> return step
            third == 4 -> if (8 in q.intervals && 7 !in q.intervals) Quality.AUG else Quality.MAJOR
            6 in q.intervals && 7 !in q.intervals -> Quality.DIM
            else -> Quality.MINOR
        }
        if (this == TRIADS) return step.copy(quality = triad)
        fun inKey(interval: Int) = (step.offset + interval) % 12 in key.scale
        // Four notes and more already say which seventh they have.
        val seventh = when {
            q == Quality.DIM7 || q == Quality.HALF_DIM || q == Quality.MINOR_MAJ7 || q == Quality.AUG7 -> return step
            triad == Quality.DIM -> Quality.HALF_DIM
            triad == Quality.AUG -> Quality.AUG7
            triad == Quality.MINOR -> Quality.MINOR7
            11 in q.intervals -> Quality.MAJ7
            10 in q.intervals || (inKey(10) && !inKey(11)) -> Quality.DOM7
            else -> Quality.MAJ7
        }
        if (this == SEVENTHS || !inKey(2)) return step.copy(quality = seventh)
        return step.copy(
            quality = when (seventh) {
                Quality.MAJ7 -> Quality.MAJ9
                Quality.DOM7 -> Quality.DOM9
                Quality.MINOR7 -> Quality.MINOR9
                else -> seventh
            },
        )
    }
}

/** A family of ready-made progressions. */
class ProgressionGroup(val label: String, val all: List<Progression>)

object Progressions {
    /** [chart] is written with the tonic C, minor and dorian ones with A and so on. */
    private fun of(name: String, tonic: String, chart: String): Progression {
        val key = requireNotNull(Key.parse(tonic))
        val steps = requireNotNull(parse(chart)) { chart }
        return Progression(name, steps.map { (chord, bars) -> ChordStep.of(chord, key.tonic, bars) }, key.minor, key.mode)
    }

    /** The common property of songbooks: changes everybody plays, no one's composition. */
    val groups: List<ProgressionGroup> = listOf(
        ProgressionGroup(
            "Pop & Rock",
            listOf(
                of("Vier Akkorde", "C", "C | G | Am | F"),
                of("Von der vi aus", "C", "Am | F | C | G"),
                of("50er", "C", "C | Am | F | G"),
                of("Drei Akkorde", "C", "C | F | G | F"),
                of("Rock mit bVII", "C", "C | Bb | F | C"),
                of("Kanon", "C", "C | G | Am | Em | F | C | F | G"),
            ),
        ),
        ProgressionGroup(
            "Blues",
            listOf(
                of("12 Takte", "C", "C7 | % | % | % | F7 | % | C7 | % | G7 | F7 | C7 | G7"),
                of("Schneller Wechsel", "C", "C7 | F7 | C7 | % | F7 | % | C7 | % | G7 | F7 | C7 | G7"),
                of("8 Takte", "C", "C7 | G7 | F7 | % | C7 | G7 | C7 | G7"),
                of("Moll-Blues", "Am", "Am7 | % | % | % | Dm7 | % | Am7 | % | F7 | E7 | Am7 | E7"),
                of("Jazz-Blues", "C", "C7 | F7 | C7 | % | F7 | F#dim7 | C7 | A7 | Dm7 | G7 | C7 A7 | Dm7 G7"),
            ),
        ),
        ProgressionGroup(
            "Jazz",
            listOf(
                of("ii–V–I", "C", "Dm7 | G7 | Cmaj7 | %"),
                of("ii–V–i in Moll", "Am", "Bm7b5 | E7 | Am7 | %"),
                of("Turnaround", "C", "Cmaj7 | Am7 | Dm7 | G7"),
                of("Schneller Turnaround", "C", "Cmaj7 A7 | Dm7 G7 | Em7 A7 | Dm7 G7"),
                of("Quintfall", "Am", "Am7 | Dm7 | G7 | Cmaj7 | Fmaj7 | Bm7b5 | E7 | Am7"),
                of("Tritonus-Ersatz", "C", "Dm7 | Db7 | Cmaj7 | %"),
            ),
        ),
        ProgressionGroup(
            "Moll",
            listOf(
                of("Moll-Pop", "Am", "Am | F | C | G"),
                of("i–iv–V", "Am", "Am | Dm | E | Am"),
                of("Andalusisch", "Am", "Am | G | F | E"),
                of("Hymne", "Am", "Am | C | G | F"),
                of("Fallender Bass", "Am", "Am | Am/G | F | E"),
                of("Pendel", "Am", "Am | % | F | %"),
            ),
        ),
        ProgressionGroup(
            "Modal",
            listOf(
                of("Dorisch", "A-Dorisch", "Am7 | % | D7 | %"),
                of("Mixolydisch", "C-Mixolydisch", "C7 | % | Bb | %"),
                of("Lydisch", "C-Lydisch", "Cmaj7 | % | D | %"),
                of("Phrygisch", "E-Phrygisch", "Em | % | F | %"),
                of("Nur ein Akkord", "A-Dorisch", "Am7 | % | % | %"),
            ),
        ),
        ProgressionGroup(
            "Farbig",
            listOf(
                of("Moll-Subdominante", "C", "C | F | Fm | C"),
                of("bVI–bVII–I", "C", "C | Ab | Bb | C"),
                of("Mediante", "C", "C | E | F | Fm"),
                of("Terzen im Kreis", "C", "Cmaj7 | Abmaj7 | Emaj7 | Cmaj7"),
                of("Zwischendominanten", "C", "C E7 | Am A7 | Dm D7 | G7"),
            ),
        ),
    )

    val all: List<Progression> = groups.flatMap { it.all }

    /**
     * Reads a chart: "Am | F G | C | %". Bars are separated by "|" and share out their time among
     * their chords, "%" keeps the chord before; without any "|" every chord gets a bar of its own.
     * Null if something in it is no chord.
     */
    fun parse(text: String, german: Boolean = false): List<Pair<Chord, Double>>? {
        val measures = if ('|' in text) {
            text.split('|').map { it.trim() }.filter { it.isNotEmpty() }.map { words(it) }
        } else {
            words(text).flatMap { pieces(it, german) }.map { listOf(it) }
        }
        val out = mutableListOf<Pair<Chord, Double>>()
        for (measure in measures) {
            val tokens = measure.flatMap { pieces(it, german) }
            val lengths = when (tokens.size) {
                0 -> continue
                1 -> listOf(1.0)
                2 -> listOf(0.5, 0.5)
                3 -> listOf(0.5, 0.25, 0.25)
                4 -> List(4) { 0.25 }
                else -> return null
            }
            for ((token, bars) in tokens zip lengths) {
                if (token == "%") {
                    val (chord, before) = out.removeLastOrNull() ?: return null
                    out += chord to before + bars
                } else {
                    out += (Chord.parse(token, german) ?: return null) to bars
                }
            }
        }
        return out.takeIf { it.isNotEmpty() }
    }

    private fun words(text: String) = text.split(Regex("[\\s,;–—]+")).filter { it.isNotEmpty() && it != "-" }

    /** "Am-F-C" as three chords, while "C-7" stays the minor seventh it is. */
    private fun pieces(word: String, german: Boolean): List<String> =
        if (word == "%" || '-' !in word || Chord.parse(word, german) != null) listOf(word) else word.split('-').filter { it.isNotEmpty() }

    /** What the user typed as a progression of its own, with the tonic it is in; null if it cannot be read. */
    fun fromText(text: String, name: String, german: Boolean = false): Pair<Int, Progression>? {
        val chords = parse(text, german) ?: return null
        val key = detectKey(chords.map { it.first })
        return key.tonic to Progression(name, chords.map { (c, bars) -> ChordStep.of(c, key.tonic, bars) }, key.minor)
    }

    /** The key of the first chord if all the others belong to it, otherwise the one they fit best. */
    fun detectKey(chords: List<Chord>): Key {
        val first = chords.firstOrNull() ?: return Key(0, false)
        val home = Key(first.root, first.quality.isMinor)
        val triads = diatonic(home).map { it.offset to it.quality }.toSet()
        val fits = chords.all { chord ->
            val step = ChordColor.TRIADS.apply(ChordStep.of(chord, home.tonic), home)
            when {
                // Power and sus chords have no third to contradict the key.
                step.quality != Quality.MAJOR && step.quality != Quality.MINOR && step.quality != Quality.DIM -> step.offset in home.scale
                // The dominant of a minor key is usually major.
                else -> (step.offset to step.quality) in triads || (home.minor && step.offset == 7 && step.quality == Quality.MAJOR)
            }
        }
        return if (fits) home else Harmony.detectKey(chords) ?: home
    }

    /** The chords of the key, one per degree. */
    fun diatonic(key: Key): List<ChordStep> = key.scale.mapNotNull { root ->
        val tones = key.scale.map { (it - root + 12) % 12 }
        val quality = when {
            4 in tones && 7 in tones -> Quality.MAJOR
            3 in tones && 7 in tones -> Quality.MINOR
            3 in tones && 6 in tones -> Quality.DIM
            else -> return@mapNotNull null
        }
        ChordStep(root, quality)
    }

    /**
     * Chords from outside the key that sound at home in it: borrowed from the parallel key and the
     * dominants of its other degrees.
     */
    fun colourful(key: Key): List<ChordStep> {
        val inside = diatonic(key).map { it.offset to it.quality }.toSet()
        val borrowed = if (key.minor) {
            // Harmonic and melodic minor, the Neapolitan, the Picardy third.
            listOf(ChordStep(7, Quality.MAJOR), ChordStep(5, Quality.MAJOR), ChordStep(1, Quality.MAJOR), ChordStep(11, Quality.DIM), ChordStep(0, Quality.MAJOR))
        } else {
            listOf(ChordStep(5, Quality.MINOR), ChordStep(10, Quality.MAJOR), ChordStep(8, Quality.MAJOR), ChordStep(3, Quality.MAJOR), ChordStep(1, Quality.MAJOR))
        }
        val dominants = diatonic(key).filter { it.offset != 0 && it.quality != Quality.DIM }.map { ChordStep((it.offset + 7) % 12, Quality.DOM7) }
        return (borrowed + dominants).filter { (it.offset to it.quality) !in inside }.distinct()
    }

    /** Where a chord of a major or minor key likes to go next, by degree (0 = the tonic). */
    private val NEXT = mapOf(
        0 to listOf(3, 4, 5, 3, 1, 2), 1 to listOf(4, 4, 3), 2 to listOf(5, 3), 3 to listOf(4, 0, 1, 4),
        4 to listOf(0, 5, 3), 5 to listOf(3, 1, 4, 3), 6 to listOf(0, 2),
    )

    /** The lengths offered for a random progression, in bars. */
    val RANDOM_BARS = listOf(2, 4, 8, 12, 16)

    /** [random] filling [bars] bars with chords of [each] bars, but never fewer than two chords. */
    fun random(key: Key, random: Random, bars: Int, each: Double): Progression {
        val p = random(key, random, (bars / each).roundToInt().coerceAtLeast(2))
        return p.copy(steps = p.steps.map { it.copy(bars = each) })
    }

    /**
     * [length] chords nobody has written down: a walk through the key from the tonic along the usual
     * paths, now and then with a borrowed chord, and an ending that leads back to the start.
     */
    fun random(key: Key, random: Random, length: Int = 4): Progression {
        val degrees = diatonic(key)
        val steps = mutableListOf(degrees[0])
        var degree = 0
        while (steps.size < length) {
            val last = steps.size == length - 1
            // The diminished chord is a hard one to stop on; the tonic would end the loop too early.
            val options = NEXT.getValue(degree).filter { degrees[it].quality != Quality.DIM && it != degree && !(last && it == 0) }
            degree = (options.ifEmpty { listOf(3, 4) }).random(random)
            steps += degrees[degree]
        }
        if (length > 2 && random.nextInt(3) == 0) {
            // Something from outside before the last chord.
            steps[length - 2] = colourful(key).filter { it.quality == Quality.MAJOR || it.quality == Quality.MINOR }
                .filter { it.offset != steps[length - 1].offset && it.offset != 0 }.random(random)
        }
        return Progression("Zufall", steps, key.minor, key.mode)
    }
}

/** Notes for the chords of a progression, close together from chord to chord as on a piano. */
object Voicing {
    private const val LOW = 52
    private const val HIGH = 76
    private const val CENTER = 62.0

    /** The bass note: root (or slash note) between E2 and D#3. */
    fun bass(chord: Chord): Int = 40 + ((chord.bass ?: chord.root) - 4 + 12) % 12

    /**
     * One voicing per chord, low to high, without the bass: of all inversions the one the hand has
     * to move least for.
     */
    fun lead(chords: List<Chord>): List<List<Int>> {
        var before: List<Int>? = null
        return chords.map { chord ->
            val options = inversions(chord)
            val last = before
            val best = if (last == null) options.minBy { abs(it.average() - CENTER) } else options.minBy { movement(last, it) + abs(it.average() - CENTER) * 0.15 }
            before = best
            best
        }
    }

    /** How far the voices travel in all, each to the nearest note of the other chord. */
    fun movement(from: List<Int>, to: List<Int>): Double =
        (from.sumOf { a -> to.minOf { abs(it - a) } } + to.sumOf { b -> from.minOf { abs(it - b) } }) / 2.0

    private fun inversions(chord: Chord): List<List<Int>> {
        // Root first; five and more notes leave the root to the bass, or the hand has too much to hold.
        val tones = chord.quality.intervals.map { it % 12 }.distinct().let { t -> if (t.size > 4) t - 0 else t }.map { (chord.root + it) % 12 }.sorted()
        val out = mutableListOf<List<Int>>()
        for (start in LOW..LOW + 11 + 12) {
            if (start % 12 !in tones) continue
            val notes = (start until start + 12).filter { it % 12 in tones }
            if (notes.last() <= HIGH) out += notes
        }
        return out
    }
}

/** A scale that works over the whole progression, or null when its chords leave the key. */
fun Progression.scaleHint(tonic: Int, notation: Notation = Notation()): String? {
    val key = key(tonic)
    val note = Chord.noteName(tonic, notation)
    val home = steps.filter { it.offset == 0 }
    return when {
        steps.isEmpty() -> null
        mode != null -> key.name(notation)
        // A dominant seventh as the resting place: a blues.
        !minor && home.isNotEmpty() && home.all { it.quality == Quality.DOM7 } -> "$note-Moll-Pentatonik (Blues)"
        // In minor the dominant may be major: the usual exception.
        steps.any { s -> !(minor && s.offset == 7) && s.quality.intervals.any { (s.offset + it) % 12 !in key.scale } } -> null
        minor -> "$note-Moll-Pentatonik"
        else -> "$note-Dur-Pentatonik"
    }
}

package widder.core

import kotlinx.serialization.Serializable
import widder.music.Chord
import widder.music.Key
import widder.music.Notation
import widder.music.Quality
import widder.music.chordName
import kotlin.random.Random

/**
 * The bubbles of the mind map: the tonic in the middle and, clockwise around it, the degrees of
 * the major key plus the two chords most often borrowed from minor and mixolydian.
 */
@Serializable
enum class MapDegree(val label: String, val offset: Int, val quality: Quality, val role: String) {
    I("I", 0, Quality.MAJOR, "Tonika"),
    II("ii", 2, Quality.MINOR, "Subdominantparallele"),
    III("iii", 4, Quality.MINOR, "Dominantparallele"),
    IV("IV", 5, Quality.MAJOR, "Subdominante"),
    IV_MINOR("iv", 5, Quality.MINOR, "Moll-Subdominante (aus Moll geliehen)"),
    V("V", 7, Quality.MAJOR, "Dominante"),
    VI("vi", 9, Quality.MINOR, "Tonikaparallele"),
    FLAT_VII("bVII", 10, Quality.MAJOR, "Rock-Klassiker (aus Mixolydisch geliehen)"),
    VII("vii°", 11, Quality.DIM, "Leittonakkord"),
    ;

    /** The chord on this degree when [tonic] (a pitch or pitch class) is the I. */
    fun chord(tonic: Int): Chord = Chord((tonic + offset) % 12, quality)

    /** The chord's name as the key spells it: C#m in A major, but Bbm in Ab major. */
    fun chordName(tonic: Int, notation: Notation): String {
        return Key(tonic % 12, false).chordName(chord(tonic), notation)
    }

    /** Its notes in root position around the tonic at MIDI pitch [tonic]: the root at most a tritone above it. */
    fun pitches(tonic: Int): List<Int> {
        val root = tonic + if (offset > 6) offset - 12 else offset
        return quality.intervals.map { root + it }
    }

    companion object {
        /** Everything around the I. */
        val around: List<MapDegree> = entries - I
    }
}

/** Chords the user played in for the mind map, one clip per degree, all in one key. */
@Serializable
data class MindMapSet(
    val id: String,
    val name: String,
    /** Pitch class of the I, 0 = C. */
    val key: Int = 9,
    val clips: Map<MapDegree, Clip> = emptyMap(),
    val created: Long = 0,
) {
    /** What the quiz can ask for: the degrees with a recording. */
    val targets: List<MapDegree> get() = MapDegree.around.filter { it in clips }

    val missing: List<MapDegree> get() = MapDegree.entries.filter { it !in clips }

    /** The quiz always starts from the I, and with a single bubble there would be nothing to choose. */
    val playable: Boolean get() = MapDegree.I in clips && targets.size >= 2
}

/** One exercise of the mind map that was answered, to look at and play again. */
data class MindMapStep(val tonic: Int, val target: MapDegree, val choice: MapDegree) {
    val right: Boolean get() = target == choice
}

/** Under which key the user's own notes are kept. */
object OwnNotes {
    fun of(degree: MapDegree) = "map:${degree.name}"
    fun ofItem(item: String) = "note:$item"
}

object MindMap {
    const val ROUNDS = 10

    /** One of [targets], but not the one just asked. */
    fun nextTarget(targets: List<MapDegree>, last: MapDegree?, random: Random): MapDegree =
        (targets.filter { it != last }.ifEmpty { targets }).random(random)

    /** The I of a round with the built-in sound: C3 to B3, as a MIDI pitch. */
    fun randomTonic(random: Random): Int = tonic(random.nextInt(12))

    /** The I in the [key] chosen, a pitch class. */
    fun tonic(key: Int): Int = 48 + key.mod(12)
}

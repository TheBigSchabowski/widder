package widder.core

import kotlinx.serialization.Serializable
import widder.music.Chord
import widder.music.Key
import widder.music.Mode
import widder.music.Notation
import widder.music.Quality
import widder.music.chordName
import widder.music.spelling
import kotlin.random.Random

/**
 * The bubbles of the mind map: the tonic in the middle and, clockwise around it, the degrees of
 * the selected church mode (plus the two classic borrowed chords in major).
 * Existing major enum names are preserved untouched for backward compatibility with saved sets.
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
    // Additional diatonic degrees for minor, dorian, phrygian, lydian and mixolydian modes:
    I_MINOR("i", 0, Quality.MINOR, "Moll-Tonika"),
    FLAT_II("bII", 1, Quality.MAJOR, "Phrygische 2. Stufe (Neapolitaner)"),
    II_MAJOR("II", 2, Quality.MAJOR, "Lydische 2. Stufe (Charakter-Akkord mit #4)"),
    II_DIM("ii°", 2, Quality.DIM, "Verminderte 2. Stufe"),
    FLAT_III("bIII", 3, Quality.MAJOR, "Dur-Parallele"),
    III_DIM("iii°", 4, Quality.DIM, "Verminderte 3. Stufe"),
    SHARP_IV_DIM("#iv°", 6, Quality.DIM, "Lydischer Tritonus-Akkord (#4)"),
    V_MINOR("v", 7, Quality.MINOR, "Moll-Dominante"),
    V_DIM("v°", 7, Quality.DIM, "Verminderte 5. Stufe"),
    FLAT_VI("bVI", 8, Quality.MAJOR, "Subdominantparallele (b6)"),
    VI_DIM("vi°", 9, Quality.DIM, "Dorische 6. Stufe (Charakterton)"),
    FLAT_VII_MINOR("bvii", 10, Quality.MINOR, "Moll auf b7"),
    VII_MINOR("vii", 11, Quality.MINOR, "Lydische 7. Stufe (mit #4)"),
    // Natural-minor labels matching Harmony.numeral (relative to aeolian rather than major):
    III_MAJOR("III", 3, Quality.MAJOR, "Dur-Parallele"),
    VI_MAJOR("VI", 8, Quality.MAJOR, "Subdominantparallele"),
    VII_MAJOR("VII", 10, Quality.MAJOR, "Untertonika"),
    ;

    /** The chord on this degree when [tonic] (a pitch or pitch class) is the home chord. */
    fun chord(tonic: Int): Chord = Chord((tonic + offset) % 12, quality)

    /** The chord's name as the major key spells it: C#m in A major, but Bbm in Ab major. */
    fun chordName(tonic: Int, notation: Notation): String {
        return Key(tonic % 12, false).chordName(chord(tonic), notation)
    }

    /** Its notes in root position around the tonic at MIDI pitch [tonic]: the root at most a tritone above it. */
    fun pitches(tonic: Int): List<Int> {
        val root = tonic + if (offset > 6) offset - 12 else offset
        return quality.intervals.map { root + it }
    }

    companion object {
        /** Everything around the I in the classic major mind map (kept for backward compatibility). */
        val around: List<MapDegree> = listOf(II, III, IV, IV_MINOR, V, VI, FLAT_VII, VII)
    }
}

/** Church modes selectable for the Mind Map, including borrowed chords for major. */
@Serializable
enum class MindMapMode(
    val label: String,
    val description: String,
    val tonic: MapDegree,
    val around: List<MapDegree>,
    val minor: Boolean,
    val mode: Mode? = null,
) {
    MAJOR(
        "Dur",
        "Ionisch – die sieben Dur-Stufen plus Moll-Subdominante (iv) und bVII",
        MapDegree.I,
        MapDegree.around,
        minor = false,
    ),
    MINOR(
        "Moll",
        "Äolisch – plus Dur-Dominante (V) aus harmonisch Moll",
        MapDegree.I_MINOR,
        listOf(MapDegree.II_DIM, MapDegree.III_MAJOR, MapDegree.IV_MINOR, MapDegree.V_MINOR, MapDegree.V, MapDegree.VI_MAJOR, MapDegree.VII_MAJOR),
        minor = true,
    ),
    DORIAN(
        "Dorisch",
        "Moll mit großer Sexte – charakteristisch sind die Dur-IV und vi°",
        MapDegree.I_MINOR,
        listOf(MapDegree.II, MapDegree.FLAT_III, MapDegree.IV, MapDegree.V_MINOR, MapDegree.VI_DIM, MapDegree.FLAT_VII),
        minor = true,
        mode = Mode.DORIAN,
    ),
    PHRYGIAN(
        "Phrygisch",
        "Moll mit kleiner Sekunde – prägnant ist die bII direkt über der Tonika",
        MapDegree.I_MINOR,
        listOf(MapDegree.FLAT_II, MapDegree.FLAT_III, MapDegree.IV_MINOR, MapDegree.V_DIM, MapDegree.FLAT_VI, MapDegree.FLAT_VII_MINOR),
        minor = true,
        mode = Mode.PHRYGIAN,
    ),
    LYDIAN(
        "Lydisch",
        "Dur mit übermäßiger Quarte (#4) – schwebend durch II, #iv° und vii",
        MapDegree.I,
        listOf(MapDegree.II_MAJOR, MapDegree.III, MapDegree.SHARP_IV_DIM, MapDegree.V, MapDegree.VI, MapDegree.VII_MINOR),
        minor = false,
        mode = Mode.LYDIAN,
    ),
    MIXOLYDIAN(
        "Mixolydisch",
        "Dur mit kleiner Septime (b7) – offen und rockig durch v und bVII",
        MapDegree.I,
        listOf(MapDegree.II, MapDegree.III_DIM, MapDegree.IV, MapDegree.V_MINOR, MapDegree.VI, MapDegree.FLAT_VII),
        minor = false,
        mode = Mode.MIXOLYDIAN,
    ),
    ;

    /** Tonic in the centre followed clockwise by all surrounding degrees. */
    val degrees: List<MapDegree> get() = listOf(tonic) + around

    fun key(tonicPitch: Int): Key = Key(tonicPitch.mod(12), minor = minor, mode = mode)

    /** Formatted name in the chosen notation, e.g. "C-Lydisch", "cis-Moll", "D-Dorisch", "Es-Dur". */
    fun keyName(tonicPitch: Int, notation: Notation): String {
        val k = key(tonicPitch)
        val note = Chord.noteName(k.tonic, notation.copy(spelling = k.spelling()))
        return when {
            mode != null -> "$note-${mode.german}"
            minor -> "${note.lowercase()}-Moll"
            else -> "$note-Dur"
        }
    }

    /** Spells [degree] properly inside this mode's key (e.g. F#dim for #iv° in C Lydian, Bm for vii). */
    fun chordName(degree: MapDegree, tonicPitch: Int, notation: Notation): String {
        return key(tonicPitch).chordName(degree.chord(tonicPitch), notation)
    }
}

/** Chords the user played in for the mind map, one clip per degree, all in one key and mode. */
@Serializable
data class MindMapSet(
    val id: String,
    val name: String,
    /** Pitch class of the tonic, 0 = C. */
    val key: Int = 9,
    val clips: Map<MapDegree, Clip> = emptyMap(),
    val created: Long = 0,
    val mode: MindMapMode = MindMapMode.MAJOR,
) {
    /** What the quiz can ask for: the mode's surrounding degrees with a recording. */
    val targets: List<MapDegree> get() = mode.around.filter { it in clips }

    val missing: List<MapDegree> get() = mode.degrees.filter { it !in clips }

    /** The quiz always starts from the tonic degree, and with a single bubble there would be nothing to choose. */
    val playable: Boolean get() = mode.tonic in clips && targets.size >= 2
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

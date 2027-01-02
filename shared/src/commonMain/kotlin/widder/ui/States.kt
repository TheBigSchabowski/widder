package widder.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import widder.audio.Looper
import widder.audio.Pcm
import widder.audio.VibratoResult
import widder.core.Card
import widder.core.ChordRound
import widder.core.Clip
import widder.core.DeckKind
import widder.core.Grade
import widder.core.IncomingFile
import widder.core.MapDegree
import widder.core.MindMapMode
import widder.core.MindMapSet
import widder.core.MindMapStep
import widder.core.PickKind
import widder.core.Progress
import widder.core.VibratoSettings

sealed interface Screen {
    data object Home : Screen
    data class Decks(val kind: DeckKind) : Screen
    data class Browse(val deckId: String) : Screen
    data object EditCard : Screen
    data class Review(val deckId: String) : Screen
    data class Train(val deckId: String) : Screen
    data object Settings : Screen
    data object Tiles : Screen
    data object Help : Screen

    /** Drone, drums and the vibrato trainer. */
    data object Practice : Screen

    /** From the I to the chord one hears: what sounds, then the start. */
    data object MindMap : Screen
    data object MindMapQuiz : Screen

    /** Playing in the chords of one [MindMapSet]. */
    data class MindMapEdit(val setId: String) : Screen

    /** Reading music: the path of lessons, one lesson, and a minute against the clock. */
    data object Notes : Screen
    data object NoteLesson : Screen
    data object NoteSprint : Screen

    /** Notes to play from the page, on a real guitar. */
    data object NoteReader : Screen

    /** One field of the gesture grid, counted row by row. */
    data class EditTile(val index: Int, val learn: Boolean = false) : Screen

    /** Screens where the time counts towards the reward picture. */
    val isStudy: Boolean get() = this is Review || this is Train || this == MindMapQuiz || isNotes

    /** Reading music: letters are notes there, and quick taps are playing. */
    val isNotes: Boolean get() = this == NoteLesson || this == NoteSprint || this == NoteReader
}

/** What the platform does for the app: file dialogs and the microphone permission. */
interface PlatformHooks {
    fun pickFiles(kind: PickKind, onResult: (List<IncomingFile>) -> Unit)

    fun requestMicrophone(onResult: (Boolean) -> Unit) = onResult(true)

    /** The Mac takes files dropped onto the window; the hint is only shown there. */
    val canDropFiles: Boolean get() = false

    /** Asks where to save [bytes] (named [suggestedName]); [onDone] gets where it went, or null. */
    fun saveFile(suggestedName: String, bytes: ByteArray, onDone: (String?) -> Unit) = onDone(null)

    /** A real keyboard: the prefix shortcuts are offered and shown. */
    val keyboard: Boolean get() = false

    /** Key combinations written the Mac way (⌃B) rather than spelled out (Strg+B). */
    val macKeys: Boolean get() = true

    /**
     * Practice sound is playing or the looper records ([audio] says what) or all has stopped
     * (null): Android keeps the app running in the background with a notification meanwhile.
     */
    fun backgroundAudio(audio: BackgroundAudio?) = Unit

    /**
     * Called when decks, progress, or practice state change so Android home-screen widgets
     * (due counts, deck names, drone state) can refresh immediately.
     */
    fun updateWidgets() = Unit

    /** Folders the user can see; null where decks cannot be linked to one. */
    val folders: widder.core.FolderAccess? get() = null
}

/** What goes on while the app may be in the background: [text] for the notification, and whether the microphone is in use. */
data class BackgroundAudio(val text: String, val microphone: Boolean = false)

object NoPlatform : PlatformHooks {
    override fun pickFiles(kind: PickKind, onResult: (List<IncomingFile>) -> Unit) = onResult(emptyList())
}

/** Where a clip lives: on the card being edited, or directly on a stored card (from a review). */
sealed interface ClipTarget {
    val back: Boolean

    data class Editor(override val back: Boolean) : ClipTarget
    data class StoredCard(val cardId: String, override val back: Boolean) : ClipTarget

    /** One degree of a [MindMapSet]. */
    data class MindMap(val setId: String, val degree: MapDegree) : ClipTarget {
        override val back get() = false
    }
}

class CardEditor(val original: Card?, val deckId: String, val kind: DeckKind) {
    var front by mutableStateOf(original?.front ?: "")
    var back by mutableStateOf(original?.back ?: "")
    var frontAudio by mutableStateOf(original?.frontAudio)
    var backAudio by mutableStateOf(original?.backAudio)
    var answer by mutableStateOf(original?.answer?.joinToString(" ") ?: "")
    var tags by mutableStateOf(original?.tags?.joinToString(" ") ?: "")
    var key by mutableStateOf(original?.key ?: "")
    var label by mutableStateOf(original?.label ?: "")
    var notes by mutableStateOf(original?.notes ?: "")
    var voicing by mutableStateOf(original?.voicing ?: "")

    fun clip(back: Boolean): Clip? = if (back) backAudio else frontAudio
    fun setClip(back: Boolean, clip: Clip?) {
        if (back) backAudio = clip else frontAudio = clip
    }
}

/** [seed] mixes the order of the cards (see Queue); null = the order they were made. */
class ReviewSession(val deckId: String, var seed: Int? = null) {
    var card by mutableStateOf<Card?>(null)
    var showAnswer by mutableStateOf(false)
    var shownAt = 0L

    /** Before the last answer, for undo. */
    var undo by mutableStateOf<Pair<Card, Progress>?>(null)
    var answered by mutableIntStateOf(0)
    var nextDue by mutableStateOf<Long?>(null)
}

class TrainSession(val deckId: String, var seed: Int? = null) {
    var card by mutableStateOf<Card?>(null)
    var round by mutableStateOf<ChordRound?>(null)

    /** Bumped after every move, because [ChordRound] itself is not observable. */
    var version by mutableIntStateOf(0)
    var suggested by mutableStateOf<Grade?>(null)
    var startedAt = 0L
    var combo by mutableIntStateOf(0)
    var gained by mutableIntStateOf(0)
    var answered by mutableIntStateOf(0)
    var correct by mutableIntStateOf(0)
    var nextDue by mutableStateOf<Long?>(null)
}

/** Ten rounds of the mind map in [mode]; [set] null = the built-in sound in a new key every round. */
class MindMapSession(val set: MindMapSet?, val mode: MindMapMode = set?.mode ?: MindMapMode.MAJOR) {
    /** The central home degree ("I" in major/lydian/mixolydian, "i" in minor/dorian/phrygian). */
    val tonicDegree: MapDegree get() = mode.tonic

    /** All degrees placed around the centre in this mode. */
    val around: List<MapDegree> get() = mode.around

    /** The degrees that can be asked and chosen. */
    val targets: List<MapDegree> = set?.targets ?: mode.around

    var round by mutableIntStateOf(0)

    /** MIDI pitch of the tonic with the built-in sound, else the set's key. */
    var tonic by mutableIntStateOf(set?.key ?: 0)
    var target by mutableStateOf(targets.first())
    var choice by mutableStateOf<MapDegree?>(null)
    var checked by mutableStateOf(false)

    /** The chord names are shown before the answer. */
    var peek by mutableStateOf(false)
    var answered by mutableIntStateOf(0)
    var correct by mutableIntStateOf(0)
    var combo by mutableIntStateOf(0)
    var gained by mutableIntStateOf(0)
    var done by mutableStateOf(false)
    val right: Boolean get() = checked && choice == target

    /** The round was answered before and taken back: another go is for practice and does not count. */
    var counted by mutableStateOf(false)

    /** What was answered so far, oldest first. */
    val steps = mutableStateListOf<MindMapStep>()

    /** Set while looking back: the step whose path lies on the map, black, to be played again. */
    var looking by mutableStateOf<Int?>(null)

    /** While looking back: all the steps as one path instead of a single one. */
    var whole by mutableStateOf(false)

    /** How far along [path] the user has come; 0 = at the tonic. */
    var walked by mutableIntStateOf(0)

    /** The bubble tapped that is not next on the path. */
    var strayed by mutableStateOf<MapDegree?>(null)

    /** The bubble sounding while the path is played, as a place on it. */
    var sounding by mutableStateOf<Int?>(null)

    /** The path to play again, from the tonic; empty while the quiz goes on. */
    val path: List<MapDegree>
        get() {
            val at = looking ?: return emptyList()
            return listOf(tonicDegree) + if (whole) steps.map { it.target } else listOf(steps[at].target)
        }

    /** The tonic of what is on screen: while looking back, that of the step, and one for the whole path. */
    val home: Int get() = looking?.let { if (whole) steps.last().tonic else steps[it].tonic } ?: tonic
    val arrived: Boolean get() = looking != null && walked == path.lastIndex
}

class AudioEditorState(val target: ClipTarget, val clip: Clip, val source: Pcm) {
    var edit by mutableStateOf(clip.edit)
    val peaks: FloatArray = source.peaks(800)
    val sourcePeak: Float = source.peak().coerceAtLeast(1e-4f)
    var playing by mutableStateOf(false)

    /** Where in the source the current playback started, to place the play head. */
    var playOffset = 0.0
    var playsOriginal = false
    val duration: Double get() = source.duration
    val selectionEnd: Double get() = edit.trimEnd ?: duration
}

/**
 * [quick]: started from a tile or shortcut; throwing the recording away throws the new card away too.
 * [next]: the degrees of a mind map set still to be recorded after this one, in a row.
 */
class RecordingState(val target: ClipTarget, val quick: Boolean = false, val next: List<MapDegree> = emptyList()) {
    var started = 0L
}

/** A few files waiting to be imported into a chord set, with their answers still editable. */
class ImportPreview(val deckId: String, items: List<Item>) {
    class Item(val file: IncomingFile, answer: String, val fromMidi: Boolean) {
        var answer by mutableStateOf(answer)
        var include by mutableStateOf(true)
    }

    val items: List<Item> = items
}

sealed interface DeckDialog {
    data class New(val kind: DeckKind) : DeckDialog
    data class Options(val deckId: String) : DeckDialog
}

/** An action that needs a deck and has none yet: the user picks one. */
/** Lights up field [index] for a moment; [serial] tells two flashes on the same field apart. */
class TileFlash(val index: Int, val label: String, val serial: Int)

class DeckPick(val kind: widder.core.ActionKind)

/** The shortcut being edited in the settings; null = a new one. */
class ShortcutEdit(val key: Char?)

class Confirm(val title: String, val text: String, val action: String, val run: () -> Unit)

class RewardImages(val sharp: ImageBitmap, val blurred: ImageBitmap)

/** Keys the desktop app forwards while learning. */
enum class KeyCommand { SPACE, ENTER, ONE, TWO, THREE, FOUR, UNDO, REPLAY, EDIT, KEYBOARD, SHUFFLE, BACKSPACE, ESCAPE, DRONE, TAP, FASTER, SLOWER, VIBRATO, TONE, RANDOM, LOOP, OVERDUB, CHORDS, LEFT, RIGHT }

/** One go at copying the model vibrato: the pitch as heard while recording, then what was measured. */
class VibratoTake(val target: VibratoSettings, val tuning: Double, val started: Long) {
    /** Seconds since the start and cents from the note (NaN while nothing clear sounds), one per look. */
    val live = mutableStateListOf<Pair<Float, Float>>()
    var recording by mutableStateOf(true)
    var analysing by mutableStateOf(false)
    var result by mutableStateOf<VibratoResult?>(null)
    var pcm: Pcm? = null
}

enum class LoopPhase { RECORDING, CLOSING, READY }

/** The looper's one recording: while it is made, while it waits for the bar line, then ready to repeat. */
class LoopTake(
    /** Set when recorded to the drums: the loop is cut on their bar lines. */
    val sync: Looper.Sync?,
    val started: Long,
) {
    var phase by mutableStateOf(LoopPhase.RECORDING)
    var seconds by mutableStateOf(0.0)
    /** Bars recorded so far (from the loop's first bar line), when locked to the drums. */
    var bar by mutableStateOf(0.0)
    /** Bars the loop spans; 0 for a free loop. */
    var bars by mutableStateOf(0)
    var pcm: Pcm? = null
    /** The first recording and each overdub on top of it. */
    var layers by mutableStateOf(1)
    var overdubbing by mutableStateOf(false)
    /** The loop before each overdub, newest last. */
    val undo = ArrayDeque<FloatArray>()
}

/** Playing along with the vibrato trainer, live: the recent pitch and the swing measured just now. */
class VibratoLive(val started: Long) {
    /** Seconds since the start and cents from the note (NaN while nothing clear sounds); only the last pass is kept. */
    val trace = mutableStateListOf<Pair<Float, Float>>()
    var result by mutableStateOf<VibratoResult?>(null)

    /** The last [RECENT] readings (3 s), for measuring the swing. */
    val recent = ArrayDeque<Float>()

    /** Adds a point and forgets what is older than one pass of [seconds]. */
    fun add(t: Float, cents: Float, seconds: Float) {
        recent.addLast(cents)
        while (recent.size > RECENT) recent.removeFirst()
        trace += t to cents
        val cut = trace.indexOfFirst { it.first >= t - seconds }
        if (cut > 0) trace.removeRange(0, cut)
    }

    companion object {
        const val RECENT = 300
    }
}

/** The pitch picture's last minute: seconds since the start and the pitch as a MIDI number with fraction (NaN = silence). */
class PitchMonitor {
    val trace = mutableStateListOf<Pair<Float, Float>>()

    fun add(t: Float, pitch: Float, keep: Float) {
        trace += t to pitch
        val cut = trace.indexOfFirst { it.first >= t - keep }
        if (cut > 0) trace.removeRange(0, cut)
    }
}

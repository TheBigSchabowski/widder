package widder.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import widder.audio.SilentAudio
import widder.core.DeckKind
import widder.core.DirectoryStore
import widder.core.IncomingFile
import widder.core.PickKind
import widder.core.Store
import widder.music.AnswerParser
import widder.music.Midi
import widder.music.MidiAnalysis
import widder.ui.App
import widder.ui.AppViewModel
import widder.ui.ClipTarget
import widder.ui.PlatformHooks
import widder.ui.Screen
import java.io.File
import java.nio.file.Files

/**
 * Renders the main screens off-screen at phone and desktop size, without opening a window:
 *
 *   ./gradlew :desktopApp:renderScreens                → desktopApp/build/screens/
 *   ./gradlew :desktopApp:renderScreens -Ponly=noten   only the screens whose name starts like this
 */
fun main(args: Array<String>) {
    val only = args.firstOrNull().orEmpty()
    val out = File("build/screens").apply { mkdirs() }
    val sizes = mapOf("phone" to (393 to 852), "desktop" to (1100 to 820))

    // As on the Mac: with a keyboard, so the deck numbers and shortcuts show.
    val keyboard = object : PlatformHooks {
        override fun pickFiles(kind: PickKind, onResult: (List<IncomingFile>) -> Unit) = onResult(emptyList())
        override val keyboard = true
    }

    // Devices as a Mac with an interface would list them.
    val devices = SilentAudio.system.let {
        widder.audio.AudioSystem(
            it.player, it.recorder, it.decoder,
            devices = object : widder.audio.AudioDevices {
                override fun inputs() = listOf("MacBook Air-Mikrofon", "Rubix44")
                override fun outputs() = listOf("MacBook Air-Lautsprecher", "Rubix44")
                override fun use(input: String?, output: String?, channel: Int) = Unit
            },
        )
    }

    fun render(name: String, keys: Boolean = false, audio: widder.audio.AudioSystem = SilentAudio.system, interact: (ImageComposeScene) -> Unit = {}, setup: (AppViewModel) -> Unit) {
        if (!name.startsWith(only)) return
        for ((label, size) in sizes) {
            val dir = Files.createTempDirectory("widder").toFile()
            val vm = AppViewModel(
                Store(DirectoryStore(dir)), audio, if (keys) keyboard else widder.ui.NoPlatform,
                live = false, main = Dispatchers.Unconfined, work = Dispatchers.Unconfined, random = kotlin.random.Random(1),
            )
            setup(vm)
            val (w, h) = size
            ImageComposeScene(w * 2, h * 2, Density(2f)) { App(vm) }.use { scene ->
                repeat(5) { scene.render(it * 20_000_000L) }
                interact(scene)
                repeat(5) { scene.render(100_000_000L + it * 20_000_000L) }
                val png = scene.render(200_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
                File(out, "$name-$label.png").writeBytes(png)
            }
            vm.dispose()
            dir.deleteRecursively()
        }
    }

    fun AppViewModel.chordDeck() = decks(DeckKind.CHORDS).first().id
    fun AppViewModel.cardDeck() = decks(DeckKind.CARDS).first().id

    render("home") {}
    render("ueben", keys = true) { it.open(Screen.Practice) }
    render("ueben-stimmgeraet") { vm ->
        vm.open(Screen.Practice)
        vm.updatePractice { it.copy(division = 24, tuning = 438.5) }
        vm.addTuning("Mein Maqam", "D2 A2 D3 G3 A3+50 D4")
        vm.updateVibrato { it.copy(width = 0) }
    }
    render("einstellungen-audio", audio = devices) { vm ->
        vm.open(Screen.Settings)
        vm.setAudioDevices("Rubix44", null, 1)
    }
    // The chord progression: scrolled into view, playing and being edited.
    for (editing in listOf(false, true)) {
        render(if (editing) "ueben-akkorde-bearbeiten" else "ueben-akkorde", interact = { scene ->
            repeat(if (editing) 21 else 19) {
                scene.sendPointerEvent(
                    androidx.compose.ui.input.pointer.PointerEventType.Scroll,
                    androidx.compose.ui.geometry.Offset(700f, 600f),
                    scrollDelta = androidx.compose.ui.geometry.Offset(0f, 10f),
                )
            }
        }) { vm ->
            vm.open(Screen.Practice)
            if (editing) {
                vm.typeProgression("Am7 | D7 F | Em | %")
                vm.saveProgression("Meine Strophe")
                vm.pickStep(1)
            } else {
                vm.toggleChords()
                vm.practiceEngine.prepare(44_100)
                repeat(400) { vm.practiceEngine.render(FloatArray(512), FloatArray(512), 512) }
            }
        }
    }
    render("ueben-timer") { vm ->
        vm.open(Screen.Practice)
        vm.setStopAfter(10)
        vm.toggleDrums()
    }
    render("ueben-tanpura", interact = { scene ->
        repeat(60) {
            scene.sendPointerEvent(
                androidx.compose.ui.input.pointer.PointerEventType.Scroll,
                androidx.compose.ui.geometry.Offset(700f, 600f),
                scrollDelta = androidx.compose.ui.geometry.Offset(0f, 10f),
            )
        }
    }) { vm ->
        vm.open(Screen.Practice)
        vm.updatePractice { it.copy(sound = widder.core.DroneSound.TANPURA, meter = widder.core.Meter.SIX_EIGHT, groove = "6/8 Blues", kit = widder.core.DrumKit.CLICK) }
    }
    // A microphone that hands back two seconds of sound: enough for a loop.
    val looping = SilentAudio.system.let {
        widder.audio.AudioSystem(
            it.player,
            object : widder.audio.AudioRecorder {
                override var isRecording = false
                override fun start(): Boolean = true.also { isRecording = true }
                override fun level() = 0f
                override fun stop(): widder.audio.Pcm = widder.audio.Pcm(44_100, listOf(FloatArray(88_200) { kotlin.math.sin(it / 20.0).toFloat() * 0.3f }))
                    .also { isRecording = false }
            },
            it.decoder,
        )
    }
    for (dubbing in listOf(false, true)) {
        render(if (dubbing) "ueben-overdub" else "ueben-looper", audio = looping, interact = { scene ->
            repeat(if (dubbing) 38 else 40) {
                scene.sendPointerEvent(
                    androidx.compose.ui.input.pointer.PointerEventType.Scroll,
                    androidx.compose.ui.geometry.Offset(700f, 600f),
                    scrollDelta = androidx.compose.ui.geometry.Offset(0f, 10f),
                )
            }
        }) { vm ->
            vm.open(Screen.Practice)
            vm.startLoop()
            vm.setLoop()
            vm.loopTake!!.layers = 3
            vm.loopTake!!.undo.addLast(FloatArray(1))
            vm.loopTake!!.overdubbing = dubbing
        }
    }
    render("ueben-vibrato", interact = { scene ->
        repeat(60) {
            scene.sendPointerEvent(
                androidx.compose.ui.input.pointer.PointerEventType.Scroll,
                androidx.compose.ui.geometry.Offset(700f, 600f),
                scrollDelta = androidx.compose.ui.geometry.Offset(0f, 10f),
            )
        }
    }) { vm ->
        vm.open(Screen.Practice)
        vm.updateVibrato { it.copy(direction = widder.core.VibratoDirection.UP, width = 60, rate = 5.5f, vibratoFrom = 1f, points = widder.audio.VibratoLine.BEND.points()) }
        // An attempt an octave lower, a bit slow, around the note instead of above it and the bend too late.
        val sung = vm.practice.vibrato.copy(
            octave = 2, direction = widder.core.VibratoDirection.AROUND, rate = 4.6f, width = 75, sound = widder.core.VibratoSound.VOICE,
            points = widder.audio.VibratoLine.move(widder.audio.VibratoLine.BEND.points(), 1, 0.4f, 200f),
        )
        vm.tryVibrato(widder.audio.VibratoSynth.render(sung, 440.0, vibrato = true))
    }
    render("ueben-vibrato-malen") { vm ->
        vm.open(Screen.Practice)
        vm.updateVibrato {
            it.copy(
                width = 40, vibratoFrom = 1.5f,
                points = widder.audio.VibratoLine.SCOOP.points() + listOf(
                    widder.core.LinePoint(0.5f, 0f), widder.core.LinePoint(0.6f, 150f, widder.core.Bend.STEEP), widder.core.LinePoint(1f, -80f),
                ),
            )
        }
        vm.updatePractice { it.copy(division = 24) }
        vm.toggleVibratoDrawing()
        vm.pickLinePoint(3)
    }
    // The mind map; playing in records two seconds of sound each time (see looping).
    fun AppViewModel.playIn(vararg degrees: widder.core.MapDegree) {
        newMindMapSet()
        for (d in degrees) {
            recordMindMap(collection.mindMaps.last().id, listOf(d))
            stopRecording()
        }
    }
    render("mindmap", audio = looping) { vm ->
        vm.open(Screen.MindMap)
        vm.playIn(widder.core.MapDegree.I, widder.core.MapDegree.IV, widder.core.MapDegree.V)
        vm.back()
    }
    render("mindmap-einspielen", audio = looping) { it.playIn(widder.core.MapDegree.I, widder.core.MapDegree.IV, widder.core.MapDegree.V) }
    render("mindmap-aufnahme", audio = looping) { vm ->
        vm.newMindMapSet()
        vm.recordMindMap(vm.collection.mindMaps.last().id, widder.core.MapDegree.entries)
    }
    // Drags from the I in the middle straight up to the ii and lets go there.
    render("mindmap-quiz", interact = { scene ->
        val phone = scene.constraints.maxWidth == 786
        val middle = if (phone) androidx.compose.ui.geometry.Offset(393f, 750f) else androidx.compose.ui.geometry.Offset(1100f, 850f)
        val up = androidx.compose.ui.geometry.Offset(0f, if (phone) -28f else -35f)
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, middle)
        for (i in 1..10) scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, middle + up * i.toFloat())
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, middle + up * 10f)
    }) { it.startMindMap() }
    render("mindmap-falsch") { vm ->
        vm.startMindMap()
        vm.chooseMindMap(widder.core.MapDegree.around.first { it != vm.mindMap!!.target })
        vm.checkMindMap()
    }
    render("mindmap-eigene", audio = looping) { vm ->
        vm.playIn(widder.core.MapDegree.I, widder.core.MapDegree.IV, widder.core.MapDegree.V, widder.core.MapDegree.VI)
        vm.startMindMap()
        vm.chooseMindMap(vm.mindMap!!.target)
        vm.checkMindMap()
    }
    fun AppViewModel.mapRounds(n: Int) {
        updateSettings { it.copy(mindMapKey = 9) }
        startMindMap()
        repeat(n) { i ->
            val t = mindMap!!.target
            saveOwnNote(widder.core.OwnNotes.of(t), "Klingt offen, will nach Hause")
            chooseMindMap(if (i == 1) widder.core.MapDegree.around.first { it != t } else t)
            checkMindMap()
            if (i < n - 1) nextMindMapRound()
        }
    }
    render("mindmap-tonart") { vm -> vm.updateSettings { it.copy(mindMapKey = 9) }; vm.saveOwnNote(widder.core.OwnNotes.of(widder.core.MapDegree.V), "Klingt offen, will nach Hause"); vm.open(Screen.MindMap) }
    render("mindmap-lydisch") { vm ->
        vm.updateSettings { it.copy(mindMapMode = widder.core.MindMapMode.LYDIAN, mindMapKey = 0) }
        vm.startMindMap()
        vm.mindMap!!.peek = true
    }
    render("mindmap-notiz") { it.mapRounds(2) }
    render("mindmap-weg") { it.mapRounds(2); it.lookMindMap(-1) }
    fun AppViewModel.bordeaux() = updateSettings { it.copy(theme = it.theme.copy(preset = widder.core.ThemePreset.BORDEAUX)) }
    render("mindmap-bordeaux-falsch") { it.bordeaux(); it.mapRounds(2) }
    render("mindmap-bordeaux-weg") { it.bordeaux(); it.mapRounds(5); it.lookAtMindMapPath(); it.walkMindMap(it.mindMap!!.path[1]) }
    // A real swipe over the map goes to the last exercise, a real drag along its path walks it.
    var swiped: AppViewModel? = null
    render("mindmap-wischen", interact = { scene ->
        val phone = scene.constraints.maxWidth == 786
        val from = if (phone) androidx.compose.ui.geometry.Offset(200f, 1130f) else androidx.compose.ui.geometry.Offset(500f, 700f)
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, from)
        for (i in 1..10) scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, from + androidx.compose.ui.geometry.Offset(30f * i, 0f))
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, from + androidx.compose.ui.geometry.Offset(300f, 0f))
        check(swiped!!.mindMap!!.looking == 1) { "The swipe did not arrive" }
    }) { swiped = it; it.mapRounds(2) }
    render("mindmap-ziehen", interact = { scene ->
        val s = swiped!!.mindMap!!
        val phone = scene.constraints.maxWidth == 786
        val middle = if (phone) androidx.compose.ui.geometry.Offset(393f, 897f) else androidx.compose.ui.geometry.Offset(1100f, 852f)
        val way = (widder.ui.MindMapLayout.center(s.path[1]) - androidx.compose.ui.geometry.Offset(0.5f, 0.5f)) * (if (phone) 722f else 920f)
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, middle)
        for (i in 1..10) scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, middle + way * (i / 10f))
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, middle + way)
        check(s.arrived) { "The drag did not arrive" }
    }) { swiped = it; it.mapRounds(2); it.lookMindMap(-1) }
    render("mindmap-weg-alle") { vm ->
        vm.mapRounds(5)
        vm.lookAtMindMapPath()
        repeat(2) { vm.walkMindMap(vm.mindMap!!.path[it + 1]) }
    }
    // Reading music: the path, one exercise of each kind, right and wrong, and the ends.
    fun AppViewModel.noteLesson(id: String, find: (widder.core.NoteExercise) -> Boolean = { true }) {
        notes.start(notes.course.lesson(id)!!)
        val s = notes.session!!
        s.index = s.queue.indexOfFirst(find).also { check(it >= 0) { "Nothing like this in $id" } }
    }
    fun AppViewModel.donePath(count: Int) = notes.course.lessons.take(count).forEachIndexed { i, l ->
        notes.start(l)
        val s = notes.session!!
        s.queue.clear()
        s.queue += widder.core.NoteExercise.Info("", "")
        s.mistakes = i % 4
        for (item in notes.course.unitOf(l.id)!!.items) s.results[item] = i % 3 != 0
        notes.next()
        back()
    }
    render("noten-pfad") { it.open(Screen.Notes) }
    render("noten-pfad-weiter") { it.donePath(8); it.open(Screen.Notes) }
    render("noten-spielpfad", keys = true) { vm ->
        vm.open(Screen.Notes)
        vm.notes.selectPathMode(widder.core.NotePathMode.PLAY)
    }
    render("noten-spielpfad-hell", keys = true) { vm ->
        vm.updateSettings { it.copy(theme = widder.core.ThemeSettings(preset = widder.core.ThemePreset.LIGHT)) }
        vm.open(Screen.Notes)
        vm.notes.selectPathMode(widder.core.NotePathMode.PLAY)
    }
    render("noten-spielpfad-station", keys = true) { vm ->
        vm.updateSettings { it.copy(readingKeys = true) }
        vm.open(Screen.Notes)
        vm.notes.selectPathMode(widder.core.NotePathMode.PLAY)
        val first = vm.notes.playCourse.station("p1.1")!!
        vm.notes.startPlayStation(first)
    }
    render("noten-spielpfad-ende", keys = true) { vm ->
        vm.open(Screen.Notes)
        vm.notes.selectPathMode(widder.core.NotePathMode.PLAY)
        val first = vm.notes.playCourse.station("p1.1")!!
        vm.notes.startPlayStation(first)
        val r = vm.notes.reader.reading!!
        while (!r.done) vm.notes.reader.press(r.note!!.pitch)
    }
    render("noten-spielpfad-streng", keys = true) { vm ->
        vm.updateSettings { it.copy(playPathStrictRhythm = true, playPathBpm = 75) }
        vm.open(Screen.Notes)
        vm.notes.selectPathMode(widder.core.NotePathMode.PLAY)
        val station = vm.notes.playCourse.station("p1.2")!!
        vm.notes.startPlayStation(station)
        val r = vm.notes.reader.reading!!
        vm.notes.reader.press(r.note!!.pitch)
    }
    render("noten-gehoerpfad", keys = true) { vm ->
        vm.open(Screen.Notes)
        vm.notes.selectPathMode(widder.core.NotePathMode.EAR)
    }
    render("noten-gehoerpfad-geloest", keys = true) { vm ->
        vm.open(Screen.Notes)
        vm.notes.selectPathMode(widder.core.NotePathMode.EAR)
        val first = vm.notes.playCourse.station("p1.1")!!
        vm.notes.startEarStation(first)
        val r = vm.notes.reader.reading!!
        while (r.phase == widder.ui.ReadingPhase.EAR) vm.notes.reader.press(r.note!!.pitch)
    }
    render("noten-info") { it.noteLesson("1.2") }
    render("noten-info-akkorde") { it.noteLesson("5.1") }
    render("noten-name", keys = true) { it.noteLesson("1.2") { e -> e is widder.core.NoteExercise.Pick && e.score != null } }
    render("noten-name-falsch") { vm ->
        vm.noteLesson("2.1") { e -> e is widder.core.NoteExercise.Pick && e.score != null }
        val e = vm.notes.session!!.exercise as widder.core.NoteExercise.Pick
        vm.notes.pick(e.options.indices.first { it != e.right })
    }
    render("noten-finden") { vm ->
        vm.noteLesson("1.3") { e -> e is widder.core.NoteExercise.Pick && e.score == null && !e.ear }
        vm.notes.pick((vm.notes.session!!.exercise as widder.core.NoteExercise.Pick).right)
    }
    render("noten-hoeren") { it.noteLesson("2.1") { e -> e is widder.core.NoteExercise.Pick && e.ear } }
    render("noten-klavier") { it.noteLesson("1.3") { e -> e is widder.core.NoteExercise.Play } }
    for ((name, id) in listOf("noten-gitarre" to "1.3", "noten-gitarre-tief" to "8.2")) render(name) { vm ->
        vm.updateSettings { it.copy(noteInstrument = widder.core.NoteInstrument.GUITAR) }
        vm.noteLesson(id) { e -> e is widder.core.NoteExercise.Play }
        vm.notes.press(64)
    }
    for ((name, id) in listOf("noten-lied" to "7.3", "noten-lied-kreuze" to "10.4", "noten-lied-bass" to "12.4", "noten-lied-achtel" to "8.3", "noten-lied-auftakt" to "9.4")) render(name) { vm ->
        vm.noteLesson(id) { e -> e is widder.core.NoteExercise.Play }
        val e = vm.notes.session!!.exercise as widder.core.NoteExercise.Play
        e.score.events.take(6).forEach { vm.notes.press(it.notes[0].pitch) }
    }
    render("noten-setzen") { vm ->
        vm.noteLesson("5.1") { e -> e is widder.core.NoteExercise.Place }
        val e = vm.notes.session!!.exercise as widder.core.NoteExercise.Place
        e.targets.dropLast(1).forEach { vm.notes.place(it.step) }
        vm.notes.place(e.targets.last().step + 1)
        vm.notes.checkPlaced()
    }
    render("noten-paare") { vm ->
        vm.noteLesson("1.3") { e -> e is widder.core.NoteExercise.Pairs }
        vm.notes.pairLeft(0)
        vm.notes.pairRight(0)
        vm.notes.pairLeft(1)
    }
    render("noten-rhythmus") { it.noteLesson("7.1") { e -> e is widder.core.NoteExercise.Tap } }
    render("noten-rhythmus-fertig") { vm ->
        vm.noteLesson("7.1") { e -> e is widder.core.NoteExercise.Tap }
        val e = vm.notes.session!!.exercise as widder.core.NoteExercise.Tap
        vm.notes.startTapping()
        widder.core.RhythmCheck.onsets(e.score, e.bpm).drop(1).forEach { vm.notes.tap(it) }
        vm.notes.finishTapping()
    }
    render("noten-rhythmus-hoeren") { it.noteLesson("7.2") { e -> e is widder.core.NoteExercise.Pick && e.rhythm } }
    render("noten-akkord") { it.noteLesson("11.2") { e -> e is widder.core.NoteExercise.Pick && e.score != null } }
    render("noten-akkord-vorzeichen") { it.noteLesson("9.3") }
    render("noten-tonart") { it.noteLesson("10.3") { e -> e is widder.core.NoteExercise.Pick && e.score != null } }
    render("noten-bass") { it.noteLesson("12.3") }
    render("noten-ende") { vm ->
        vm.noteLesson("1.4")
        val s = vm.notes.session!!
        s.queue.clear()
        s.queue += widder.core.NoteExercise.Info("", "")
        s.index = 0
        s.bestCombo = 7
        vm.notes.next()
    }
    render("noten-blitz") { vm -> vm.notes.startSprint(); vm.notes.sprintAnswer(0) }
    fun AppViewModel.read(id: String, right: Int, mode: widder.core.ReadingMode = widder.core.ReadingMode.NOTES) {
        updateSettings { it.copy(readingMode = mode) }
        open(Screen.NoteReader)
        notes.reader.start((widder.core.ReadingPiece.exercises + widder.core.ReadingPiece.pianoExercises + widder.core.ReadingPiece.songs).first { it.id == id })
        repeat(right) { notes.reader.press(notes.reader.reading!!.note!!.pitch) }
    }
    render("noten-rueckblick") { vm ->
        // The first lesson that asks for a single thing, opened there.
        val s = vm.notes.course.units.flatMap { it.lessons }.firstNotNullOf { lesson ->
            vm.notes.start(lesson)
            vm.notes.session!!.takeIf { s -> s.queue.any { it.items.size == 1 } }
        }
        s.index = s.queue.indexOfFirst { it.items.size == 1 }
        vm.saveOwnNote(widder.core.OwnNotes.ofItem(s.exercise.items[0]), "Die Linie mit dem Kringel")
        vm.notes.skip()
        vm.notes.next()
        vm.notes.look(-1)
        vm.notes.skip()
    }
    render("noten-blatt-wahl") { it.open(Screen.NoteReader) }
    render("noten-blatt") { it.read("first", 0) }
    render("noten-blatt-falsch") { vm ->
        vm.read("keys", 6)
        vm.notes.reader.press(vm.notes.reader.reading!!.note!!.pitch - 3)
    }
    render("noten-blatt-griff") { vm -> vm.updateSettings { it.copy(readingKeys = true) }; vm.read("neck", 9); vm.notes.reader.reveal() }
    render("noten-blatt-klavier") { vm -> vm.updateSettings { it.copy(readingKeys = true, readingInstrument = widder.core.NoteInstrument.PIANO) }; vm.read("p-octave", 3) }
    render("noten-blatt-lied") { it.read("jakob", 20) }
    render("noten-gehoer") { vm -> vm.read("first", 2, widder.core.ReadingMode.EAR); vm.notes.reader.press(vm.notes.reader.reading!!.note!!.pitch + 1) }
    render("noten-gehoer-geloest") { it.read("first", 3, widder.core.ReadingMode.EAR) }
    render("noten-gehoer-lied") { it.read("ode", 3, widder.core.ReadingMode.BOTH) }
    render("noten-gehoer-noten") { it.read("ode", 10, widder.core.ReadingMode.BOTH) }
    render("noten-blatt-ende") { vm ->
        vm.read("thick", 20)
        vm.notes.reader.press(vm.notes.reader.reading!!.note!!.pitch + 2)
        vm.notes.reader.press(vm.notes.reader.reading!!.note!!.pitch)
        vm.notes.reader.reading!!.cents += List(8) { -24 }
        vm.notes.reader.finish()
    }
    render("noten-start") {}
    render("stapel-karten") { it.open(Screen.Decks(DeckKind.CARDS)) }
    render("stapel-akkorde") { it.open(Screen.Decks(DeckKind.CHORDS)) }
    render("uebungen") { it.open(Screen.Browse(it.chordDeck())) }
    render("abfrage") { it.startReview(it.cardDeck()) }
    render("abfrage-antwort") { vm ->
        vm.startReview(vm.cardDeck())
        vm.showAnswer()
    }
    render("training") { it.startTraining(it.chordDeck()) }
    render("training-halb") { vm ->
        vm.startTraining(vm.chordDeck())
        val round = vm.training!!.round!!
        round.answer.take(2).forEachIndexed { i, t -> vm.placeTile(round.pool.first { it.token.key == t.key }, i) }
    }
    render("training-falsch") { vm ->
        vm.updateDeck(vm.deck(vm.chordDeck())!!.copy(distractors = 2))
        vm.startTraining(vm.chordDeck())
        val round = vm.training!!.round!!
        round.pool.reversed().forEach { if (round.inPool(it)) vm.tapTile(it) }
        vm.checkRound()
    }
    render("training-richtig") { vm ->
        vm.startTraining(vm.chordDeck())
        val round = vm.training!!.round!!
        round.answer.forEachIndexed { i, t -> vm.placeTile(round.pool.first { p -> p.token.key == t.key && round.inPool(p) }, i) }
        vm.checkRound()
    }
    render("editor-akkorde") { vm ->
        vm.editCard(vm.cardsIn(vm.chordDeck()).first())
    }
    render("editor-karte") { vm ->
        vm.editCard(vm.cardsIn(vm.cardDeck()).last())
    }
    render("audio-editor") { vm ->
        val card = vm.cardsIn(vm.chordDeck()).first()
        vm.startTraining(vm.chordDeck())
        vm.openAudioEditor(ClipTarget.StoredCard(card.id, back = false))
        val e = vm.audioEditor!!
        vm.updateEdit(e.edit.copy(trimStart = 0.4, trimEnd = e.duration - 0.8, gainDb = 4.0, reverbMix = 0.35, fadeOut = 0.5))
    }
    render("import-vorschau") { vm ->
        vm.open(Screen.Browse(vm.chordDeck()))
        val midi = Midi.write(MidiAnalysis.progression(AnswerParser.parse("Bb Gm Eb F.mid").mapNotNull { it.chord }))
        vm.receiveFiles(
            listOf(
                IncomingFile("A D G F.wav", ByteArray(10)),
                IncomingFile("Fmin Gmin (2).wav", ByteArray(10)),
                IncomingFile("Mein Stück.mid", midi),
            ),
        )
    }
    render("import-ziel") { vm -> vm.receiveFiles(listOf(IncomingFile("Cmaj7 Am7.wav", ByteArray(10))), deckId = null) }
    render("einstellungen") { it.open(Screen.Settings) }
    val cardsKit = widder.ui.StarterKits.CHORDS_ID + widder.ui.StarterKits.CARDS_SUFFIX
    render("editor-beschriftung") { vm ->
        vm.editCard(vm.cardsIn(cardsKit).first())
        vm.editor!!.label = "Son Clave 3-2"
    }
    render("karte-beschriftung") { vm ->
        val card = vm.cardsIn(cardsKit).first()
        vm.editCard(card)
        vm.editor!!.label = "Son Clave 3-2"
        vm.saveEditor()
        vm.home()
        vm.startReview(cardsKit)
        vm.review!!.card = vm.cardsIn(cardsKit).first()
        vm.showAnswer()
    }
    render("karte-akkord") { vm ->
        // An inversion: the back names only the chord.
        vm.startReview(cardsKit)
        vm.review!!.card = vm.cardsIn(cardsKit).first { it.voicing.startsWith("Amaj7/Cis") }
        vm.showAnswer()
    }
    render("karte-klaviatur") { vm ->
        vm.startReview(cardsKit)
        vm.review!!.card = vm.cardsIn(cardsKit).first { it.voicing.startsWith("Amaj7/Cis") }
        vm.showAnswer()
        vm.keyboardOpen = true
    }
    render("training-klaviatur") { vm ->
        vm.startTraining(vm.chordDeck())
        val round = vm.training!!.round!!
        round.answer.forEachIndexed { i, t -> vm.placeTile(round.pool.first { p -> p.token.key == t.key && round.inPool(p) }, i) }
        vm.checkRound()
        vm.keyboardOpen = true
    }
    render("editor-umkehrung") { vm ->
        vm.editCard(vm.cardsIn(cardsKit).first { it.voicing.startsWith("Amaj7/Cis") })
    }
    render("editor-karte-akkorde") { vm ->
        vm.newCard(vm.cardDeck())
        vm.editor!!.front = "Typische Pop-Folge – welche Stufen?"
        vm.editor!!.answer = "Am F C G"
        vm.generateChordAudio()
    }
    fun AppViewModel.trainKit(kit: String, answer: List<String>) {
        addStarterKit(kit)
        startTraining(kit)
        val session = training!!
        val card = cardsIn(kit).first { it.answer == answer }
        session.card = card
        session.round = widder.core.ChordRound(
            tokensOf(card), deck(kit)!!.distractors, notation, kotlin.random.Random(3),
            deck(kit)!!.pool.map { widder.music.Token.of(it) },
        )
        session.version++
    }
    render("intervall") { it.trainKit(widder.ui.StarterKits.INTERVALS_TOGETHER_ID, listOf("übermäßige Undezime")) }
    render("intervall-falsch") { vm ->
        vm.trainKit(widder.ui.StarterKits.INTERVALS_APART_ID, listOf("kleine Terz"))
        val round = vm.training!!.round!!
        vm.tapTile(round.pool.first { it.token.key != round.answer[0].key })
        vm.checkRound()
    }
    render("akkordarten") { it.trainKit(widder.ui.StarterKits.CHORDS_ID, listOf("Amaj7")) }
    render("akkordarten-zweiklang") { vm ->
        vm.trainKit(widder.ui.StarterKits.CHORDS_ID, listOf("Amin(no5)"))
        val round = vm.training!!.round!!
        vm.placeTile(round.pool.first { it.token.key == round.answer[0].key }, 0)
        vm.checkRound()
    }
    render("stapel-optionen") { vm ->
        vm.open(Screen.Decks(DeckKind.CHORDS))
        vm.deckDialog = widder.ui.DeckDialog.Options(widder.ui.StarterKits.CHORDS_ID)
    }
    render("stapel-nummern", keys = true) { vm -> vm.pickDeckNumber(3) }
    render("stapel-markieren", keys = true) { vm ->
        vm.pickDeckNumber(2, mark = true)
        vm.toggleMark(vm.numberedDecks()[3].id)
    }
    render("stapel-loeschen", keys = true) { vm ->
        vm.pickDeckNumber(2, mark = true)
        vm.toggleMark(vm.numberedDecks()[3].id)
        vm.deleteMarked()
    }
    // ⇧ + click on the second deck ticks it without "Markieren", and does not start learning.
    render("stapel-shift-klick", keys = true, interact = { scene ->
        val at = androidx.compose.ui.geometry.Offset(1100f, 560f)
        val shift = androidx.compose.ui.input.pointer.PointerKeyboardModifiers(isShiftPressed = true)
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, at, keyboardModifiers = shift)
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, at, keyboardModifiers = shift)
    }) { it.open(Screen.Decks(DeckKind.CARDS)) }
    render("hilfe", keys = true) { it.open(Screen.Help) }
    render("hilfe-handy") { it.open(Screen.Help) }
    render("kacheln") { it.open(Screen.Tiles) }
    render("kacheln-3x4") { vm ->
        vm.updateSettings { it.copy(tileColumns = 3, tileRows = 4) }
        vm.open(Screen.Tiles)
    }
    render("kachel-bearbeiten") { vm -> vm.open(Screen.EditTile(3)) }
    render("kacheln-lernen", interact = { scene ->
        repeat(30) {
            scene.sendPointerEvent(
                androidx.compose.ui.input.pointer.PointerEventType.Scroll,
                androidx.compose.ui.geometry.Offset(700f, 600f),
                scrollDelta = androidx.compose.ui.geometry.Offset(0f, 10f),
            )
        }
    }) { it.open(Screen.Tiles) }
    render("lernen-felder") { vm ->
        vm.updateSettings { it.copy(showTiles = true) }
        vm.startReview(cardsKit)
        vm.review!!.card = vm.cardsIn(cardsKit).first { it.voicing.startsWith("Amaj7/Cis") }
        vm.showAnswer()
        vm.onTileGesture(1, long = false)
    }
    render("home-felder") { vm -> vm.updateSettings { it.copy(showTiles = true) } }
    render("home-geste") { vm ->
        vm.saveTile(1, widder.core.GestureTile("Bild", widder.core.TileColor.PURPLE, longPress = widder.core.Action(widder.core.ActionKind.SETTINGS)))
        vm.onTileGesture(1, long = true)
    }
    render("prefix", keys = true) { vm -> vm.onShortcutKey(widder.core.KeyStroke("B", ctrl = true), null) }
    render("stapel-waehlen") { vm -> vm.run(widder.core.Action(widder.core.ActionKind.RECORD)) }
    render("kuerzel") { vm -> vm.shortcutEdit = widder.ui.ShortcutEdit('L') }
    render("home-bordeaux") { vm ->
        vm.updateSettings { it.copy(theme = widder.core.ThemeSettings(preset = widder.core.ThemePreset.BORDEAUX)) }
    }
    render("home-feuer") { vm ->
        vm.updateSettings { it.copy(theme = widder.core.ThemeSettings(preset = widder.core.ThemePreset.FIRE)) }
    }
    render("einstellungen-feuer") { vm ->
        vm.updateSettings { it.copy(theme = widder.core.ThemeSettings(preset = widder.core.ThemePreset.FIRE)) }
        vm.open(Screen.Settings)
    }
    println("Screens in ${out.absolutePath}")
    System.exit(0)
}

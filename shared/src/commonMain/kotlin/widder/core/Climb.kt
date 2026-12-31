package widder.core

/** Every right note carries Widder a little higher: camps every [CAMP] metres, and mountains to stand on. */
object Climb {
    class Mountain(val name: String, val height: Int)

    const val CAMP = 100

    /** For a note read or heard at once, for one that took longer, and for a task in a lesson. */
    const val NOTE = 5
    const val SLOW_NOTE = 2
    const val TASK = 10

    /** From this run of clean notes on, each counts twice. */
    const val DOUBLE_FROM = 10

    val mountains = listOf(
        Mountain("Hügel hinterm Haus", 100), Mountain("Drachenfels", 321), Mountain("Kahler Asten", 842), Mountain("Brocken", 1141),
        Mountain("Feldberg", 1493), Mountain("Watzmann", 2713), Mountain("Zugspitze", 2962), Mountain("Großglockner", 3798),
        Mountain("Matterhorn", 4478), Mountain("Mont Blanc", 4806), Mountain("Kilimandscharo", 5895), Mountain("Mount Everest", 8849),
    )

    fun next(height: Int): Mountain? = mountains.firstOrNull { it.height > height }

    /** What was reached on the way [from] .. [to]: a summit, else a camp, else nothing. */
    fun reached(from: Int, to: Int): String? =
        mountains.lastOrNull { it.height in from + 1..to }?.let { "Gipfel! ${it.name}, ${it.height} m" }
            ?: (to / CAMP).takeIf { it > from / CAMP }?.let { "Lager auf ${it * CAMP} m erreicht!" }

    fun label(height: Int): String = next(height)?.let { "$height m · noch ${it.height - height} m bis: ${it.name}" } ?: "$height m · auf dem Dach der Welt"
}

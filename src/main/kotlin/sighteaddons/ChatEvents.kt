package sighteaddons

/**
 * The lines of Hypixel's chat this mod acts on. Anchored throughout, so nobody can trigger one by typing
 * it into party chat. Expects text without formatting codes.
 */
internal object ChatEvents {
    /** What Hypixel writes instead of a name in lines about this client's own player. */
    const val SELF = "You"

    sealed interface Event {
        data class Death(val player: String) : Event
        data class Revived(val player: String) : Event
        /** The door, or [greeting]: The Watcher talking. */
        data class BloodOpen(val greeting: Boolean) : Event
        data object BloodDone : Event
        data object RunEnd : Event
        /** [player] solved a part of [puzzle], or with [done] the last one. Named as in `rooms.json`. */
        data class Solved(val puzzle: String, val player: String, val done: Boolean) : Event
    }

    private val DEATH = Regex("""^\s*☠ (\w{1,16}) .+ and became a ghost\.$""")
    private val REVIVED = Regex("""^\s*❣ (\w{1,16}) was revived.*$""")
    private const val BLOOD_DOOR = "The BLOOD DOOR has been opened!"
    private const val WATCHER = "[BOSS] The Watcher: "
    private const val WATCHER_DONE = "You have proven yourself. You may pass."

    private const val STATUE = "[STATUE] Oruo the Omniscient: "
    private val ANSWERED = Regex("""^(\w{1,16}) answered (Question #\d+|the final question) correctly!$""")
    private val TIED = Regex("""^PUZZLE SOLVED! (\w{1,16}) tied Tic Tac Toe! Good job!$""")
    private val NOT_FOOLED = Regex("""^PUZZLE SOLVED! (\w{1,16}) wasn't fooled by .+! Good job!$""")

    /** The headline of the results block. */
    private val RUN_END = Regex("""^\s*(?:Master Mode )?(?:The )?Catacombs - (?:Floor \w+|Entrance)\s*$""")

    fun isWatcher(text: String) = text.trimStart().startsWith(WATCHER)

    fun parse(text: String): Event? {
        val line = text.trim()
        // Any other line of his opens the room: his greetings differ per floor and Hypixel adds new ones.
        if (line.startsWith(WATCHER)) return if (line.endsWith(WATCHER_DONE)) Event.BloodDone else Event.BloodOpen(greeting = true)
        if (line == BLOOD_DOOR) return Event.BloodOpen(greeting = false)
        DEATH.matchEntire(text)?.let { return Event.Death(it.groupValues[1]) }
        REVIVED.matchEntire(text)?.let { return Event.Revived(it.groupValues[1]) }
        if (RUN_END.matches(text)) return Event.RunEnd
        if (line.startsWith(STATUE)) {
            return ANSWERED.matchEntire(line.substring(STATUE.length))?.let { Event.Solved("Quiz", it.groupValues[1], it.groupValues[2] == "the final question") }
        }
        TIED.matchEntire(line)?.let { return Event.Solved("Tic Tac Toe", it.groupValues[1], true) }
        NOT_FOOLED.matchEntire(line)?.let { return Event.Solved("Three Weirdos", it.groupValues[1], true) }
        return null
    }
}

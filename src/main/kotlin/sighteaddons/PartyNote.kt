package sighteaddons

import net.minecraft.client.Minecraft
import java.util.Locale

/**
 * The run in one line of party chat, for those without this mod. Off unless switched on: it is the only
 * thing this mod ever sends.
 *
 * With several players who have it on, one line is enough. Everybody waits their turn, by name, and keeps
 * quiet once somebody else has spoken.
 */
object PartyNote {
    private const val TAG = "[SA]"

    /** What the game takes as a command, `pc ` included. */
    private const val LONGEST = 256

    /** Time for a teammate's line to come back from the server before the next one speaks. */
    private const val TURN_TICKS = 30

    private val SPOKEN = Regex("""Party > (?:\[[^]]+] )*\w{1,16}(?: \S)?: \[SA] .*""")

    private var line: String? = null
    private var wait = 0
    private var spoken = false

    /** A run has ended, and nobody has said anything about that one yet. */
    fun begin() {
        line = null
        spoken = false
    }

    /** The run is scored. Alone there is nobody to tell, and who joined late does not know all of it. */
    fun queue(run: RunRecord) {
        if (!Config.partyNote || spoken || !run.finished || run.late || run.players.size < 2) return
        line = text(run)
        wait = turn(run) * TURN_TICKS
    }

    internal fun turn(run: RunRecord) = run.players.map { it.name }.sorted().indexOf(run.self).coerceAtLeast(0)

    /** A line from the server: somebody else's note makes this one needless. */
    fun hear(text: String) {
        if (!SPOKEN.matches(text)) return
        spoken = true
        line = null
    }

    fun tick(client: Minecraft) {
        val text = line ?: return
        val connection = client.connection
        // Off the server. The next one is another place, with other people.
        if (connection == null) {
            line = null
            return
        }
        if (client.player == null || wait-- > 0) return
        line = null
        connection.sendCommand("pc $text")
        RunLog.event("party_note", "length" to text.length)
    }

    /** `[SA] M7 clear 2:23 | Map: Hard 17.0 | Arc 7.9, Ber 4.5 | Blood: Mag 46.2s S` */
    internal fun text(run: RunRecord): String {
        val parts = listOfNotNull(
            "$TAG ${run.floor} ${RunSummary.time(run)}",
            run.mapScore?.let { "Map: ${it.grade.label} ${it.figures}" },
            run.clearers.joinToString { "${it.name} ${RunSummary.score(it.score)}" }.ifEmpty { null },
            run.rows.firstOrNull { it.camper && it.bloodSeconds != null }?.let { row ->
                val seconds = row.bloodSeconds!!
                // Nobody gets to read `Kick` about themselves from a machine.
                val grade = BloodCamp.grade(seconds).takeUnless { it == BloodCamp.KICK }
                "Blood: ${row.name} " + "%.1fs".format(Locale.ROOT, seconds) + grade?.let { " $it" }.orEmpty()
            },
        )
        return parts.joinToString(" | ").take(LONGEST - "pc ".length)
    }
}

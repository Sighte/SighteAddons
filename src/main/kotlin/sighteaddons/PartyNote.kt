package sighteaddons

import net.minecraft.client.Minecraft
import java.util.Locale

/**
 * The run in a few short lines of party chat, for those without this mod. Off unless switched on: it is the
 * only thing this mod ever sends.
 *
 * Party chat knows no colours, and a long line breaks wherever it likes. So every line is short enough to
 * stay one, and as they all start with the same name, they stand in columns.
 *
 * With several players who have it on, one note is enough. Everybody waits their turn, by name, and keeps
 * quiet once somebody else has spoken.
 */
object PartyNote {
    /** Time for a teammate's line to come back from the server before the next one speaks. */
    private const val TURN_TICKS = 30

    /** Between two lines, so Hypixel does not take them for spam. */
    private const val PAUSE_TICKS = 15
    private const val PER_LINE = 2

    /** The first line of a note, by whoever. */
    private val SPOKEN = Regex("""Party > (?:\[[^]]+] )*\w{1,16}(?: \S)?: [FM]\d (?:clear )?\d+:\d\d(?: - Map: .+)?""")

    private val lines = ArrayDeque<String>()
    private var wait = 0
    private var spoken = false

    /** The first line is out, and comes back from the server like anybody else's. */
    private var started = false

    /** A run has ended, and nobody has said anything about that one yet. */
    fun begin() {
        lines.clear()
        spoken = false
        started = false
    }

    /** The run is scored. Alone there is nobody to tell, and who joined late does not know all of it. */
    fun queue(run: RunRecord) {
        if (!Config.partyNote || spoken || !run.finished || run.late || run.players.size < 2) return
        lines.addAll(lines(run))
        wait = turn(run) * TURN_TICKS
    }

    internal fun turn(run: RunRecord) = run.players.map { it.name }.sorted().indexOf(run.self).coerceAtLeast(0)

    /** A line from the server: somebody else's note makes this one needless. */
    fun hear(text: String) {
        if (started || !SPOKEN.matches(text)) return
        spoken = true
        lines.clear()
    }

    fun tick(client: Minecraft) {
        if (lines.isEmpty()) return
        val connection = client.connection
        // Off the server. The next one is another place, with other people.
        if (connection == null) return lines.clear()
        if (client.player == null || wait-- > 0) return
        started = true
        wait = PAUSE_TICKS
        connection.sendCommand("pc " + lines.removeFirst())
        if (lines.isEmpty()) RunLog.event("party_note")
    }

    /**
     *     M7 clear 2:23 - Map: Hard 17.0
     *     #1 Arc 7.9  #2 Ber 4.5
     *     #3 Tan 3.5
     *     Blood: Mag 46.2s (S)
     */
    internal fun lines(run: RunRecord): List<String> {
        val out = ArrayList<String>()
        out.add("${run.floor} ${RunSummary.time(run)}" + run.mapScore?.let { " - Map: ${it.grade.label} ${it.figures}" }.orEmpty())
        run.clearers.mapIndexed { i, row -> "#${i + 1} ${row.name} ${RunSummary.score(row.score)}" }.chunked(PER_LINE).mapTo(out) { it.joinToString("  ") }
        run.rows.firstOrNull { it.camper && it.bloodSeconds != null }?.let { row ->
            val seconds = row.bloodSeconds!!
            // Nobody gets to read `Kick` about themselves from a machine.
            val grade = BloodCamp.grade(seconds).takeUnless { it == BloodCamp.KICK }
            out.add("Blood: ${row.name} " + "%.1fs".format(Locale.ROOT, seconds) + grade?.let { " ($it)" }.orEmpty())
        }
        return out
    }
}

package sighteaddons

import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import java.util.Locale
import java.util.Optional

/**
 * The run as one message in party chat. Off unless switched on: it is the only thing this mod ever sends.
 *
 * Party chat carries neither colours nor line breaks. Whoever has this mod gets both back when the message
 * arrives, see [paint]. Everybody else reads it as it was sent.
 *
 * With several players who have it on, one message is enough. Everybody waits their turn, by name, and
 * keeps quiet once somebody else has spoken.
 */
object PartyNote {
    /** What the game takes as a command, `pc ` included. */
    private const val LONGEST = 256

    /** Time for a teammate's message to come back from the server before the next one speaks. */
    private const val TURN_TICKS = 30

    private val SPOKEN = Regex("""Party > (?:\[[^]]+] )*\w{1,16}(?: \S)?: (.*)""")
    private val NOTE = Regex(
        """(?<floor>[FM]\d) (?<clear>clear )?(?<time>\d+:\d\d)(?: \[Map: (?<grade>\D+) (?<figures>[\d.]+)])?""" +
            """(?<clearers>(?: #\d \w{1,16} (?:[\d.]+|–))+)(?: \[Blood: (?<camper>\w{1,16}) (?<seconds>[\d.]+s)(?: (?<blood>\S+))?])?""",
    )
    private val CLEARER = Regex("""#(\d) (\w{1,16}) (\S+)""")

    private var message: String? = null
    private var wait = 0
    private var spoken = false

    /** A run has ended, and nobody has said anything about that one yet. */
    fun begin() {
        message = null
        spoken = false
    }

    /** The run is scored. Alone there is nobody to tell, and who joined late does not know all of it. */
    fun queue(run: RunRecord) {
        if (!Config.partyNote || spoken || !run.finished || run.late || run.players.size < 2 || run.clearers.isEmpty()) return
        message = text(run)
        wait = turn(run) * TURN_TICKS
    }

    internal fun turn(run: RunRecord) = run.players.map { it.name }.sorted().indexOf(run.self).coerceAtLeast(0)

    fun tick(client: Minecraft) {
        val text = message ?: return
        val connection = client.connection
        // Off the server. The next one is another place, with other people.
        if (connection == null) {
            message = null
            return
        }
        if (client.player == null || wait-- > 0) return
        message = null
        connection.sendCommand("pc $text")
        RunLog.event("party_note", "length" to text.length)
    }

    /** `M7 clear 2:23 [Map: Hard 17.0] #1 Arc 7.9 #2 Ber 4.5 [Blood: Mag 46.2s S]` */
    internal fun text(run: RunRecord): String {
        val parts = listOfNotNull(
            "${run.floor} ${RunSummary.time(run)}",
            run.mapScore?.let { "[Map: ${it.grade.label} ${it.figures}]" },
            run.clearers.withIndex().joinToString(" ") { (i, row) -> "#${i + 1} ${row.name} ${RunSummary.score(row.score)}" },
            run.rows.firstOrNull { it.camper && it.bloodSeconds != null }?.let { row ->
                val seconds = row.bloodSeconds!!
                // Nobody gets to read `Kick` about themselves from a machine.
                val grade = BloodCamp.grade(seconds).takeUnless { it == BloodCamp.KICK }
                "[Blood: ${row.name} " + "%.1fs".format(Locale.ROOT, seconds) + grade?.let { " $it" }.orEmpty() + "]"
            },
        )
        return parts.joinToString(" ").take(LONGEST - "pc ".length)
    }

    /**
     * Anything the server sent, before it is shown. A note, by whoever, comes back in colours and with a line
     * for each part, and makes one's own needless. [colour] is that of a player's class.
     */
    fun arrived(message: Component, colour: (String) -> Int = ::classColour): Component {
        val said = SPOKEN.matchEntire(SighteAddons.plain(message.string))?.groupValues?.get(1) ?: return message
        val note = NOTE.matchEntire(said) ?: return message
        spoken = true
        this.message = null
        val from = message.string.lastIndexOf(said)
        return if (from < 0) message else before(message, from).append(paint(note, colour))
    }

    private fun paint(note: MatchResult, colour: (String) -> Int): Component {
        fun part(name: String) = note.groups[name]?.value
        val out = Component.empty()
        fun put(text: String, rgb: Int = WHITE, bold: Boolean = false) = out.append(Component.literal(text).withStyle { it.withColor(TextColor.fromRgb(rgb)).withBold(bold) })
        put(part("floor")!!, bold = true)
        put(" ${part("clear").orEmpty()}", SOFT)
        put(part("time")!!, if (part("clear") == null) SOFT else GOLD)
        part("grade")?.let { grade ->
            put("  Map: ", SOFT)
            put(grade, MapScore.Grade.entries.firstOrNull { it.label == grade }?.colour ?: WHITE)
            put(" ${part("figures")}")
        }
        CLEARER.findAll(part("clearers")!!).forEachIndexed { i, clearer ->
            val (place, name, score) = clearer.destructured
            put(if (i % PER_LINE == 0) "\n  " else "   ")
            put("#$place ", if (i == 0) GOLD else SOFT)
            put("$name ", colour(name))
            put(score, bold = true)
        }
        part("camper")?.let { name ->
            put("\n  Blood ", RunSummary.RED)
            put("$name ", colour(name))
            put(part("seconds")!!, bold = true)
            part("blood")?.let { put(" $it", RunSummary.gradeColour(it), bold = true) }
        }
        return out
    }

    /** The first [length] characters of [message], looking as they did: who it is from. */
    private fun before(message: Component, length: Int): MutableComponent {
        val out = Component.empty()
        var left = length
        message.visit({ style, text ->
            if (left > 0) out.append(Component.literal(text.take(left)).withStyle(style))
            left -= text.length
            Optional.empty<Unit>()
        }, Style.EMPTY)
        return out
    }

    private fun classColour(name: String) = PartyTracker.member(name)?.dungeonClass?.let(RunSummary::classColour) ?: WHITE

    private const val PER_LINE = 2
    private const val WHITE = 0xFFFFFF
    private const val SOFT = 0xAEB7C4
    private const val GOLD = 0xFFD166
}

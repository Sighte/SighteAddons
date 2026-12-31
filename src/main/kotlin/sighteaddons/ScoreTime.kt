package sighteaddons

/**
 * When the run reached 300 score: from then on the party may enter the boss, so that is when the clear is
 * done, however long somebody still stands in front of the portal.
 *
 * Hypixel does not say so. Odin, NoammAddons and others work the score out and announce it, and this takes
 * their word: the time they print, or else the moment they said it.
 */
object ScoreTime {
    /** [at] is this mod's own clock. [seconds] is Hypixel's, as the other mod printed it. */
    class Reached(val at: Int, val seconds: Int?)

    enum class Source { CHAT, TITLE, PARTY }

    var reached: Reached? = null
        private set
    private var source: Source? = null

    /** The run has ended, and whatever is said now is not about reaching anything. */
    private var closed = false

    fun close() {
        closed = true
    }

    fun reset() {
        reached = null
        source = null
        closed = false
    }

    /** One line without formatting codes: another mod's own, a title, or anything the server sent. */
    fun hear(text: String, from: Source, at: Int) {
        if (closed) return
        val line = if (from == Source.PARTY) PARTY.matchEntire(text)?.groupValues?.get(1) ?: return else text
        val heard = parse(line)
        if (heard == null) {
            // A wording this does not know is worth finding in the debug file.
            if (from == Source.CHAT && "300" in line && RunLog.enabled) {
                RunLog.event("score_line", "line" to PartyTracker.members().fold(line.take(100)) { out, member -> out.replace(member.name, RunLog.alias(member.name)) })
            }
            return
        }
        val old = reached
        reached = when {
            // A teammate can type anything. What a mod says on this client counts for more.
            old == null || (source == Source.PARTY && from != Source.PARTY) -> Reached(at, heard.seconds)
            // The first to speak may have been the one without a time.
            old.seconds == null && heard.seconds != null && from != Source.PARTY && at - old.at <= TOGETHER -> Reached(old.at, heard.seconds)
            else -> return
        }
        source = from
        RunLog.event("score300", "from" to from, "seconds" to heard.seconds)
    }

    internal class Heard(val seconds: Int?)

    /** What [line] says about reaching 300. Null if it is about anything else, 270 included. */
    internal fun parse(line: String): Heard? {
        if (!line.contains("score", ignoreCase = true) && !line.contains("S+")) return null
        val match = FORMATS.firstNotNullOfOrNull { it.matchEntire(line.trim()) } ?: return null
        return Heard(match.groups["time"]?.let { seconds(it.value) })
    }

    /** `5m 12s`, `05m 12s`, `5m` or `5:12`. A run cannot be done in less than [LEAST], so that is no time. */
    internal fun seconds(text: String): Int? {
        val clock = text.split(':').map { it.toIntOrNull() }
        val sum = if (clock.size > 1 && null !in clock) {
            clock.fold(0) { all, part -> all * 60 + part!! }
        } else {
            UNIT.findAll(text).sumOf { it.groupValues[1].toInt() * when (it.groupValues[2]) { "h" -> 3600; "m" -> 60; else -> 1 } }
        }
        return sum.takeIf { it >= LEAST }
    }

    private const val LEAST = 20

    /** Ticks within which two mods speak of the same moment. */
    private const val TOGETHER = 100

    private const val MOD = """(?:\[[^]]{1,20}] ?|\w{1,16} (?:»|>|:|\|) )?"""
    private const val TIME = """(?<time>(?:\d{1,2}h ?)?(?:\d{1,2}m ?)?(?:\d{1,2}s)?|\d{1,2}(?::\d\d){1,2})"""
    private val UNIT = Regex("""(\d+)([hms])""")
    private val FORMATS = listOf(
        // Odin: `Odin » 301 score reached in 05m 12s || M7.` NoammAddons: `[NA] 300 score reached in 5m 12s || M7.`
        Regex("""${MOD}3\d\d score reached in $TIME \|\| \w+\.?"""),
        // Devonian: `[Devonian] S+ reached at 05m 12s (M7)`.
        Regex("""${MOD}S\+ reached at $TIME \(\w+\)"""),
        // Skyblocker, Stella, and the titles of all of them: `300 Score Reached!`. IllegalMap adds `(05m 12s)`.
        Regex("""${MOD}300 score(?: reached)?!?(?::? \(?$TIME\)?)?""", RegexOption.IGNORE_CASE),
    )
    private val PARTY = Regex("""Party > (?:\[[^]]+] )*\w{1,16}(?: \S)?: (.*)""")
}

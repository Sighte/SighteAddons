package sighteaddons

import net.fabricmc.loader.api.FabricLoader

/**
 * Reads the per-player secret counts other mods print into the local chat after a run.
 *
 * They ask Hypixel's API for everybody's lifetime total before and after the run, and this mod never has to
 * talk to an API itself. The known formats were taken from the mods' sources in December 2026. Any other
 * line that names a party member and their secrets is understood as well ([anyCounts]), as long as it cannot
 * have been typed by somebody else.
 *
 * Those answers take a while: Odin starts a second and a half after the run and asks for one player after
 * the other, NoammAddons may wait five seconds for `/secretcount`. So [waiting] holds the summary back for
 * the mods that are installed.
 */
internal object OtherMods {
    /** [secrets] is null when the mod says that its own lookup failed. */
    class Line(val mod: String, val player: String, val secrets: Int?)

    private class Format(val mod: String, pattern: String, /** Anybody could type this into chat, so it has to come from this client. */ val ownOnly: Boolean = false) {
        val regex = Regex(pattern)
    }

    /** The mods by their id, as far as they are worth waiting for. */
    private val IDS = mapOf("odin" to "Odin", "noammaddons" to "NoammAddons", "stella" to "Stella", "devonian" to "Devonian", "frost" to "Frost", "engineerclient" to "ADM", "adm" to "ADM")

    /** Whoever printed a line in a wording this mod does not know. */
    private const val ANY = "another mod"

    private const val ADM_TAG = """(?:\[(?:ADM|EC)] )?"""

    private val FAILED = listOf(
        Format("ADM", ADM_TAG + """(?<name>\w{1,16}): (?:(?:\d+-\d+ )?\? secrets?(?: \d+ deaths?)?|\?)""", ownOnly = true),
        Format("Odin", """Odin » (?<name>\w{1,16}) -> Failed to get secrets"""),
        Format("NoammAddons", """\[(?:NA|Noamm)] (?<name>\w{1,16}): (?:\d+-)?\d+ Rooms \| \? Secrets?(?: \| \d+ Deaths?)?"""),
    )

    private val FORMATS = listOf(
        // `[ADM] Name: 3-5 12 secrets` as it is played with; its source has the tag on a headline of its own.
        // `3-5` are the rooms cleared alone and all of them, and are left out in its "Secret Totals" mode.
        Format("ADM", ADM_TAG + """(?<name>\w{1,16}): (?:\d+-\d+ )?(?<secrets>\d+) secrets?(?: \d+ deaths?)?""", ownOnly = true),
        Format("NoammAddons", """\[(?:NA|Noamm)] (?<name>\w{1,16}): (?:\d+-)?\d+ Rooms \| (?<secrets>\d+) Secrets?(?: \| \d+ Deaths?)?"""),
        Format("Stella", """\| (?<name>\w{1,16}) cleared \d+-\d+ rooms \| (?<secrets>\d+) secrets \| \d+ deaths"""),
        Format("BetterMap", """\[BM] (?<name>\w{1,16}) cleared \d+-\d+ rooms \| (?<secrets>\d+) secrets \| \d+ deaths"""),
        Format("Odin", """Odin » (?<name>\w{1,16}) -> (?<secrets>\d+) Secrets"""),
        Format("Skyblocker", """\[.+?] (?<name>\w{1,16}) \(\w+\) found (?<secrets>\d+) secrets\..*"""),
        Format("Devonian", """\[Devonian] (?<name>\w{1,16}) (?<secrets>\d+) Secrets"""),
        Format("Frost", """(?:\[Frost] )?(?<name>\w{1,16})(?: \([HMBAT]\))?: \d+ rooms, (?<secrets>\d+) secrets"""),
    )

    private val found = HashMap<String, Int>()

    /** Those of [found] that only a line in an unknown wording gave. A known one is better. */
    private val loose = HashSet<String>()

    /** The last line was a headline about secrets, so names and numbers below it belong to it. */
    private var heading = false

    /** Who has said something about the run that just ended. */
    private val spoke = HashSet<String>()

    /** Installed, but with nothing to say after the last run: most likely switched off there. */
    private var silent = emptySet<String>()
    private var quietFor = 0

    val installed: Set<String> by lazy { IDS.filterKeys(FabricLoader.getInstance()::isModLoaded).values.toSet() }

    /** Name to count, for the run that just ended. */
    fun counts(): Map<String, Int> = found

    /** A run has ended, and what is said from now on is about that one. */
    fun begin() {
        found.clear()
        loose.clear()
        heading = false
        spoke.clear()
        quietFor = 0
    }

    /** Nothing more is expected about this run, in which every mod had its chance to speak. */
    fun end(installed: Set<String> = this.installed) {
        silent = installed - spoke
    }

    /** Whether a mod still owes its lines. Asked once a tick, as they come in one burst. */
    fun waiting(installed: Set<String> = this.installed): Boolean {
        quietFor++
        return (installed - silent - spoke).isNotEmpty() || (spoke.isNotEmpty() && quietFor <= QUIET_TICKS)
    }

    /**
     * One line of chat, without formatting codes. Only names in the [party] are believed, and only up to the
     * [total] the party found. [own] says that this client wrote it, so any wording will do. True if it
     * brought a new count.
     */
    fun onLine(text: String, party: Set<String>, total: Int?, own: Boolean = false, self: String? = null): Boolean {
        val line = parse(text, own)
        if (line != null) {
            if (line.player !in party) return false
            heard(line.mod)
            return count(line.player, line.secrets ?: return false, total, known = true)
        }
        if (!own) return false
        var new = false
        for (part in text.split('\n')) {
            val counts = anyCounts(part, party, self, heading)
            heading = if (counts.isEmpty()) part.contains("secret", ignoreCase = true) else heading
            if (counts.isNotEmpty()) heard(ANY)
            for ((name, secrets) in counts) if (count(name, secrets, total, known = false)) new = true
        }
        return new
    }

    private fun heard(mod: String) {
        spoke.add(mod)
        quietFor = 0
    }

    private fun count(player: String, secrets: Int, total: Int?, known: Boolean): Boolean {
        // Some mods print a lifetime total when their first lookup failed. Nobody finds more than the party.
        if (secrets > (total?.plus(LATE) ?: MOST)) return false
        val old = found[player]
        val better = known && player in loose
        if (!better && old != null) {
            // Hypixel's totals trail, so where two mods disagree the higher one was asked later.
            if (secrets <= old || (!known && player !in loose)) return false
        }
        found[player] = secrets
        if (known) loose.remove(player) else loose.add(player)
        return old != secrets
    }

    /**
     * What [line] says about secrets, however it is worded: `Name: 12 secrets`, `Name found 12`, several
     * players in a row, or just `Name 12` below a [heading] about secrets.
     */
    internal fun anyCounts(line: String, party: Set<String>, self: String?, heading: Boolean = false): Map<String, Int> {
        val names = NAME.findAll(line).mapNotNull { word ->
            val name = word.value.takeIf { it in party } ?: self?.takeIf { word.value == ChatEvents.SELF } ?: return@mapNotNull null
            name to word.range
        }.toList()
        if (names.isEmpty()) return emptyMap()
        val about = heading || line.substring(0, names.first().second.first).contains("secret", ignoreCase = true)
        val out = LinkedHashMap<String, Int>()
        names.forEachIndexed { i, (name, at) ->
            val rest = line.substring(at.last + 1, names.getOrNull(i + 1)?.second?.first ?: line.length)
            val number = COUNT_FIRST.find(rest)?.groupValues?.get(1)
                ?: COUNT_AFTER.find(rest)?.groupValues?.get(1)
                ?: (if (about) JUST_COUNT.matchEntire(rest)?.groupValues?.get(1) else null)
            number?.filter(Char::isDigit)?.toIntOrNull()?.let { out.putIfAbsent(name, it) }
        }
        // `12 secrets by Name`.
        val (only, at) = names.singleOrNull() ?: return out
        if (out.isEmpty()) COUNT_FIRST.find(line.substring(0, at.first))?.groupValues?.get(1)?.filter(Char::isDigit)?.toIntOrNull()?.let { out[only] = it }
        return out
    }

    private val NAME = Regex("""\w+""")
    private const val NUMBER = """(?<![\d.,/-])(\d{1,3}(?:,\d{3})+|\d+)"""

    /** `12 secrets`, but not `12 secrets/min`. */
    private val COUNT_FIRST = Regex(NUMBER + """(?:\s*/\s*\d+)?[\sx(]*secrets?\b(?!\s*(?:/|per\b|average|avg))""", RegexOption.IGNORE_CASE)

    /** `Secrets: 12`. */
    private val COUNT_AFTER = Regex("""\bsecrets?(?: found)?\s*[:=»>-]?\s*""" + NUMBER + """(?![\d.]|\s*(?:deaths?|rooms?|crypts?|clears?)\b)""", RegexOption.IGNORE_CASE)

    /** Nothing but a number after the name, a class in brackets aside. */
    private val JUST_COUNT = Regex("""\s*(?:\([^)\d]*\)|\[[^]\d]*])?[^\w\d]*""" + NUMBER + """[^\w]*""")

    /**
     * The [counts] held against the run's own [total]. They stand as the mods gave them, except for a zero
     * that came of asking Hypixel too early:
     * - if there is a count for [everybody] and a good part of the total is missing, it is the zero's;
     * - if somebody has no count, what is missing may just as well be theirs, and if the counts add up to more
     *   than the total, any of them can be wrong. Then a zero falls only if by the [guess] that player found many.
     *
     * Counts that add up to more than the total have secrets of the run before in them, which Hypixel had not
     * counted yet when this one started. Those furthest above the [guess] are dropped until the rest fits.
     */
    fun settled(counts: Map<String, Int>, total: Int?, guess: Map<String, Double> = emptyMap(), everybody: Boolean = true): Map<String, Int> {
        val sum = counts.values.sum()
        return when {
            total == null || (everybody && sum < total - LATE) -> counts.filterValues { it > 0 }
            sum in total - LATE..total + LATE -> counts.toMap()
            else -> {
                val believed = counts.filter { (name, count) -> count > 0 || (guess[name] ?: 0.0) < DOUBT }
                if (sum < total) believed else fitting(believed, total, guess)
            }
        }
    }

    private fun fitting(counts: Map<String, Int>, total: Int, guess: Map<String, Double>): Map<String, Int> {
        val kept = counts.toMutableMap()
        var sum = counts.values.sum() + guess.filterKeys { it !in counts }.values.sum()
        for ((name, count) in counts.entries.sortedByDescending { (name, count) -> count - (guess[name] ?: count.toDouble()) }) {
            val over = count - (guess[name] ?: break)
            if (sum <= total + LATE || over <= 0.0) break
            kept.remove(name)
            sum -= over
        }
        return kept
    }

    /**
     * A zero is not believed of somebody who by the estimate found this many. In 14 logged runs the estimate
     * was up to 3.6 too high, and those with a wrong zero had 9.5 and more.
     */
    private const val DOUBT = 6.0

    /** Secrets the tab list may still have been missing when the run ended. */
    internal const val LATE = 2
    private const val QUIET_TICKS = 10
    private const val MOST = 150

    internal fun parse(text: String, own: Boolean = false): Line? {
        val line = text.trim()
        if (!line.contains("ecret") && !line.endsWith(": ?")) return null
        for (format in FORMATS) {
            if (format.ownOnly && !own) continue
            val match = format.regex.matchEntire(line) ?: continue
            val secrets = match.groups["secrets"]!!.value.toIntOrNull() ?: return null
            return Line(format.mod, match.groups["name"]!!.value, secrets)
        }
        for (format in FAILED) {
            if (format.ownOnly && !own) continue
            val match = format.regex.matchEntire(line) ?: continue
            return Line(format.mod, match.groups["name"]!!.value, null)
        }
        return null
    }
}

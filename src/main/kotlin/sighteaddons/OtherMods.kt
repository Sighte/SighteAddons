package sighteaddons

import net.fabricmc.loader.api.FabricLoader

/**
 * Reads the per-player secret counts other mods print into the local chat after a run.
 *
 * They ask Hypixel's API for everybody's lifetime total before and after the run, so they beat any
 * estimate, and this mod never has to talk to an API itself. The formats were taken from the mods' sources
 * in December 2026; a mod that rewords its line simply stops being read.
 *
 * Those answers take a while: Odin starts a second and a half after the run and asks for one player after
 * the other, NoammAddons may wait five seconds for `/secretcount`. So [waiting] holds the summary back for
 * the mods that are installed.
 */
internal object OtherMods {
    /** [secrets] is null when the mod says that its own lookup failed. */
    class Line(val mod: String, val player: String, val secrets: Int?)

    private class Format(val mod: String, pattern: String, /** Prints 0 when its lookup failed. */ val zeroIsUnknown: Boolean = false) {
        val regex = Regex(pattern)
    }

    /** The mods by their id, as far as they are worth waiting for. */
    private val IDS = mapOf("odin" to "Odin", "noammaddons" to "NoammAddons", "stella" to "Stella", "devonian" to "Devonian", "frost" to "Frost")

    private val FAILED = listOf(
        Format("Odin", """Odin » (?<name>\w{1,16}) -> Failed to get secrets"""),
        Format("NoammAddons", """\[(?:NA|Noamm)] (?<name>\w{1,16}): (?:\d+-)?\d+ Rooms \| \? Secrets?(?: \| \d+ Deaths?)?"""),
    )

    private val FORMATS = listOf(
        Format("NoammAddons", """\[(?:NA|Noamm)] (?<name>\w{1,16}): (?:\d+-)?\d+ Rooms \| (?<secrets>\d+) Secrets?(?: \| \d+ Deaths?)?""", true),
        Format("Stella", """\| (?<name>\w{1,16}) cleared \d+-\d+ rooms \| (?<secrets>\d+) secrets \| \d+ deaths"""),
        Format("BetterMap", """\[BM] (?<name>\w{1,16}) cleared \d+-\d+ rooms \| (?<secrets>\d+) secrets \| \d+ deaths"""),
        Format("Odin", """Odin » (?<name>\w{1,16}) -> (?<secrets>\d+) Secrets"""),
        Format("Skyblocker", """\[.+?] (?<name>\w{1,16}) \(\w+\) found (?<secrets>\d+) secrets\..*""", true),
        Format("Devonian", """\[Devonian] (?<name>\w{1,16}) (?<secrets>\d+) Secrets"""),
        Format("Frost", """(?:\[Frost] )?(?<name>\w{1,16})(?: \([HMBAT]\))?: \d+ rooms, (?<secrets>\d+) secrets"""),
    )

    private val found = HashMap<String, Int>()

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
     * One line of local chat, without formatting codes. Only names in the [party] are believed, and only up
     * to the [total] the party found. True if it brought a new count.
     */
    fun onLine(text: String, party: Set<String>, total: Int?): Boolean {
        val line = parse(text) ?: return false
        if (line.player !in party) return false
        spoke.add(line.mod)
        quietFor = 0
        // Some mods print a lifetime total when their first lookup failed. Nobody finds more than the party.
        if (line.secrets == null || line.secrets > (total ?: MOST)) return false
        // Hypixel's totals trail, so where two mods disagree the higher one was asked later.
        if (line.secrets <= (found[line.player] ?: -1)) return false
        found[line.player] = line.secrets
        return true
    }

    /**
     * The part of the counts that can be true. Hypixel's totals trail the game, so a mod may see nothing new,
     * or the last run's secrets on top. The run's own total is the check: nobody is said to have found none,
     * and counts for the whole party have to add up to about that total.
     */
    fun plausible(counts: Map<String, Int>, total: Int?, party: Int): Map<String, Int> {
        val found = counts.filterValues { it > 0 }
        if (total == null) return found
        val sum = found.values.sum()
        return if (sum > total + LATE || (found.size == party && sum < total * ENOUGH)) emptyMap() else found
    }

    private const val ENOUGH = 0.8

    /** Secrets the tab list may still have been missing when the run ended. */
    private const val LATE = 2
    private const val QUIET_TICKS = 10
    private const val MOST = 150

    internal fun parse(text: String): Line? {
        val line = text.trim()
        if (!line.contains("ecrets")) return null
        for (format in FORMATS) {
            val match = format.regex.matchEntire(line) ?: continue
            val secrets = match.groups["secrets"]!!.value.toIntOrNull() ?: return null
            return Line(format.mod, match.groups["name"]!!.value, secrets.takeIf { it > 0 || !format.zeroIsUnknown })
        }
        for (format in FAILED) {
            val match = format.regex.matchEntire(line) ?: continue
            return Line(format.mod, match.groups["name"]!!.value, null)
        }
        return null
    }
}

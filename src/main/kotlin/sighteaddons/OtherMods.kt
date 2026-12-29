package sighteaddons

/**
 * Reads the per-player secret counts other mods print into the local chat after a run.
 *
 * They got those counts from Hypixel's API, so they beat any estimate. The formats were taken from the
 * mods' sources in December 2026; a mod that rewords its line simply stops being read.
 */
internal object OtherMods {
    class Line(val mod: String, val player: String, val secrets: Int)

    private class Format(val mod: String, pattern: String, /** Prints 0 when its lookup failed. */ val zeroIsUnknown: Boolean = false) {
        val regex = Regex(pattern)
    }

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

    /** Name to count, for the run that just ended. */
    fun counts(): Map<String, Int> = found

    fun reset() = found.clear()

    /** One line of local chat, without formatting codes. Only names in the party are believed. */
    fun onLine(text: String) {
        val line = parse(text) ?: return
        if (PartyTracker.member(line.player) == null) return
        // Some mods print a lifetime total when their first lookup failed. Nobody finds more than the party.
        if (line.secrets > (PartyTracker.floorSecrets ?: MOST)) return
        found[line.player] = line.secrets
        RunLog.event("other_mod", "mod" to line.mod, "player" to RunLog.alias(line.player), "secrets" to line.secrets)
    }

    private const val MOST = 150

    internal fun parse(text: String): Line? {
        val line = text.trim()
        if (!line.contains("ecrets")) return null
        for (format in FORMATS) {
            val match = format.regex.matchEntire(line) ?: continue
            val secrets = match.groups["secrets"]!!.value.toIntOrNull() ?: return null
            if (secrets == 0 && format.zeroIsUnknown) return null
            return Line(format.mod, match.groups["name"]!!.value, secrets)
        }
        return null
    }
}

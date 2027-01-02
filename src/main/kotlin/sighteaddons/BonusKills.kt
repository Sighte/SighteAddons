package sighteaddons

/** What Hypixel pays a bonus for besides crypts, once per run each. [score] is what it is worth there. */
enum class BonusKill(val label: String, private val score: Int) {
    MIMIC("Mimic", 2),
    PRINCE("Prince", 1),
    ;

    /** A crypt is one score and worth as much as a secret, so these are paid at the same rate. */
    val worth get() = score * ClearScore.SECRET
}

/**
 * Who killed the Mimic and the Prince.
 *
 * The Prince's line in chat goes to the killer, whose mod then tells the party. So whoever says it, did it.
 *
 * For the Mimic there is no line, and mods tell the party as soon as they see it die, from wherever. So whoever
 * stood in its room counts, if this client saw it too. What the party says is only for when it did not.
 */
object BonusKills {
    /** Others who say the same within this time mean the same kill, and share it. */
    private const val SAME_TICKS = 40

    private class Kill(val at: Int, val by: LinkedHashSet<String>, val seen: Boolean)

    private val kills = HashMap<BonusKill, Kill>()

    private const val PRINCE_FALLS = "A Prince falls. +1 Bonus Score"
    private val CHARMED = Regex("""CHARM You charmed a Mimic and captured .*[Ss]hards?.*""")
    private val PARTY = Regex("""Party > (?:\[[^]]+] )*(\w{1,16})(?: \S)?: (.*)""")
    private val SAID = mapOf(
        BonusKill.MIMIC to Regex("""(?i)mimic (?:dead|killed|slain)!?|[$]skytils-dungeon-score-mimic[$]"""),
        BonusKill.PRINCE to Regex("""(?i)prince (?:dead|killed|slain)!?|[$]skytils-dungeon-score-prince[$]"""),
    )

    fun reset() = kills.clear()

    /** A line from the server. */
    fun onChat(text: String, self: String?, party: Set<String>, at: Int) {
        val line = text.trim()
        when {
            line == PRINCE_FALLS -> self?.let { claim(BonusKill.PRINCE, it, at) }
            CHARMED.matches(line) -> self?.let { claim(BonusKill.MIMIC, it, at) }
            else -> {
                val (name, said) = PARTY.matchEntire(line)?.destructured ?: return
                if (name !in party) return
                SAID.entries.firstOrNull { it.value.matches(said.trim()) }?.let { claim(it.key, name, at) }
            }
        }
    }

    /** This client saw the Mimic die, with [near] next to it. */
    fun onMimicSeen(near: Collection<String>, at: Int) {
        if (near.isEmpty() || kills[BonusKill.MIMIC]?.let { it.seen || at - it.at > SAME_TICKS } == true) return
        put(BonusKill.MIMIC, Kill(at, LinkedHashSet(near), seen = true))
    }

    private fun claim(kill: BonusKill, name: String, at: Int) {
        val known = kills[kill]
        when {
            known == null -> put(kill, Kill(at, linkedSetOf(name), seen = false))
            !known.seen && at - known.at <= SAME_TICKS && known.by.add(name) -> put(kill, known)
        }
    }

    private fun put(kill: BonusKill, what: Kill) {
        kills[kill] = what
        RunLog.event("bonus_kill", "kill" to kill.label, "seen" to what.seen, "by" to what.by.joinToString { RunLog.alias(it) })
    }

    /** Each killer's part, adding up to 1 per kill. */
    fun shares(): Map<BonusKill, Map<String, Double>> = kills.mapValues { (_, kill) -> kill.by.associateWith { 1.0 / kill.by.size } }
}

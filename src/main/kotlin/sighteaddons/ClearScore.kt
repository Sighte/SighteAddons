package sighteaddons

/**
 * Turns what was observed in a run into one number per player. Pure: no Minecraft, no state.
 *
 * **Clearers** get
 * - each cleared room's worth ([RoomWeights]), split by the time each spent in it before it was cleared;
 *   a puzzle's goes to whoever solved it, also if they had left before it was marked as done,
 * - [SECRET] per secret: the count another mod has for them, or an estimate where there is none,
 * - [SECRET] for each of the run's first five crypts, by who was in the room,
 * - [BonusKill.worth] for the Mimic and the Prince.
 *
 * **The Mage** gets the blood camp and nothing else ([BloodCamp.points]), and takes nothing from the others
 * either: a room or a crypt on the way to blood is shared among the clearers who were there. Their secrets are
 * counted like everybody's, but bring them no points. A Mage who is alone in the dungeon is a clearer.
 */
object ClearScore {
    const val SECRET = 0.25

    /** Hypixel pays the bonus for five crypts per run, whoever breaks them. */
    const val CRYPT_CAP = 5

    /** One second in a room is the least that counts as being there. */
    const val MIN_TICKS = 20

    /** Less than this share of the longest stay is walking through, not helping. */
    private const val MIN_SHARE = 0.15

    /** How much of the camp a Mage has to be in the blood room to be the camper. */
    private const val MAGE_SHARE = 0.3

    /** The same for everybody else, for parties without a camping Mage. */
    private const val OTHER_SHARE = 0.5

    /** And the least that is a camp at all rather than a look inside. */
    private const val SOME_SHARE = 0.2

    /** What a tick before the clear is worth when estimating secrets. */
    private const val SEARCHING_BEFORE = 0.25

    class Player(val name: String, val dungeonClass: String, val deaths: Int = 0)

    class Room(
        val label: String,
        val worth: Double,
        val cleared: Boolean,
        /** Ticks per player up to the clear. */
        val clearTicks: Map<String, Int>,
        /** Ticks per player over the whole run: secrets are often collected after the clear. */
        val allTicks: Map<String, Int> = clearTicks,
        /** Secrets known to have been found here. */
        val secrets: Int = 0,
        /** Secrets the room has. */
        val maxSecrets: Int = secrets,
        /** Crypts per player who stood in the room when they broke. */
        val crypts: Map<String, Double> = emptyMap(),
        val blood: Boolean = false,
        /** A puzzle's solvers and their parts, where that is known. The time spent does not matter then. */
        val solvedBy: Map<String, Double> = emptyMap(),
    )

    class Run(
        val players: List<Player>,
        val rooms: List<Room>,
        val bloodSeconds: Double?,
        /** `Secrets Found` from the tab list, the whole party's. */
        val floorSecrets: Int?,
        /** Real counts, which other mods looked up. */
        val knownSecrets: Map<String, Int>,
        /** Joined late: a camp may have been over before anybody looked. */
        val late: Boolean = false,
        /** Who killed the Mimic and the Prince, and their parts of it. */
        val kills: Map<BonusKill, Map<String, Double>> = emptyMap(),
    )

    class RoomShare(val label: String, val share: Double, val points: Double)

    class Row(
        val name: String,
        val dungeonClass: String,
        /** Null when there is nothing to judge: a Mage whose blood room was never finished. */
        val score: Double?,
        val rooms: List<RoomShare>,
        /** Null when no mod had a count for this player and there was nothing to estimate it from. */
        val secrets: Double?,
        /** Another mod's count. Otherwise what the others left of the total, or [secretsGuessed]. */
        val secretsExact: Boolean,
        val secretsGuessed: Boolean,
        val deaths: Int,
        val camper: Boolean,
        /** Scored on the camp and on nothing else: the Mage. Not comparable with the clearers. */
        val campOnly: Boolean,
        /** Set for the camper only. */
        val bloodSeconds: Double?,
        val crypts: Double = 0.0,
        /** This player's part of each bonus kill. */
        val kills: Map<BonusKill, Double> = emptyMap(),
    ) {
        /** Crypts, Mimic and Prince. */
        val bonus get() = crypts * SECRET + kills.entries.sumOf { (kill, share) -> kill.worth * share }
    }

    /** The clearers, best first, and after them whoever only camped. */
    fun rows(run: Run): List<Row> {
        val camper = camper(run)
        val aside = camper?.takeIf { isMage(it) && run.players.size > 1 }?.name
        val secrets = secrets(run)
        // Alone, the party's total is the player's own.
        val alone = run.players.size == 1 && run.floorSecrets != null
        val onlyOne = rest(run) != null && run.players.count { it.name !in run.knownSecrets } == 1
        val crypts = HashMap<String, Double>()
        val rooms = HashMap<String, MutableList<RoomShare>>()
        for (room in run.rooms) {
            for ((name, share) in paid(room.crypts, aside)) crypts.merge(name, share, Double::plus)
            if (!room.cleared || room.worth <= 0.0) continue
            for ((name, share) in shares(room, aside)) {
                rooms.getOrPut(name) { ArrayList() }.add(RoomShare(room.label, share, share * room.worth))
            }
        }
        val kills = run.kills.mapValues { paid(it.value, aside) }
        return run.players.map { player ->
            val own = rooms[player.name].orEmpty().sortedByDescending { it.points }
            val found = secrets[player.name]
            val broken = crypts[player.name] ?: 0.0
            val killed = kills.mapNotNull { (kill, by) -> by[player.name]?.let { kill to it } }.toMap()
            val clear = own.sumOf { it.points } + ((found ?: 0.0) + broken) * SECRET + killed.entries.sumOf { (kill, share) -> kill.worth * share }
            val camping = player.name == camper?.name
            val campOnly = player.name == aside
            val blood = if (camping) run.bloodSeconds?.let(BloodCamp::points) else null
            Row(
                name = player.name,
                dungeonClass = player.dungeonClass,
                score = when {
                    !camping -> clear
                    campOnly -> blood
                    else -> clear + (blood ?: 0.0)
                },
                rooms = own,
                secrets = found,
                secretsExact = alone || player.name in run.knownSecrets,
                secretsGuessed = found != null && player.name !in run.knownSecrets && !onlyOne,
                deaths = player.deaths,
                camper = camping,
                campOnly = campOnly,
                bloodSeconds = if (camping) run.bloodSeconds else null,
                crypts = broken,
                kills = killed,
            )
        }.sortedWith(compareBy<Row> { it.campOnly }.thenByDescending { it.score ?: -1.0 }.thenBy { it.name })
    }

    private fun isMage(player: Player) = player.dungeonClass.equals("Mage", ignoreCase = true)

    /**
     * Who camped blood. The Mage who was there; with two Mages, the one who was there longer. A Mage who
     * cleared while somebody else camped is scored as a clearer, and the camper gets the blood points on
     * top of their rooms. A lone Mage with no camp to compare against is still judged by the camp.
     */
    internal fun camper(run: Run): Player? {
        val inBlood = run.rooms.firstOrNull { it.blood }?.clearTicks.orEmpty()
        fun time(player: Player) = inBlood[player.name] ?: 0
        val camp = (run.bloodSeconds ?: 0.0) * 20
        val mages = run.players.filter(::isMage)
        val longest = run.players.maxByOrNull(::time)
        val mage = mages.maxByOrNull(::time)
        if (mage != null && time(mage) > 0 && time(mage) >= camp * MAGE_SHARE) return mage
        val other = run.players.filterNot(::isMage).maxByOrNull(::time)
        if (other != null && camp > 0 && time(other) >= camp * OTHER_SHARE) return other
        // Too short for either, by dying or by coming late. Whoever was there for a good part still camped.
        return longest?.takeIf { camp > 0 && time(it) >= camp * SOME_SHARE } ?: mages.singleOrNull().takeUnless { run.late && run.bloodSeconds == null }
    }

    /** Who is paid for clearing [room]. Without [aside], the camping Mage, unless there was nobody else. */
    fun shares(room: Room, aside: String?): Map<String, Double> {
        val solvers = room.solvedBy.minus(aside.orEmpty())
        if (solvers.isNotEmpty()) return solvers.values.sum().let { all -> solvers.mapValues { it.value / all } }
        return shares(room.clearTicks.minus(aside.orEmpty()).filterValues { it > 0 }.ifEmpty { room.clearTicks })
    }

    /** Hands the part of [aside] to the others, if there are any. */
    private fun paid(parts: Map<String, Double>, aside: String?): Map<String, Double> {
        val others = parts.minus(aside.orEmpty())
        if (others.size == parts.size || others.isEmpty()) return parts
        val scale = parts.values.sum() / others.values.sum()
        return others.mapValues { it.value * scale }
    }

    /**
     * Each player's part of a room, adding up to 1. If nobody stayed for a second, whoever was seen at
     * all: a room that clears as you step in was still cleared by you.
     */
    internal fun shares(ticks: Map<String, Int>): Map<String, Double> {
        val longest = ticks.values.maxOrNull() ?: return emptyMap()
        if (longest <= 0) return emptyMap()
        val least = maxOf(MIN_TICKS.toDouble(), longest * MIN_SHARE)
        val present = ticks.filterValues { it >= least }.ifEmpty { ticks.filterValues { it > 0 } }
        val total = present.values.sum().toDouble()
        return present.mapValues { it.value / total }
    }

    /**
     * Secrets per player. The counts of other mods stand as they are. If they left out exactly one player,
     * that one found the rest of the party's total: Odin does so with the local player. If several are
     * missing, or all because there is no such mod, that rest is split among them as [guess] sees it.
     */
    internal fun secrets(run: Run): Map<String, Double> {
        val names = run.players.map { it.name }
        val out = HashMap<String, Double>()
        for (name in names) run.knownSecrets[name]?.let { out[name] = it.toDouble() }
        val missing = names.filter { it !in out }
        val rest = rest(run)
        if (missing.size == 1 && rest != null) {
            out[missing.single()] = rest
            return out
        }
        val guess = guess(run)
        val guessed = missing.sumOf { guess[it] ?: 0.0 }
        // Nobody was seen anywhere: there is nothing to go by.
        if (guessed <= 0.0) return out
        for (name in missing) out[name] = (guess[name] ?: 0.0) * (if (rest == null) 1.0 else rest / guessed)
        return out
    }

    /**
     * What the known counts leave of the party's total. Null without a total, and when they add up to more
     * than it: Hypixel's answers trail, so a count may have secrets of the run before in it.
     */
    private fun rest(run: Run): Double? {
        val known = run.players.sumOf { run.knownSecrets[it.name] ?: 0 }
        val total = run.floorSecrets?.takeIf { known <= it + OtherMods.LATE } ?: return null
        return (total - known).coerceAtLeast(0).toDouble()
    }

    /**
     * An estimate of everybody's secrets, for when no mod counted them. Each room's go to those who were in
     * it, by the square of their time: whoever stayed searched it, whoever was there half as long mostly
     * passed through. Time before the clear went into fighting and counts for a quarter.
     *
     * Held against ADM's counts of three runs, this was off by 0.4 to 1.1 secrets a player, and plain time
     * by 1.3 to 2.8.
     *
     * The game only shows the counters of the rooms the local player stood in. Secrets that no counter
     * accounts for are spread over the rooms that still have some to give.
     */
    internal fun guess(run: Run): Map<String, Double> {
        val open = run.rooms.sumOf { (it.maxSecrets - it.secrets).coerceAtLeast(0) }
        val unseen = ((run.floorSecrets ?: 0) - run.rooms.sumOf { it.secrets }).coerceIn(0, open)
        val chance = if (open > 0) unseen.toDouble() / open else 0.0
        val out = HashMap<String, Double>()
        for (room in run.rooms) {
            val found = room.secrets + (room.maxSecrets - room.secrets).coerceAtLeast(0) * chance
            if (found <= 0.0) continue
            val weights = room.allTicks.mapValues { (name, all) ->
                val fighting = room.clearTicks[name] ?: 0
                (all - fighting + fighting * SEARCHING_BEFORE).let { it * it }
            }
            val sum = weights.values.sum()
            if (sum > 0.0) for ((name, weight) in weights) out.merge(name, weight / sum * found, Double::plus)
        }
        return out
    }
}

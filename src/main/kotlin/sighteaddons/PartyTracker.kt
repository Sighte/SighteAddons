package sighteaddons

import net.minecraft.client.Minecraft
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes
import net.minecraft.world.level.saveddata.maps.MapItemSavedData
import sighteaddons.mixin.PlayerTabOverlayAccessor

/** One party member over the whole run. [dungeonClass] survives a death, which hides it in the tab list. */
class Member(val name: String) {
    var dungeonClass = ""
    var alive = true
    var deaths = 0

    /** The room cell last seen in, and when. */
    var cell: Pos? = null
    var seenAt = Int.MIN_VALUE

    val track = Track()

    /** The last position, and a marker far away from it that still has to prove itself. */
    internal var last: PartyTracker.Point? = null
    internal var doubtful: PartyTracker.Point? = null

    /** Alive, but without a marker on the map. */
    internal var absent = false

    /** When chat last said this player died or was revived. */
    var chatAt = Int.MIN_VALUE
}

/**
 * Who is in the party and which room each of them is in.
 *
 * Three sources for a position, best first:
 * 1. the local player's own coordinates;
 * 2. a teammate's own entity, whenever it is loaded - exact, and it carries their name;
 * 3. their marker on the dungeon map, which works at any distance but is anonymous. Markers come in tab
 *    order, so they can be counted off. When one is missing, the ones belonging to teammates known from
 *    2. are taken out first, which keeps that player from shifting everybody else by a room.
 */
object PartyTracker {
    /** `[42] [MVP+] Name (Berserk VII)`. The rank class is `[^\]]+` because of the `+`. */
    internal val TAB = Regex("""\[\d+] (?:\[[^\]]+] )*(?<name>[A-Za-z0-9_]+) (?:.+ )?\((?<cls>\S+) ?(?<lvl>[LXVI0]+)?\)""")
    private val SECRETS = Regex("""Secrets Found: (\d+)""")
    private val SOLVED = Regex("""\s*(\w+(?: \w+)*): \[✔](?: ?\(\w*\))?\s*""")
    private val CRYPTS = Regex("""Crypts: (\d+)""")

    /** Chat is ahead of the tab list by up to two seconds; for that long the tab may not contradict it. */
    private const val CHAT_WINS_TICKS = 60

    /** How long a player keeps their last room while no source can place them. */
    private const val CARRY_TICKS = 20

    /** Blocks a map marker may lag behind the player it belongs to. */
    private const val MARKER_REACH = 24.0

    /** Blocks between two samples beyond which a marker needs confirming. */
    private const val LEAP = 36.0

    private val slots = arrayOfNulls<Member>(5)
    private val byName = LinkedHashMap<String, Member>()

    var self: String? = null
        private set

    /** Party totals from the tab list; null until it has shown them. */
    var floorSecrets: Int? = null
        private set
    var crypts: Int? = null
        private set

    class Death(val at: Int, val player: String)

    private val deaths = ArrayList<Death>()

    /** How often each source placed somebody, for the debug file. */
    private var bySelf = 0
    private var byEntity = 0
    private var byMarker = 0
    private var unplaced = 0

    fun deaths(): List<Death> = deaths

    fun logSources() = RunLog.event("sources", "self" to bySelf, "entity" to byEntity, "marker" to byMarker, "unplaced" to unplaced)

    fun members(): Collection<Member> = byName.values

    fun member(name: String): Member? = byName[name]

    fun reset() {
        slots.fill(null)
        byName.clear()
        self = null
        floorSecrets = null
        crypts = null
        deaths.clear()
        bySelf = 0
        byEntity = 0
        byMarker = 0
        unplaced = 0
    }

    // --- the tab list, once a second -------------------------------------------------------------

    fun readTab(client: Minecraft) {
        self = client.player?.gameProfile?.name ?: self
        val online = client.connection?.onlinePlayers ?: return
        val rows = online.sortedWith(PlayerTabOverlayAccessor.getOrdering()).map { it.tabListDisplayName?.string?.trim() }
        readRows(rows, DungeonSession.runTicks)
    }

    /** The party sits in rows 1, 5, 9, 13 and 17 of the sorted list. */
    internal fun readRows(rows: List<String?>, at: Int) {
        for (i in slots.indices) {
            val match = rows.getOrNull(1 + i * 4)?.let { TAB.matchEntire(it) }
            if (match == null) {
                slots[i] = null
                continue
            }
            val name = match.groupValues[1]
            val state = match.groupValues[2]
            val member = byName.getOrPut(name) {
                Member(name).also { RunLog.event("player", "id" to RunLog.alias(name), "class" to state) }
            }
            slots[i] = member
            if (state != "DEAD" && state != "EMPTY") member.dungeonClass = state
            if (at - member.chatAt.toLong() <= CHAT_WINS_TICKS) continue
            if (state == "DEAD") {
                if (member.alive) died(member, "tab")
            } else {
                member.alive = true
            }
        }
        for (row in rows) {
            if (row == null) continue
            if (row.startsWith("Secrets Found:")) {
                SECRETS.matchEntire(row)?.let { floorSecrets = maxOf(floorSecrets ?: 0, it.groupValues[1].toInt()) }
            } else if (row.startsWith("Crypts:")) {
                CRYPTS.matchEntire(row)?.let { crypts = it.groupValues[1].toInt() }
            } else if (row.contains("[✔]")) {
                SOLVED.matchEntire(row)?.let { RoomTracker.onPuzzleDone(it.groupValues[1]) }
            }
        }
    }

    fun onDeath(name: String, at: Int) {
        val member = byName[name] ?: return
        if (member.alive) died(member, "chat")
        member.chatAt = at
    }

    fun onRevive(name: String, at: Int) {
        val member = byName[name] ?: return
        member.alive = true
        member.chatAt = at
    }

    private fun died(member: Member, source: String) {
        member.alive = false
        member.deaths++
        deaths.add(Death(DungeonSession.runTicks, member.name))
        RunLog.event("death", "player" to RunLog.alias(member.name), "source" to source)
    }

    // --- positions -------------------------------------------------------------------------------

    internal class Point(val x: Double, val z: Double) {
        fun distanceSquared(other: Point) = (x - other.x) * (x - other.x) + (z - other.z) * (z - other.z)
    }

    /** Updates every living member's [Member.cell]. Returns the ones that can be placed right now. */
    fun locate(client: Minecraft, map: MapItemSavedData, at: Int): List<Member> {
        val level = client.level ?: return emptyList()
        val seen = ArrayList<Point>(4)
        val hidden = ArrayList<Member>(4)
        val loaded = level.players()
        for (member in slots) {
            if (member == null || !member.alive) continue
            val mine = member.name == self
            val entity = if (mine) client.player else loaded.firstOrNull { it.gameProfile.name == member.name }
            if (entity == null) {
                hidden.add(member)
                continue
            }
            // Done clearing. Where they are now is not on this map.
            if (DungeonSession.atBoss(DungeonSession.floor, entity.x, entity.z)) continue
            place(member, entity.x, entity.z, at)
            if (mine) bySelf++ else byEntity++
            if (!mine) seen.add(Point(entity.x, entity.z))
        }
        if (hidden.isNotEmpty()) {
            val markers = markers(map)
            val others = slots.filter { it != null && it.alive && it.name != self }
            // A marker for everybody: the order settles it. Guessing by distance would let two players who stand
            // together swap markers, and shift everybody between them in the list.
            val left = if (markers.size == others.size) hidden.map { markers[others.indexOf(it)] } else free(seen, markers).map { markers[it] }
            follow(hidden, left, at)
        }
        return slots.filterNotNull().filter { it.alive && at - it.seenAt.toLong() <= CARRY_TICKS }
    }

    /**
     * Hands the markers that are left to the players nobody can see. Both are in tab order, so equal numbers
     * settle it. Otherwise somebody has no marker, for one because they went ahead to the boss: they are the
     * one nobody's marker carries on from, and stay out of the count until it is right again.
     */
    internal fun follow(hidden: List<Member>, free: List<Point>, at: Int) {
        if (free.size >= hidden.size) hidden.forEach { it.absent = false }
        val there = hidden.filterNot { it.absent }
        if (there.size == free.size) {
            byMarker += there.size
            unplaced += hidden.size - there.size
            there.forEachIndexed { i, member -> if (believable(member, free[i], at)) place(member, free[i].x, free[i].z, at) }
            return
        }
        val near = nearest(hidden.map { m -> m.last?.takeIf { at - m.seenAt.toLong() <= CARRY_TICKS } }, free)
        byMarker += near.size
        unplaced += hidden.size - near.size
        for ((i, marker) in near) place(hidden[i], free[marker].x, free[marker].z, at)
        if (free.size < hidden.size && near.size == free.size) hidden.forEachIndexed { i, member -> member.absent = i !in near }
    }

    /**
     * Whether a marker may move [member] there. A leap across the map is real and stays where it is; when
     * two markers trade places in the list for a moment, both players seem to leap and leap back. So a
     * jump counts from the second sample that agrees with it.
     */
    internal fun believable(member: Member, marker: Point, at: Int): Boolean {
        val last = member.last
        val far = last != null && at - member.seenAt.toLong() <= CARRY_TICKS && last.distanceSquared(marker) > LEAP * LEAP
        val doubtful = member.doubtful
        member.doubtful = if (far) marker else null
        return !far || (doubtful != null && doubtful.distanceSquared(marker) <= LEAP * LEAP)
    }

    internal fun place(member: Member, x: Double, z: Double, at: Int) {
        member.track.add(at, x, z)
        member.last = Point(x, z)
        member.doubtful = null
        member.absent = false
        val cell = DungeonGrid.physicalRoomPos(x, z)
        if (RunLog.enabled && member.cell != cell) {
            RunLog.event("move", "player" to RunLog.alias(member.name), "cell" to "${cell.x},${cell.z}")
        }
        member.cell = cell
        member.seenAt = at
    }

    /** Teammates' markers in world coordinates, in map order. The local player's is the frame. */
    private fun markers(map: MapItemSavedData): List<Point> {
        val mapEntrance = DungeonSession.mapEntrance ?: return emptyList()
        val physicalEntrance = DungeonSession.physicalEntrance ?: return emptyList()
        val out = ArrayList<Point>(4)
        for (decoration in map.decorations) {
            if (decoration.type().value() == MapDecorationTypes.FRAME.value()) continue
            val (x, z) = DungeonGrid.mapToPhysical(
                mapEntrance, DungeonSession.mapRoomSize, physicalEntrance,
                decoration.x() / 2.0 + 64, decoration.y() / 2.0 + 64,
            )
            out.add(Point(x, z))
        }
        return out
    }

    /**
     * The markers of the teammates nobody can see, in tab order: what is left once the [seen] ones have each
     * claimed the marker nearest to them.
     */
    internal fun free(seen: List<Point>, markers: List<Point>): List<Int> {
        val free = markers.indices.toMutableList()
        val waiting = seen.toMutableList()
        while (waiting.isNotEmpty() && free.isNotEmpty()) {
            var best = Double.MAX_VALUE
            var player: Point? = null
            var marker = -1
            for (p in waiting) for (m in free) {
                val distance = p.distanceSquared(markers[m])
                if (distance < best) {
                    best = distance
                    player = p
                    marker = m
                }
            }
            if (best > MARKER_REACH * MARKER_REACH) break
            waiting.remove(player)
            free.remove(marker)
        }
        return free
    }

    /** Pairs players with the markers that carry on from where they were [last], closest first. Null is unknown. */
    internal fun nearest(last: List<Point?>, markers: List<Point>): Map<Int, Int> {
        val out = HashMap<Int, Int>()
        val pairs = last.indices.flatMap { i -> markers.indices.mapNotNull { m -> last[i]?.let { Triple(i, m, it.distanceSquared(markers[m])) } } }
        for ((i, marker, distance) in pairs.sortedBy { it.third }) {
            if (distance > MARKER_REACH * MARKER_REACH) break
            if (i !in out && marker !in out.values) out[i] = marker
        }
        return out
    }
}

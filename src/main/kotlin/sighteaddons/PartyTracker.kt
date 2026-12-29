package sighteaddons

import net.minecraft.client.Minecraft
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes
import net.minecraft.world.level.saveddata.maps.MapItemSavedData
import sighteaddons.mixin.PlayerTabOverlayAccessor
import java.util.UUID

/** One party member over the whole run. [dungeonClass] survives a death, which hides it in the tab list. */
class Member(val name: String) {
    var uuid: UUID? = null
    var dungeonClass = ""
    var alive = true
    var deaths = 0

    /** The room cell last seen in, and when. */
    var cell: Pos? = null
    var seenAt = Int.MIN_VALUE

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
 *    order, so they can be counted off - after the ones belonging to teammates known from 2. are taken
 *    out, which is what keeps one dead or missing player from shifting everybody else by a room.
 */
object PartyTracker {
    /** `[42] [MVP+] Name (Berserk VII)`. The rank class is `[^\]]+` because of the `+`. */
    internal val TAB = Regex("""\[\d+] (?:\[[^\]]+] )*(?<name>[A-Za-z0-9_]+) (?:.+ )?\((?<cls>\S+) ?(?<lvl>[LXVI0]+)?\)""")
    private val SECRETS = Regex("""Secrets Found: (\d+)""")
    private val CRYPTS = Regex("""Crypts: (\d+)""")

    /** Chat is ahead of the tab list by up to two seconds; for that long the tab may not contradict it. */
    private const val CHAT_WINS_TICKS = 60

    /** How long a player keeps their last room while no source can place them. */
    private const val CARRY_TICKS = 20

    /** Blocks a map marker may lag behind the player it belongs to. */
    private const val MARKER_REACH = 24.0

    private val slots = arrayOfNulls<Member>(5)
    private val byName = LinkedHashMap<String, Member>()

    var self: String? = null
        private set

    /** Party totals from the tab list; null until it has shown them. */
    var floorSecrets: Int? = null
        private set
    var crypts: Int? = null
        private set

    fun members(): Collection<Member> = byName.values

    fun member(name: String): Member? = byName[name]

    fun reset() {
        slots.fill(null)
        byName.clear()
        self = null
        floorSecrets = null
        crypts = null
    }

    // --- the tab list, once a second -------------------------------------------------------------

    fun readTab(client: Minecraft) {
        self = client.player?.gameProfile?.name ?: self
        val online = client.connection?.onlinePlayers ?: return
        val rows = online.sortedWith(PlayerTabOverlayAccessor.getOrdering()).map { it.tabListDisplayName?.string?.trim() }
        readRows(rows, DungeonSession.runTicks)
        for (info in online) byName[info.profile.name]?.uuid = info.profile.id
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
            place(member, DungeonGrid.physicalRoomPos(entity.x, entity.z), at)
            if (!mine) seen.add(Point(entity.x, entity.z))
        }
        if (hidden.isNotEmpty()) {
            val markers = markers(map)
            match(seen, hidden.size, markers)?.forEachIndexed { i, marker ->
                place(hidden[i], DungeonGrid.physicalRoomPos(markers[marker].x, markers[marker].z), at)
            }
        }
        return slots.filterNotNull().filter { it.alive && at - it.seenAt.toLong() <= CARRY_TICKS }
    }

    private fun place(member: Member, cell: Pos, at: Int) {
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
     * Which marker belongs to each of the [hidden] teammates, in tab order - or null when the counts do
     * not work out. Then nobody is placed: no position beats a wrong one.
     *
     * [seen] teammates each claim the marker nearest to them first.
     */
    internal fun match(seen: List<Point>, hidden: Int, markers: List<Point>): List<Int>? {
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
        return free.takeIf { waiting.isEmpty() && it.size == hidden }
    }
}

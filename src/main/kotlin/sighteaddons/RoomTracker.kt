package sighteaddons

import net.minecraft.world.level.Level
import net.minecraft.world.level.saveddata.maps.MapItemSavedData

/** One room of the run: who was in it for how long, and how it ended. */
class TrackedRoom(val type: RoomType, val mapSegments: Set<Pos>, val cells: Set<Pos>) {
    var info: RoomInfo? = null

    /** Ticks per player, before and after the clear. */
    val before = HashMap<String, Int>()
    val after = HashMap<String, Int>()

    var cleared = false

    /** In the run's ticks. */
    var clearedAt: Int? = null

    /** Already done when we got here - the entrance, for one. Nobody is paid for it. */
    var preCleared = false

    /** Its secrets were gone by then as well, so they are nobody's either. */
    var foundBefore = false

    /** Green checkmark: cleared and every secret found. */
    var allSecrets = false
        private set

    /** The room's counter as the action bar last showed it. Party-wide. */
    var secretsSeen = 0
        private set

    /** Every reading of that counter which said something new. Empty if nobody's counter was ever seen. */
    val secretsAt = ArrayList<RunRecord.Count>()

    /** Green, so every secret was found, however many that turns out to be once the room has a name. */
    fun green(at: Int) {
        allSecrets = true
        greenAt = at
        full(at)
    }

    private var greenAt: Int? = null

    private fun full(at: Int) {
        info?.let { counted(it.secrets, at) }
    }

    /** The counter stood at [found]. True if that is news. */
    fun counted(found: Int, at: Int): Boolean {
        if (found < secretsSeen || (found == secretsSeen && secretsAt.isNotEmpty())) return false
        secretsSeen = found
        secretsAt.add(RunRecord.Count(at, found))
        return true
    }

    /** Crypts, and which of them each player who stood here is credited with. */
    var crypts = 0.0
    val cryptsBy = HashMap<String, Double>()

    val kind get() = info?.type ?: type.name
    val label get() = info?.name ?: type.name.lowercase().replaceFirstChar(Char::uppercase)
    val secrets get() = if (allSecrets) maxOf(secretsSeen, info?.secrets ?: 0) else secretsSeen

    /** Where two rooms look alike to the database, the map tells a puzzle from an ordinary room. */
    fun identify(candidates: List<RoomInfo>) {
        if (info == null) info = candidates.singleOrNull() ?: candidates.firstOrNull { (it.type == "PUZZLE") == (type == RoomType.PUZZLE) }
        greenAt?.let(::full)
    }

    fun present(player: String, ticks: Int) {
        (if (cleared) after else before).merge(player, ticks, Int::plus)
    }

    fun toScore(): ClearScore.Room {
        val all = HashMap(before)
        after.forEach { (name, ticks) -> all.merge(name, ticks, Int::plus) }
        return ClearScore.Room(
            label = label,
            worth = RoomWeights.of(info?.name, kind, cells.size),
            cleared = cleared && !preCleared,
            clearTicks = before,
            allTicks = all,
            secrets = if (foundBefore || (preCleared && secretsSeen == 0)) 0 else secrets,
            maxSecrets = info?.secrets ?: 0,
            crypts = cryptsBy,
            blood = type == RoomType.BLOOD,
        )
    }
}

/**
 * The rooms of the current run, read off the dungeon map: their shape and checkmarks from its pixels,
 * their names from the blocks of whatever chunks Hypixel streams.
 *
 * [sample] runs five times a second. Everything else here is event-driven.
 */
object RoomTracker {
    /** Rooms sit on a fixed grid; their sample columns are in the even chunks of this range. */
    private val CHUNKS = -12..-2
    private const val MAP = 128
    private val SECRETS = Regex("""(\d+)/(\d+) Secrets""")

    /** Every cell of a room points at the same [TrackedRoom]; [list] holds each room once. */
    private val byCell = HashMap<Pos, TrackedRoom>()
    private val list = ArrayList<TrackedRoom>()

    /** Cell to database entry, and the cells already looked up without a match. */
    private val named = HashMap<Pos, List<RoomInfo>>()
    private val unknown = HashSet<Pos>()
    private val pendingChunks = ArrayDeque<Pos>()

    /** Ticks per player in cells the map still shows as unexplored. It trails the first visitor by up to a second. */
    private val early = HashMap<Pos, HashMap<String, Int>>()
    private var cryptsSeen = 0

    fun rooms(): List<TrackedRoom> = list

    fun reset() {
        DoorTracker.reset()
        byCell.clear()
        list.clear()
        named.clear()
        unknown.clear()
        pendingChunks.clear()
        early.clear()
        cryptsSeen = 0
    }

    // --- names -----------------------------------------------------------------------------------

    /** Called for every chunk, including those that arrive before the run is recognised. */
    fun onChunkLoad(chunkX: Int, chunkZ: Int) {
        if (chunkX and 1 != 0 || chunkZ and 1 != 0 || chunkX !in CHUNKS || chunkZ !in CHUNKS) return
        val cell = Pos(chunkX * 16 - 8, chunkZ * 16 - 8)
        if (cell !in named && cell !in unknown && cell !in pendingChunks) pendingChunks.add(cell)
    }

    /** Identifies at most one room per call, so a burst of chunks never lands on a single tick. */
    fun nameNext(level: Level) {
        val cell = pendingChunks.removeFirstOrNull() ?: return
        val column = RoomDatabase.columnAt(level, cell)
        val found = RoomDatabase.lookup(column.hashCode())
        if (found.isEmpty()) {
            unknown.add(cell)
            // All zeroes is an empty grid cell. Anything else is a room the database does not know.
            if (RunLog.enabled && column.any { it != '0' }) {
                RunLog.event("room_unknown", "cell" to "${cell.x},${cell.z}", "core" to column.hashCode())
            }
            return
        }
        named[cell] = found
        byCell[cell]?.identify(found)
    }

    // --- presence and checkmarks -----------------------------------------------------------------

    /** [ticks] is how much time this sample stands for. */
    fun sample(map: MapItemSavedData, members: List<Member>, ticks: Int) {
        for (member in members) {
            val cell = member.cell ?: continue
            val room = byCell[cell] ?: discover(map, cell)
            if (room == null) {
                early(cell, member.name, ticks)
                continue
            }
            room.present(member.name, ticks)
        }
        // Whoever looked into a room and left before the map showed it was there all the same.
        if (early.isNotEmpty()) for (cell in early.keys.toList()) if (cell !in byCell) discover(map, cell)
        layout(map)
        for (room in list) {
            if (!room.allSecrets) readCheckmark(map, room)
        }
    }

    /** The doors, and the rooms that are open without anybody having been seen in them: before a late join, say. */
    private fun layout(map: MapItemSavedData) {
        val entrance = DungeonSession.mapEntrance ?: return
        val physical = DungeonSession.physicalEntrance ?: return
        val size = DungeonSession.mapRoomSize
        DoorTracker.sample(entrance, size, DungeonSession.runTicks) { x, z -> DungeonMapReader.colorAt(map, x, z) }
        val step = size + DungeonGrid.MAP_GAP
        for (z in entrance.z % step..MAP - size step step) for (x in entrance.x % step..MAP - size step step) {
            if (RoomType.fromColor(DungeonMapReader.colorAt(map, x, z)) == null) continue
            val cell = DungeonGrid.mapToPhysicalRoom(entrance, size, physical, Pos(x, z))
            if (cell !in byCell) discover(map, cell)
        }
    }

    private fun readCheckmark(map: MapItemSavedData, room: TrackedRoom) {
        val mark = DungeonMapReader.checkmarkColor(map, room.mapSegments, DungeonSession.mapRoomSize, room.type.color)
        if (mark == DungeonMapReader.WHITE || mark == DungeonMapReader.GREEN) mark(room, mark == DungeonMapReader.GREEN)
    }

    internal fun mark(room: TrackedRoom, green: Boolean) {
        if (!room.cleared) {
            room.cleared = true
            room.clearedAt = DungeonSession.runTicks
            RunLog.event("cleared", "room" to room.label, "kind" to room.kind, "ticks" to RunLog.aliased(room.before))
        }
        if (green) room.green(DungeonSession.runTicks)
    }

    /** Registers the room at [cell], with all of its segments. */
    private fun discover(map: MapItemSavedData, cell: Pos): TrackedRoom? {
        val mapEntrance = DungeonSession.mapEntrance ?: return null
        val physicalEntrance = DungeonSession.physicalEntrance ?: return null
        val size = DungeonSession.mapRoomSize
        val corner = DungeonGrid.physicalToMap(mapEntrance, size, physicalEntrance, cell)
        val type = RoomType.fromColor(DungeonMapReader.colorAt(map, corner)) ?: return null
        // Still grey: shape and type are not known yet. The next sample tries again.
        if (type == RoomType.UNKNOWN) return null

        val segments = if (type == RoomType.ROOM) DungeonMapReader.roomSegments(map, corner, size, type.color) else setOf(corner)
        val cells = segments.mapTo(HashSet()) { DungeonGrid.mapToPhysicalRoom(mapEntrance, size, physicalEntrance, it) }
        val room = TrackedRoom(type, segments, cells)
        for (each in cells) named[each]?.let(room::identify)
        val mark = DungeonMapReader.checkmarkColor(map, segments, size, type.color)
        val done = mark == DungeonMapReader.WHITE || mark == DungeonMapReader.GREEN
        admit(room, done, mark == DungeonMapReader.GREEN)
        return room
    }

    /**
     * Takes a new room in, together with the time spent in it before the map showed it. A small room can
     * be cleared by then: if somebody was seen walking in, the clear is theirs.
     */
    internal fun admit(room: TrackedRoom, done: Boolean, green: Boolean) {
        for (cell in room.cells) early.remove(cell)?.forEach { (name, ticks) -> room.before.merge(name, ticks, Int::plus) }
        val claimed = room.before.isNotEmpty() && room.type != RoomType.ENTRANCE && room.type != RoomType.FAIRY
        if (done && !claimed) {
            room.preCleared = true
            room.cleared = true
            room.foundBefore = green
            if (green) room.green(DungeonSession.runTicks)
        }
        add(room)
        RunLog.event("room", "room" to room.label, "kind" to room.kind, "segments" to room.cells.size, "preCleared" to room.preCleared)
        if (done && claimed) mark(room, green)
    }

    internal fun early(cell: Pos, player: String, ticks: Int) {
        early.getOrPut(cell) { HashMap() }.merge(player, ticks, Int::plus)
    }

    internal fun add(room: TrackedRoom) {
        for (cell in room.cells) byCell[cell] = room
        list.add(room)
    }

    // --- secrets and crypts ----------------------------------------------------------------------

    /** `3/7 Secrets` in the action bar: the room the local player stands in. */
    fun onActionBar(text: String, cell: Pos) {
        if (!text.contains("Secrets")) return
        val (found, max) = parseSecrets(text) ?: return
        val room = byCell[cell] ?: return
        // The bar trails a room change by a moment. Its maximum says which room it is talking about.
        if (room.info?.secrets != max || found > max || !room.counted(found, DungeonSession.runTicks)) return
        RunLog.event("secret", "room" to room.label, "found" to found, "max" to max)
    }

    /** The mods' room lists disagree on a hyphen. */
    private fun plain(name: String) = name.replace('-', ' ')

    /** What another mod's map knows about rooms nobody here has stood in, by the room's name. */
    fun onSynced(counts: Map<String, Int>) {
        if (counts.isEmpty()) return
        val byName = counts.mapKeys { plain(it.key) }
        for (room in list) {
            val info = room.info ?: continue
            val found = byName[plain(info.name)] ?: continue
            // Its zero may as well mean that it does not know.
            if (found !in 1..info.secrets || !room.counted(found, DungeonSession.runTicks)) continue
            RunLog.event("secret", "room" to room.label, "found" to found, "max" to info.secrets, "from" to "NoammAddons")
        }
    }

    internal fun parseSecrets(text: String): Pair<Int, Int>? {
        val match = SECRETS.find(text.replace(FORMATTING, "")) ?: return null
        return (match.groupValues[1].toIntOrNull() ?: return null) to (match.groupValues[2].toIntOrNull() ?: return null)
    }

    private val FORMATTING = Regex("§.")

    /**
     * For a client that joins a run already going: what was broken before is nobody's.
     */
    fun skipCrypts(count: Int?) {
        cryptsSeen = count ?: 0
    }

    /**
     * The tab list's crypt count for the run. A rise is put in the rooms somebody is standing in that
     * still have crypts left, or failing that in any occupied room. Only the run's first five count.
     */
    fun onCrypts(count: Int?, members: List<Member>) {
        if (count == null || count == cryptsSeen) return
        val fresh = count.coerceAtMost(ClearScore.CRYPT_CAP) - cryptsSeen.coerceAtMost(ClearScore.CRYPT_CAP)
        cryptsSeen = count
        if (fresh <= 0) return
        val occupied = members.mapNotNull { byCell[it.cell] }.distinct()
        // A room without a name yet may well have some.
        val open = occupied.filter { it.info == null || it.info!!.crypts > it.crypts }.ifEmpty { occupied }
        for (room in open) {
            val each = fresh.toDouble() / open.size
            val here = members.filter { byCell[it.cell] === room }
            room.crypts += each
            for (member in here) room.cryptsBy.merge(member.name, each / here.size, Double::plus)
        }
        RunLog.event("crypt", "new" to fresh, "rooms" to open.joinToString { it.label })
    }
}

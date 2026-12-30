package sighteaddons

import kotlin.math.abs

/** A way between two rooms. It leads from [cell] to the cell east of it, or south of it if not [east]. */
data class Door(val cell: Pos, val east: Boolean, val kind: Kind, val openedAt: Int?) {
    enum class Kind { NORMAL, WITHER, BLOOD }

    val other get() = if (east) Pos(cell.x + DungeonGrid.ROOM_SIZE, cell.z) else Pos(cell.x, cell.z + DungeonGrid.ROOM_SIZE)

    fun openBy(tick: Float) = openedAt != null && openedAt <= tick

    companion object {
        /** From a cell's corner to its middle, where every door is. */
        private const val MIDDLE = 15.0

        /** How far off the middle a route may pass: half a door, and what a position off the map is wrong by. */
        private const val REACH = 7.0

        /**
         * The doors of a run from before they were recorded: wherever somebody walked from one room into the
         * next. One that nobody took is missing, and a wither door looks like any other.
         */
        fun walked(rooms: List<RunRecord.Room>, tracks: Collection<Track>): List<Door> {
            val at = rooms.flatMap { room -> room.cells.map { it to room } }.toMap()
            val found = LinkedHashMap<Pair<Pos, Boolean>, Door>()
            for (track in tracks) for (i in 0 until track.size - 1) {
                if (track.broken(i)) continue
                val from = DungeonGrid.physicalRoomPos(track.x(i), track.z(i))
                val to = DungeonGrid.physicalRoomPos(track.x(i + 1), track.z(i + 1))
                if (from == to) continue
                val a = at[from] ?: continue
                val b = at[to] ?: continue
                val east = from.z == to.z
                if (a === b || (!east && from.x != to.x) || abs(from.x - to.x) + abs(from.z - to.z) != DungeonGrid.ROOM_SIZE) continue
                val cell = if (from.x + from.z < to.x + to.z) from else to
                // Where between the two points the wall was crossed, and how far off the middle of it.
                val start = if (east) track.x(i) else track.z(i)
                val end = if (east) track.x(i + 1) else track.z(i + 1)
                val wall = (if (east) cell.x else cell.z) + DungeonGrid.ROOM_SIZE - 0.5
                val part = ((wall - start) / (end - start)).coerceIn(0.0, 1.0)
                val along = if (east) track.z(i) + (track.z(i + 1) - track.z(i)) * part else track.x(i) + (track.x(i + 1) - track.x(i)) * part
                if (abs(along - (if (east) cell.z else cell.x) - MIDDLE) > REACH) continue
                val kind = if (a.kind == "BLOOD" || b.kind == "BLOOD") Kind.BLOOD else Kind.NORMAL
                val tick = track.tick(i + 1)
                found.merge(cell to east, Door(cell, east, kind, tick)) { old, new -> if (old.openedAt!! <= tick) old else new }
            }
            // Blood has a single door, and it is the first that anybody came through.
            val blood = found.values.filter { it.kind == Kind.BLOOD }.minByOrNull { it.openedAt!! }
            return found.values.filter { it.kind != Kind.BLOOD || it === blood }
        }
    }
}

/**
 * The doors of the current run, off the dungeon map. Between two rooms the map has a gap of four pixels. Where
 * there is a door, the middle of that gap has a colour and the rest of it has none; within a room all of it has.
 * Black is a wither door, red the blood door, and grey one that leads to a room nobody has opened yet.
 */
object DoorTracker {
    private const val WITHER: Byte = 119
    private const val EMPTY: Byte = 0
    private const val MAP = 128

    /** From the middle of a gap to where a door has ended and a room has not. */
    private const val BESIDE = 4

    /** More rooms than fit across a map. */
    private const val ACROSS = 8

    private val kinds = arrayOfNulls<Door.Kind>(ACROSS * ACROSS * 2)
    private val opened = IntArray(kinds.size)
    private val grey = BooleanArray(ACROSS * ACROSS)

    fun reset() {
        kinds.fill(null)
        grey.fill(false)
    }

    /** Only looks at a few pixels per room, so it can be done with every sample. */
    fun sample(entrance: Pos, size: Int, at: Int, colour: (Int, Int) -> Byte) {
        val step = size + DungeonGrid.MAP_GAP
        val half = size / 2
        val gap = size + DungeonGrid.MAP_GAP / 2
        for (row in 0 until ACROSS) for (column in 0 until ACROSS) {
            val x = entrance.x % step + column * step
            val z = entrance.z % step + row * step
            if (x + size > MAP || z + size > MAP) continue
            val i = row * ACROSS + column
            grey[i] = colour(x, z) == RoomType.UNKNOWN.color
            if (x + step < MAP) door(i * 2, colour(x + gap, z + half), colour(x + gap, z + half - BESIDE), at)
            if (z + step < MAP) door(i * 2 + 1, colour(x + half, z + gap), colour(x + half - BESIDE, z + gap), at)
        }
    }

    private fun door(i: Int, middle: Byte, beside: Byte, at: Int) {
        if (middle == EMPTY || beside != EMPTY) return
        val before = kinds[i]
        // An opened wither door turns into an ordinary one on the map. It is still where the key went.
        val kind = when {
            middle == WITHER || before == Door.Kind.WITHER -> Door.Kind.WITHER
            middle == RoomType.BLOOD.color -> Door.Kind.BLOOD
            else -> before ?: Door.Kind.NORMAL
        }
        if (before == null) opened[i] = CLOSED
        val open = middle != WITHER && middle != RoomType.UNKNOWN.color
        if (kind != before || (open && opened[i] == CLOSED)) {
            RunLog.event("door", "column" to i / 2 % ACROSS, "row" to i / 2 / ACROSS, "east" to (i % 2 == 0), "colour" to middle.toInt(), "kind" to kind.name)
        }
        kinds[i] = kind
        if (open && opened[i] == CLOSED) opened[i] = at
    }

    private const val CLOSED = -1

    /** The blood door is red whether it is open or not. [bloodAt] is when it opened, as far as anybody knows. */
    fun doors(entrance: Pos, size: Int, physical: Pos, bloodAt: Int?): List<Door> = kinds.indices.mapNotNull { i ->
        val kind = kinds[i] ?: return@mapNotNull null
        Door(cell(i / 2, entrance, size, physical), i % 2 == 0, kind, if (kind == Door.Kind.BLOOD) bloodAt else opened[i].takeIf { it != CLOSED })
    }

    /** The rooms next to one that was open which nobody ever opened, as far as the map shows them. */
    fun unopened(entrance: Pos, size: Int, physical: Pos): List<Pos> = grey.indices.filter { grey[it] }.map { cell(it, entrance, size, physical) }

    private fun cell(i: Int, entrance: Pos, size: Int, physical: Pos): Pos {
        val step = size + DungeonGrid.MAP_GAP
        return DungeonGrid.mapToPhysicalRoom(entrance, size, physical, Pos(entrance.x % step + i % ACROSS * step, entrance.z % step + i / ACROSS * step))
    }
}

package sighteaddons.chat

import net.minecraft.network.chat.Component
import sighteaddons.ClearScore
import sighteaddons.Door
import sighteaddons.DungeonGrid
import sighteaddons.Pos
import sighteaddons.RunRecord
import sighteaddons.RunSummary
import sighteaddons.chat.ChatCard.Companion.DIM
import sighteaddons.chat.ChatCard.Companion.GROUND
import sighteaddons.chat.ChatCard.Companion.SOFT
import sighteaddons.chat.ChatCard.Companion.WHITE
import sighteaddons.chat.ChatLine.Icon
import java.util.Locale

/** The dungeon as a small map, each cell in the colour of whoever cleared it, and a line per player next to it. */
internal object ChatMap {
    /** Without the map itself. */
    private const val WIDTH = 232

    /** The longest names are 16 characters. In a narrow chat they are what gives way, down to [NAME_MIN]. */
    private const val NAME = 108
    private const val NAME_MIN = 48
    private const val MARGIN = 9

    /** A room that was never cleared, and one that nobody is paid for. */
    private const val OPEN = 0x353C47
    private const val NOBODY = 0x565E6B

    /** A room nobody ever opened. */
    private const val UNOPENED = 0x262C36
    private const val DOOR = 0x8C95A3

    /** Where the columns end. */
    private class Columns(val score: Int, val rooms: Int, val secrets: Int, val deaths: Int)

    /** Null if the chat has no room for it, or the run no rooms. */
    fun lines(card: ChatCard): List<Component>? {
        val run = card.run
        if (run.rooms.all { it.cells.isEmpty() }) return null
        val map = Grid(run)
        val give = (WIDTH + map.columns * ChatLine.CELL - card.width).coerceAtLeast(0)
        val name = NAME - give
        if (name < NAME_MIN) return null
        val left = map.columns * ChatLine.CELL + MARGIN
        val at = Columns(left + 24, left + 168 - give, left + 198 - give, left + 220 - give)
        val rows = run.clearers + listOfNotNull(run.camp)
        return List(maxOf(map.rows, rows.size + 1)) { i ->
            card.line {
                map.draw(this, i)
                if (i == 0) card.head(this, left, at) else rows.getOrNull(i - 1)?.let { card.row(this, it, name, at) }
            }
        }
    }

    private fun ChatCard.head(line: ChatLine, left: Int, at: Columns) = line.headline {
        to(left).floorAndTime(at.rooms - 14)
        right(at.rooms) { icon(Icon.ROOM, DIM) }
        right(at.secrets) { icon(Icon.CHEST, DIM) }
        if (anyDeaths) right(at.deaths) { icon(Icon.SKULL, DIM) }
    }

    /** The Mage did not clear: the camp's time and its grade stand where the others have rooms and secrets. */
    private fun ChatCard.row(line: ChatLine, row: ClearScore.Row, name: Int, at: Columns) = line.player(row) {
        val seconds = row.bloodSeconds
        right(at.score) { text(score(row), WHITE, bold = true) }
        gap(6).classIcon(row).gap(3)
        named(row, colour(row), if (row.campOnly) name - 12 else name)
        if (!row.campOnly) {
            right(at.rooms) { text("${row.rooms.size}", WHITE) }
            right(at.secrets) { text(secrets(row), WHITE) }
        } else if (seconds == null) {
            right(at.secrets + 2) { text("not done", DIM) }
        } else {
            right(at.rooms) { text(seconds(seconds), WHITE) }
            right(at.secrets + 2) { grade(row, seconds) }
        }
        if (row.deaths > 0) right(at.deaths) { text("${row.deaths}", RunSummary.RED) }
    }

    /** The run's rooms on the dungeon's grid, cut to the part that has any. */
    private class Grid(private val run: RunRecord) {
        private val at = run.rooms.flatMap { room -> room.cells.map { it to room } }.toMap()
        private val cells = at.keys + run.unopened
        private val west = cells.minOf { it.x }
        private val north = cells.minOf { it.z }
        private val doors = run.doors.associateBy { it.cell to it.east }
        private val owners = owners(run)
        private val hovers = HashMap<RunRecord.Room, Component>()
        val columns = (cells.maxOf { it.x } - west) / DungeonGrid.ROOM_SIZE + 1
        val rows = (cells.maxOf { it.z } - north) / DungeonGrid.ROOM_SIZE + 1

        fun draw(line: ChatLine, row: Int) {
            if (row >= rows) return
            for (column in 0 until columns) {
                val cell = Pos(west + column * DungeonGrid.ROOM_SIZE, north + row * DungeonGrid.ROOM_SIZE)
                val room = at[cell]
                if (room == null) {
                    line.cell(0, if (cell in cells) UNOPENED else GROUND)
                    doors(line, cell)
                    continue
                }
                fun joined(dx: Int, dz: Int) = at[Pos(cell.x + dx * DungeonGrid.ROOM_SIZE, cell.z + dz * DungeonGrid.ROOM_SIZE)] === room
                val east = joined(1, 0)
                val south = joined(0, 1)
                val sides = listOf(joined(-1, 0), east, joined(0, -1), south, east && south && joined(1, 1))
                val mask = sides.foldIndexed(0) { bit, all, open -> if (open) all or (1 shl bit) else all }
                val colour = owners[cell]?.let(RunSummary::classColour) ?: if (room.score.cleared || room.preCleared || room.score.worth <= 0.0) NOBODY else OPEN
                line.part(hovers.getOrPut(room) { hover(room) }, ChatCard.OPEN_MAP) { cell(mask, colour) }
                doors(line, cell)
            }
        }

        /** A shut one, which nobody went through, is as dark as the room behind it. */
        private fun doors(line: ChatLine, cell: Pos) {
            for (east in listOf(true, false)) {
                val door = doors[cell to east] ?: continue
                line.door(east, if (door.openedAt == null) OPEN else if (door.kind == Door.Kind.BLOOD) RunSummary.RED else DOOR)
            }
        }

        private fun hover(room: RunRecord.Room): Component {
            val out = RunSummary.plain(room.label, WHITE)
            room.clearedAt?.let { out.append(RunSummary.plain("  ${RunSummary.time(it)}", SOFT)) }
            for ((name, share) in run.shares(room).entries.sortedByDescending { it.value }) {
                // Somebody may have been in a room and gone before their class was known.
                val dungeonClass = run.players.firstOrNull { it.name == name }?.dungeonClass.orEmpty()
                out.append(RunSummary.plain("\n%.2f  ".format(Locale.ROOT, share * room.score.worth), WHITE))
                    .append(RunSummary.plain(name, RunSummary.classColour(dungeonClass)))
            }
            val found = room.secretsAt.lastOrNull()?.found ?: room.score.secrets.takeIf { it > 0 }
            if (room.score.maxSecrets > 0) out.append(RunSummary.plain("\n${found ?: "?"}/${room.score.maxSecrets} secrets", SOFT))
            return out
        }
    }

    /** The class each cell is coloured for. A room several people cleared is split between them by their shares. */
    fun owners(run: RunRecord): Map<Pos, String> {
        val classes = run.players.associate { it.name to it.dungeonClass }
        val camper = run.rows.firstOrNull { it.camper }?.name
        val out = HashMap<Pos, String>()
        for (room in run.rooms) {
            val shares = if (room.score.blood) camper?.let { mapOf(it to 1.0) }.orEmpty() else run.shares(room)
            if (shares.isEmpty()) continue
            val parts = shares.entries.sortedByDescending { it.value }
            val cells = room.cells.sortedWith(compareBy({ it.z }, { it.x }))
            cells.forEachIndexed { i, cell ->
                // Whoever the middle of the cell falls to, with the shares laid out along the room.
                val middle = (i + 0.5) / cells.size
                var sum = 0.0
                val owner = parts.firstOrNull { sum += it.value; middle <= sum } ?: parts.last()
                classes[owner.key]?.let { out[cell] = it }
            }
        }
        return out
    }
}

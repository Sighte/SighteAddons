package sighteaddons.ui

import org.blackaddons.blackskija.api.Skija
import org.blackaddons.blackskija.api.SkijaShape
import sighteaddons.ClearScore
import sighteaddons.Door
import sighteaddons.DungeonGrid
import sighteaddons.Pos
import sighteaddons.RunRecord
import sighteaddons.RunSummary
import sighteaddons.Track
import sighteaddons.ui.sk.Sk
import sighteaddons.ui.sk.Type
import java.util.Locale

/** The dungeon of one run, drawn as it was at a moment of it: rooms, routes, and where everybody stood. */
internal class RunMap(val run: RunRecord) {
    private val roomAt = run.rooms.flatMap { room -> room.cells.map { it to room } }.toMap()
    private val unopened = run.unopened.filter { it !in roomAt }
    private val cells = roomAt.keys + unopened
    private val west = cells.minOfOrNull { it.x } ?: 0
    private val north = cells.minOfOrNull { it.z } ?: 0
    private val columns = ((cells.maxOfOrNull { it.x } ?: 0) - west) / DungeonGrid.ROOM_SIZE + 1
    private val rows = ((cells.maxOfOrNull { it.z } ?: 0) - north) / DungeonGrid.ROOM_SIZE + 1

    /** Tab order, so a player keeps their lane whatever the scores say. */
    private val lanes = run.players.withIndex().associate { (i, player) -> player.name to i - (run.players.size - 1) / 2f }
    private val colours = run.players.associate { it.name to (0xFF000000.toInt() or RunSummary.classColour(it.dungeonClass)) }

    private var left = 0f
    private var top = 0f

    private var squareX = 0f
    private var squareY = 0f
    private var square = 0f

    /** Units per block. */
    private var scale = 1f
    private val pitch get() = scale * DungeonGrid.ROOM_SIZE

    /** The route of each player, up to the point of it that was [reached]. */
    private val shapes = HashMap<String, SkijaShape>()
    private val reached = HashMap<String, Int>()
    private var shapesFor = 0f
    private var chosen: String? = null

    fun colour(player: String) = colours[player] ?: Look.SOFT

    /** Centres the dungeon in a square of [size]. */
    fun layout(x: Float, y: Float, size: Float) {
        squareX = x
        squareY = y
        square = size
        val across = maxOf(columns, rows, SMALLEST)
        scale = size / (across * DungeonGrid.ROOM_SIZE)
        left = x + (size - columns * pitch) / 2
        top = y + (size - rows * pitch) / 2
    }

    fun roomAt(x: Float, y: Float): RunRecord.Room? {
        if (x < left || y < top) return null
        val cell = Pos(
            west + ((x - left) / pitch).toInt() * DungeonGrid.ROOM_SIZE,
            north + ((y - top) / pitch).toInt() * DungeonGrid.ROOM_SIZE,
        )
        return roomAt[cell]
    }

    /** Everything as of tick [at]. [player] is singled out; [focus] is the room pointed at. */
    fun draw(at: Float, player: ClearScore.Row?, focus: RunRecord.Room?) {
        chosen = player?.name
        for (cell in unopened) unopened(cell)
        // Stone slabs on a table: each one shows its edge below.
        for (room in run.rooms) plate(room, Look.mix(colour(room, at, player), BLACK, 0.5f), 0f, THICK)
        for (room in run.rooms) {
            if (room === focus) plate(room, Look.TEXT, -1.2f)
            plate(room, colour(room, at, player), 0f)
        }
        for (door in run.doors) door(door, at, player)
        Sk.clip(squareX, squareY, square, square)
        routes(at, player)
        Sk.unclip()
        for (room in run.rooms) {
            label(room, at, player)
            secrets(room, at, player)
        }
        for (other in run.players) if (player == null || player.name != other.name) dot(other, at, if (player == null) 1f else 0.35f)
        run.players.firstOrNull { it.name == player?.name }?.let { dot(it, at, 1f) }
    }

    /** Full once it was cleared, and only for the rooms the chosen player was in. */
    private fun colour(room: RunRecord.Room, at: Float, player: ClearScore.Row?): Int {
        var colour = Look.plate(room.kind)
        val done = room.clearedAt?.let { it <= at } ?: (room.score.cleared || room.preCleared || room.kind in OPEN)
        if (!done) colour = Look.mix(colour, Look.WELL, 0.6f)
        if (player != null && (room.score.allTicks[player.name] ?: 0) == 0) colour = Look.mix(colour, Look.WELL, 0.6f)
        return colour
    }

    /** One plate per room: its cells, and the seams between them closed. */
    private fun plate(room: RunRecord.Room, colour: Int, inset: Float, down: Float = 0f) {
        val edge = GAP + inset
        val side = pitch - edge * 2
        for (cell in room.cells) {
            val x = cellX(cell) + edge
            val y = cellY(cell) + edge + down
            Sk.fill(x, y, side, side, colour, 5f - inset)
            val east = Pos(cell.x + DungeonGrid.ROOM_SIZE, cell.z) in room.cells
            val south = Pos(cell.x, cell.z + DungeonGrid.ROOM_SIZE) in room.cells
            if (east) Sk.fill(x + side / 2, y, pitch, side, colour)
            if (south) Sk.fill(x, y + side / 2, side, pitch, colour)
            if (east && south && Pos(cell.x + DungeonGrid.ROOM_SIZE, cell.z + DungeonGrid.ROOM_SIZE) in room.cells) {
                Sk.fill(x + side / 2, y + side / 2, pitch, pitch, colour)
            }
        }
    }

    /** A room nobody ever opened: the map shows that there is one, and not what it is. */
    private fun unopened(cell: Pos) {
        val side = pitch - GAP * 2
        val x = cellX(cell) + GAP
        val y = cellY(cell) + GAP
        Sk.fill(x, y, side, side, CLOSED, 5f)
        Look.textCentre("?", x + side / 2, y, side, 16f, Look.FAINT, Type.CONDENSED)
    }

    /**
     * A bridge between two rooms, in the colour of the more particular one. Wither doors have black posts and
     * the blood door red ones, and both are shut until they were opened.
     */
    private fun door(door: Door, at: Float, player: ClearScore.Row?) {
        val a = roomAt[door.cell]
        val b = roomAt[door.other]
        if (a == null && b == null) return
        val x = if (door.east) cellX(door.cell) + pitch else cellX(door.cell) + pitch / 2
        val y = if (door.east) cellY(door.cell) + pitch / 2 else cellY(door.cell) + pitch
        fun part(along: Float, across: Float, thick: Float, colour: Int, radius: Float = 0f) =
            if (door.east) Sk.fill(x - along, y + across, along * 2, thick, colour, radius) else Sk.fill(x + across, y - along, thick, along * 2, colour, radius)

        val open = door.openBy(at)
        val post = when (door.kind) {
            Door.Kind.NORMAL -> null
            Door.Kind.WITHER -> WITHER
            Door.Kind.BLOOD -> Look.BLOOD
        }
        val rooms = listOfNotNull(a, b)
        val towards = rooms.firstOrNull { it.kind !in PLAIN } ?: rooms.first()
        part(GAP + 0.5f, -DOOR / 2, DOOR, if (open && rooms.size == 2) colour(towards, at, player) else CLOSED)
        if (post == null) return
        if (!open) {
            part(GAP, -DOOR / 2 - POST, DOOR + POST * 2, EDGE, 1.5f)
            part(GAP - 0.8f, -DOOR / 2 - POST + 0.8f, DOOR + POST * 2 - 1.6f, post, 1f)
            return
        }
        for (side in listOf(-DOOR / 2 - POST, DOOR / 2)) {
            part(GAP, side, POST, EDGE, 1f)
            part(GAP - 0.8f, side + 0.8f, POST - 1.6f, post)
        }
    }

    /** The name, and what the room was worth: to the chosen player, or to everybody as parts of a line. */
    private fun label(room: RunRecord.Room, at: Float, player: ClearScore.Row?) {
        val cell = anchor(room)
        val wide = Pos(cell.x + DungeonGrid.ROOM_SIZE, cell.z) in room.cells
        val x = cellX(cell) + GAP + 4.5f
        val space = pitch * (if (wide) 2 else 1) - GAP * 2 - 9f
        var y = cellY(cell) + GAP + 3f
        val time = player?.let { room.score.allTicks[it.name] } ?: 0
        val involved = player == null || time > 0
        val done = room.clearedAt?.let { it <= at } ?: true
        val lines = wrap(room.label, space)
        val points = player?.takeIf { done }?.let { run.points(room, it.name) }?.let { "%.2f".format(Locale.ROOT, it) }
        val spent = if (player != null && done && time > 0) RunSummary.time(time) else null
        val pointsW = points?.let { Sk.width(it, 12f, Type.CONDENSED) + 4f } ?: 0f

        // The routes run underneath; the room's own colour behind the words keeps them readable.
        val textW = maxOf(lines.maxOf { Sk.width(it, 8.5f, Type.CONDENSED) }, spent?.let { pointsW + Sk.width(it, 8.5f, Type.CONDENSED) } ?: 0f)
        val textH = lines.size * 9f + if (points != null) 13f else if (spent != null) 9f else 0f
        Sk.fill(x - 3f, y - 1f, textW + 6f, textH + 3f, Look.alpha(colour(room, at, player), 0.88f), 3f)

        for (line in lines) {
            Sk.text(line, x, y, 8.5f, if (involved) Look.TEXT else Look.FAINT, Type.CONDENSED)
            y += 9f
        }
        if (points != null) Sk.text(points, x, y - 0.5f, 12f, colour(player.name), Type.CONDENSED)
        if (spent != null) Sk.text(spent, x + pointsW, y + if (points == null) 0f else 2.5f, 8.5f, Look.SOFT, Type.CONDENSED)
        val shares = run.shares(room)
        if (player != null || !done || shares.isEmpty()) return
        var from = x
        val width = pitch - GAP * 2 - 9f
        Sk.fill(x - 1f, y + 1f, width + 1.2f, 5f, colour(room, at, null), 1f)
        for (each in run.players) {
            val part = (shares[each.name] ?: continue).toFloat() * width
            Sk.fill(from, y + 2f, part - 0.8f, 3f, colour(each.name))
            from += part
        }
    }

    /**
     * The room's counter as it stood at that moment, in its last cell: bright while somebody is in there, gold
     * for a moment after each find. `?` is a room whose counter nobody had seen yet.
     */
    private fun secrets(room: RunRecord.Room, at: Float, player: ClearScore.Row?) {
        val max = room.score.maxSecrets
        if (max == 0) return
        val here = run.players.any { (player == null || it.name == player.name) && inside(room, it.name, at) }
        val seen = room.secretsBy(at.toInt())
        // Older runs only know how it ended.
        val found = seen?.found ?: room.score.secrets.takeIf { room.secretsAt.isEmpty() && it > 0 && at >= run.clearTicks }
        if (found == null && !here && room.clearedAt?.let { it <= at } != true) return
        val fresh = seen != null && seen.found > 0 && at - seen.at < FLASH
        val text = "${found ?: "?"}/$max"
        val size = if (here) 11f else 9f
        val cell = room.cells.maxWith(compareBy({ it.z }, { it.x }))
        val right = cellX(cell) + pitch - GAP - 4f
        val bottom = cellY(cell) + pitch - GAP - 3f
        val w = Sk.width(text, size, Type.CONDENSED)
        Sk.fill(right - w - 3f, bottom - size - 1f, w + 5f, size + 2.5f, Look.alpha(if (here) Look.WELL else colour(room, at, player), 0.8f), 3f)
        Sk.text(text, right - w, bottom - size, size, if (fresh || found == max) Look.TORCH else if (here) Look.TEXT else Look.SOFT, Type.CONDENSED)
    }

    private fun inside(room: RunRecord.Room, player: String, at: Float): Boolean {
        val (x, z) = run.tracks[player]?.at(at) ?: return false
        val cell = DungeonGrid.physicalRoomPos(x.toDouble(), z.toDouble())
        return cell in room.cells
    }

    private val wrapped = HashMap<Pair<String, Float>, List<String>>()

    /** Two lines at most; most names are two words. */
    private fun wrap(name: String, space: Float): List<String> = wrapped.getOrPut(name to space) {
        if (Sk.width(name, 8.5f, Type.CONDENSED) <= space || ' ' !in name) return@getOrPut listOf(Sk.fit(name, space, 8.5f, Type.CONDENSED))
        val words = name.split(' ')
        val first = (words.size - 1 downTo 1).firstOrNull { Sk.width(words.take(it).joinToString(" "), 8.5f, Type.CONDENSED) <= space } ?: 1
        listOf(words.take(first), words.drop(first)).map { Sk.fit(it.joinToString(" "), space, 8.5f, Type.CONDENSED) }
    }

    // --- routes ----------------------------------------------------------------------------------

    private fun routes(at: Float, player: ClearScore.Row?) {
        if (shapesFor != scale) release()
        shapesFor = scale
        Sk.push()
        Skija.translate(left, top)
        // The chosen player's route goes on top of the others'.
        for ((name, track) in run.tracks) if (name != player?.name) route(name, track, at, player != null)
        player?.let { run.tracks[it.name]?.let { track -> route(it.name, track, at, false) } }
        Sk.pop()
    }

    private fun route(name: String, track: Track, at: Float, aside: Boolean) {
        val last = track.indexAt(at.toInt())
        if (last < 0) return
        val lane = (lanes[name] ?: 0f) * LANE
        if (reached[name] != last) {
            shapes.remove(name)?.let(Skija::deleteShape)
            shapes[name] = shape(track, last, lane)
            reached[name] = last
        }
        val width = if (aside) 1f else if (name == chosen) 1.8f else 1.3f
        val colour = Sk.color(Look.alpha(colour(name), if (aside) 0.12f else if (name == chosen) 1f else 0.9f))
        // A dark edge keeps a route apart from the slab and from the ones it crosses.
        if (!aside) Skija.strokeShape(shapes.getValue(name), width + 1.6f, Sk.color(Look.alpha(Look.WELL, 0.55f)))
        Skija.strokeShape(shapes.getValue(name), width, colour)
        // The step being taken, which would otherwise mean a new path every frame of a replay.
        val (x, z) = track.at(at) ?: return
        if (last < track.size - 1) {
            Skija.line(((track.x(last) - west) * scale).toFloat() + lane, ((track.z(last) - north) * scale).toFloat() + lane, (x - west) * scale + lane, (z - north) * scale + lane, width, colour)
        }
    }

    /** Relative to the map's corner. Corners are cut through the midpoints, which hides the sampling. */
    private fun shape(track: Track, last: Int, lane: Float): SkijaShape = Skija.shape {
        fun x(i: Int) = ((track.x(i) - west) * scale).toFloat() + lane
        fun y(i: Int) = ((track.z(i) - north) * scale).toFloat() + lane
        var drawing = false
        for (i in 0..last) {
            if (!drawing) moveTo(x(i), y(i))
            drawing = true
            if (i == last) {
                lineTo(x(i), y(i))
            } else if (track.broken(i)) {
                lineTo(x(i), y(i))
                drawing = false
            } else {
                quadTo(x(i), y(i), (x(i) + x(i + 1)) / 2, (y(i) + y(i + 1)) / 2)
            }
        }
    }

    private fun dot(player: ClearScore.Player, at: Float, strength: Float) {
        val track = run.tracks[player.name] ?: return
        val i = track.indexAt(at.toInt())
        if (i < 0) return
        val (px, pz) = track.at(at) ?: (track.x(i).toFloat() to track.z(i).toFloat())
        val lane = (lanes[player.name] ?: 0f) * LANE
        val x = left + (px - west) * scale + lane
        val y = top + (pz - north) * scale + lane
        Skija.circle(x, y, 5.4f, Sk.color(Look.alpha(Look.WELL, strength)))
        Skija.circle(x, y, 4.2f, Sk.color(Look.alpha(colour(player.name), strength)))
        Look.textCentre(player.dungeonClass.take(1), x, y - 4.2f, 8.4f, 6.5f, Look.alpha(Look.WELL, strength), Type.CONDENSED)
    }

    /** Native paths are not collected; the screen calls this when it is done with the map. */
    fun release() {
        shapes.values.forEach(Skija::deleteShape)
        shapes.clear()
        reached.clear()
    }

    private fun cellX(cell: Pos) = left + (cell.x - west) * scale
    private fun cellY(cell: Pos) = top + (cell.z - north) * scale

    private fun anchor(room: RunRecord.Room): Pos = room.cells.minWith(compareBy({ it.z }, { it.x }))

    private companion object {
        const val GAP = 4f

        /** How wide a door is, and the posts next to it. */
        const val DOOR = 15f
        const val POST = 3.6f
        const val WITHER = 0xFF080706.toInt()
        const val BLACK = 0xFF000000.toInt()

        /** How much of a slab's edge is to be seen. */
        const val THICK = 2f
        const val EDGE = Look.FAINT
        val CLOSED = Look.mix(Look.LINE, Look.WELL, 0.55f)

        /** Rooms whose colour says nothing about what is behind a door. */
        val PLAIN = setOf("NORMAL", "ROOM", "ENTRANCE")

        /** Ticks a new secret stands out for. */
        const val FLASH = 40

        /** Players walk the same corridors; a hair of offset keeps five routes apart. */
        const val LANE = 1.1f

        /** Small floors are not blown up beyond this many rooms across. */
        const val SMALLEST = 4

        /** Never cleared because there is nothing to clear. */
        val OPEN = setOf("ENTRANCE", "FAIRY")
    }
}

/** A run's dungeon at the size of a stamp: every room in the colour of whoever got most of it. */
internal class RunStamp(run: RunRecord) {
    private class Tile(val column: Int, val row: Int, val east: Boolean, val south: Boolean, val colour: Int)

    private val tiles: List<Tile>
    private val across: Int
    private val columns: Int
    private val rows: Int

    init {
        val cells = run.rooms.flatMap { it.cells }
        val west = cells.minOfOrNull { it.x } ?: 0
        val north = cells.minOfOrNull { it.z } ?: 0
        columns = ((cells.maxOfOrNull { it.x } ?: 0) - west) / DungeonGrid.ROOM_SIZE + 1
        rows = ((cells.maxOfOrNull { it.z } ?: 0) - north) / DungeonGrid.ROOM_SIZE + 1
        across = maxOf(columns, rows)
        val classes = run.players.associate { it.name to it.dungeonClass }
        tiles = run.rooms.flatMap { room ->
            val who = if (room.score.blood) run.rows.firstOrNull { it.camper }?.name else run.shares(room).maxByOrNull { it.value }?.key
            val colour = who?.let { 0xFF000000.toInt() or RunSummary.classColour(classes[it].orEmpty()) } ?: Look.LINE
            room.cells.map { cell ->
                Tile(
                    (cell.x - west) / DungeonGrid.ROOM_SIZE, (cell.z - north) / DungeonGrid.ROOM_SIZE,
                    Pos(cell.x + DungeonGrid.ROOM_SIZE, cell.z) in room.cells, Pos(cell.x, cell.z + DungeonGrid.ROOM_SIZE) in room.cells, colour,
                )
            }
        }
    }

    fun draw(x: Float, y: Float, size: Float) {
        val pitch = size / across
        val side = pitch - 1f
        val left = x + (size - columns * pitch) / 2
        val top = y + (size - rows * pitch) / 2
        for (tile in tiles) {
            Sk.fill(left + tile.column * pitch, top + tile.row * pitch, if (tile.east) pitch else side, if (tile.south) pitch else side, tile.colour)
        }
    }
}

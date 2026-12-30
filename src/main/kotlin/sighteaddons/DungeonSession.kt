package sighteaddons

import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.level.saveddata.maps.MapItemSavedData
import net.minecraft.world.scores.DisplaySlot

/**
 * Which floor this is, how long the run has been going, and the two anchors that tie the dungeon map to
 * the world: the entrance room's corner on the map, and Mort, who always stands in that room.
 *
 * A dungeon is its own server on Hypixel, so everything here lasts from one join to the next.
 */
object DungeonSession {
    /** `⏣ The Catacombs (F7)`; also `(M7)` and `(E)`. */
    private val FLOOR = Regex("""The Catacombs \((\w+)\)""")

    var floor: String? = null
        private set
    var physicalEntrance: Pos? = null
        private set
    var mapEntrance: Pos? = null
        private set
    var mapRoomSize = 0
        private set

    /** Client ticks since calibration. */
    var runTicks = 0
        private set

    /** This client came in when the run was already going, so part of it is missing. */
    var late = false

    val calibrated get() = physicalEntrance != null && mapEntrance != null && mapRoomSize > 0

    fun tickClock() {
        runTicks++
    }

    fun reset() {
        floor = null
        physicalEntrance = null
        mapEntrance = null
        mapRoomSize = 0
        runTicks = 0
        late = false
    }

    /** Reads the sidebar for a floor. Called once a second, and never again once one was found. */
    fun findFloor(client: Minecraft): Boolean {
        val scoreboard = client.level?.scoreboard ?: return false
        val objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR) ?: return false
        return findFloor(
            scoreboard.listPlayerScores(objective).asSequence().mapNotNull { entry ->
                val team = scoreboard.getPlayersTeam(entry.owner()) ?: return@mapNotNull null
                // Hypixel puts formatting codes inside the parentheses.
                ChatFormatting.stripFormatting(team.playerPrefix.string + team.playerSuffix.string)
            },
        )
    }

    internal fun findFloor(lines: Sequence<String>): Boolean {
        floor = lines.firstNotNullOfOrNull { FLOOR.find(it)?.groupValues?.get(1) } ?: return false
        return true
    }

    /** Finds whatever anchor is still missing. True once both are known. */
    fun calibrate(client: Minecraft, map: MapItemSavedData): Boolean {
        if (calibrated) return true
        if (physicalEntrance == null) physicalEntrance = mort(client)
        if (mapEntrance == null) DungeonMapReader.calibrate(map)?.let { (corner, size) ->
            mapEntrance = corner
            mapRoomSize = size
        }
        return calibrated
    }

    private fun mort(client: Minecraft): Pos? {
        val level = client.level ?: return null
        for (entity in level.entitiesForRendering()) {
            if (entity is ArmorStand && entity.customName?.string?.contains("Mort") == true) {
                return DungeonGrid.physicalRoomPos(entity.x, entity.z)
            }
        }
        return null
    }

    /** The boss area is a fixed region per floor. Thresholds from Odin. */
    internal fun atBoss(floor: String?, x: Double, z: Double): Boolean = when (floor?.lastOrNull()) {
        '1' -> x > -71 && z > -39
        '2', '3', '4' -> x > -39 && z > -39
        '5', '6' -> x > -39 && z > -7
        '7' -> x > -7 && z > -7
        else -> false
    }

    fun atBoss(client: Minecraft): Boolean = client.player?.let { atBoss(floor, it.x, it.z) } == true
}

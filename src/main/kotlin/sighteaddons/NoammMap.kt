package sighteaddons

import net.fabricmc.loader.api.FabricLoader

/**
 * The secret counter of each room as NoammAddons' map has it, read out of the running mod.
 *
 * Hypixel shows a room's counter only to those who stand in it. NoammAddons passes it on between its own
 * users, so in a party with more than one of them its map knows rooms the local player never saw. This only
 * looks: nothing is sent, and a version that is built differently is simply not read.
 */
internal object NoammMap {
    private const val SCANNER = "com.github.noamm9.utils.dungeons.map.handlers.DungeonScanner"

    private var scanner: Any? = null
    private var looked = false

    fun roomSecrets(): Map<String, Int> {
        if (!looked) {
            looked = true
            if (FabricLoader.getInstance().isModLoaded("noammaddons")) {
                scanner = runCatching { Class.forName(SCANNER).getField("INSTANCE").get(null) }.getOrNull()
                if (scanner == null) RunLog.event("noamm_map", "readable" to false)
            }
        }
        return read(scanner ?: return emptyMap()) ?: emptyMap<String, Int>().also { scanner = null }
    }

    /** Null if [scanner] is not built the way it was. */
    internal fun read(scanner: Any): Map<String, Int>? = try {
        val rooms = scanner.javaClass.getMethod("getUniqueRooms").invoke(scanner) as Map<*, *>
        rooms.entries.associate { (name, room) -> name as String to room!!.javaClass.getMethod("getFoundSecrets").invoke(room) as Int }
    } catch (_: ConcurrentModificationException) {
        emptyMap()
    } catch (e: ReflectiveOperationException) {
        gone(e)
    } catch (e: ClassCastException) {
        gone(e)
    } catch (e: NullPointerException) {
        gone(e)
    }

    private fun gone(e: Exception): Map<String, Int>? {
        RunLog.event("noamm_map", "readable" to false, "error" to e.javaClass.simpleName)
        return null
    }
}

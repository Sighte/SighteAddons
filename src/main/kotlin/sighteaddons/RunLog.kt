package sighteaddons

import com.google.gson.JsonNull
import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * The debug file: one JSON-lines file per run in `config/sighteaddons/debug/`, off by default.
 *
 * It stays on this machine. There is no upload; a file is shared by handing it to somebody.
 *
 * Events collect in memory and the file is written once, off the client thread, when the run is over.
 * Players appear as `P1`..`P5` and never by name, so a file can be posted without asking the party.
 */
object RunLog {
    val DIR: Path = Config.DIR.resolve("debug")
    private const val MAX_EVENTS = 20_000
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")

    private val lines = ArrayList<String>()
    private val aliases = LinkedHashMap<String, String>()
    private var startedAt: LocalDateTime? = null

    val enabled get() = Config.debugFile

    /** `P1`, `P2`, ... in the order players are first mentioned. */
    fun alias(player: String): String = aliases.getOrPut(player) { "P${aliases.size + 1}" }

    fun aliased(byPlayer: Map<String, *>): String = byPlayer.entries.joinToString { "${alias(it.key)}=${it.value}" }

    fun event(type: String, vararg fields: Pair<String, Any?>) {
        if (!enabled || lines.size >= MAX_EVENTS) return
        if (startedAt == null) startedAt = LocalDateTime.now()
        lines.add(line(type, DungeonSession.runTicks, fields))
    }

    internal fun line(type: String, ticks: Int, fields: Array<out Pair<String, Any?>>): String {
        val obj = JsonObject()
        obj.addProperty("t", ticks)
        obj.addProperty("e", type)
        for ((key, value) in fields) when (value) {
            null -> obj.add(key, JsonNull.INSTANCE)
            is Number -> obj.addProperty(key, value)
            is Boolean -> obj.addProperty(key, value)
            else -> obj.addProperty(key, value.toString())
        }
        return obj.toString()
    }

    /** Writes the run and starts over. A run that was never calibrated leaves no file behind. */
    fun finish(floor: String?, keep: Boolean, wait: Boolean = false) {
        val body = if (keep && lines.isNotEmpty()) lines.joinToString("\n", postfix = "\n") else null
        val name = "run-${(startedAt ?: LocalDateTime.now()).format(STAMP)}-${floor ?: "unknown"}.jsonl"
        lines.clear()
        aliases.clear()
        startedAt = null
        if (body == null) return
        val writer = Thread({
            try {
                Files.createDirectories(DIR)
                Files.writeString(DIR.resolve(name), body)
                SighteAddons.LOGGER.info("Debug file written: {}", DIR.resolve(name))
            } catch (e: Exception) {
                SighteAddons.LOGGER.error("Could not write the debug file {}", name, e)
            }
        }, "sighteaddons-debug")
        writer.start()
        if (wait) writer.join(2_000)
    }
}

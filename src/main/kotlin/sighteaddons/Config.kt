package sighteaddons

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.fabricmc.loader.api.FabricLoader
import sighteaddons.chat.ChatStyle
import java.nio.file.Files
import java.nio.file.Path

/**
 * Every switch there is. Written the moment one changes.
 *
 * Lives in `settings.json`. The `config.json` of 1.x is never read, changed or deleted: it also holds
 * that version's split records, and those are the player's.
 */
object Config {
    val DIR: Path = FabricLoader.getInstance().configDir.resolve(SighteAddons.ID)
    private val FILE = DIR.resolve("settings.json")

    /** Print the clear-score summary when a run ends. */
    var summary = true

    /** What that summary looks like. */
    internal var chatStyle = ChatStyle.MAP

    /** Read per-player secret counts that other installed mods print into the chat. */
    var otherMods = true

    /** Send the run to party chat in a few lines when it ends. */
    var partyNote = false

    /** Write one log file per run, for sharing by hand. Never uploaded. */
    var debugFile = false

    /** How many times faster than it happened a run is played again: one of [REPLAY_SPEEDS]. */
    var replaySpeed = 10

    /** Drop movement from the settings screen. */
    var reduceMotion = false

    /** From real time to a whole clear in about fifteen seconds. */
    val REPLAY_SPEEDS = listOf(1, 2, 5, 10, 20)

    fun load() {
        if (!Files.exists(FILE)) return
        try {
            val obj = JsonParser.parseString(Files.readString(FILE)).asJsonObject
            fun bool(key: String, fallback: Boolean) =
                obj[key]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: fallback
            summary = bool("summary", summary)
            chatStyle = ChatStyle.of(obj["chatStyle"]?.takeIf { it.isJsonPrimitive }?.asString)
            otherMods = bool("otherMods", otherMods)
            partyNote = bool("partyNote", partyNote)
            debugFile = bool("debugFile", debugFile)
            replaySpeed = obj["replaySpeed"]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt?.takeIf { it in REPLAY_SPEEDS } ?: replaySpeed
            reduceMotion = bool("reduceMotion", reduceMotion)
        } catch (e: Exception) {
            SighteAddons.LOGGER.error("Could not read {}, keeping the defaults", FILE, e)
        }
    }

    fun save() {
        val obj = JsonObject()
        obj.addProperty("summary", summary)
        obj.addProperty("chatStyle", chatStyle.name)
        obj.addProperty("otherMods", otherMods)
        obj.addProperty("partyNote", partyNote)
        obj.addProperty("debugFile", debugFile)
        obj.addProperty("replaySpeed", replaySpeed)
        obj.addProperty("reduceMotion", reduceMotion)
        try {
            Files.createDirectories(DIR)
            Files.writeString(FILE, obj.toString())
        } catch (e: Exception) {
            SighteAddons.LOGGER.error("Could not write {}", FILE, e)
        }
    }
}

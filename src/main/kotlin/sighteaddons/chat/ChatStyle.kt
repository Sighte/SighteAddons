package sighteaddons.chat

import net.minecraft.network.chat.Component
import sighteaddons.RunRecord
import sighteaddons.RunSummary

/** The designs of the end-of-run summary. The one in use is a setting. */
internal enum class ChatStyle(val label: String, val caption: String, private val design: (ChatCard) -> List<Component>?) {
    MAP("Map", "The dungeon as a small map in the colours of who cleared it. Point at a room for more", ChatMap::lines),
    TABLE("Table", "The scores as a ladder of colours, with a bar for each", ChatDesigns::table),
    TILES("Tiles", "A tile per player with a big score", ChatDesigns::tiles),
    BAR("Team bar", "The party as one bar, shared out by score. Only four lines", ChatDesigns::bar),
    BEST("Best first", "The best clearer up front, everybody else below", ChatDesigns::best),
    TEXT("Text", "Plain text, for resource packs and chats that the others do not go with", { RunSummary.lines(it.run) });

    /** [run] in this design, or as text where a chat [width] wide has no room for it. */
    fun lines(run: RunRecord, width: Int, measure: (Component) -> Float): List<Component> =
        design(ChatCard(run, width, measure)) ?: RunSummary.lines(run)

    companion object {
        /** The design saved as [name], or the map for one this version does not know. */
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: MAP
    }
}

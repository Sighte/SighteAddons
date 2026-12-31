package sighteaddons.chat

import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FontDescription
import sighteaddons.BloodCamp
import sighteaddons.ClearScore
import sighteaddons.RunRecord
import sighteaddons.RunSummary
import sighteaddons.chat.ChatLine.Icon
import sighteaddons.chat.ChatLine.Shape
import java.util.Locale

/** A run to be printed into a chat [width] wide, and the parts that the designs share. */
internal class ChatCard(val run: RunRecord, val width: Int, private val measure: (Component) -> Float) {
    val best = run.best.coerceAtLeast(0.1)
    val anyDeaths = run.rows.any { it.deaths > 0 }

    fun line(content: ChatLine.() -> Unit): Component = ChatLine(measure).apply(content).out

    fun colour(row: ClearScore.Row) = RunSummary.classColour(row.dungeonClass)

    fun score(row: ClearScore.Row) = RunSummary.score(row.score)

    fun secrets(row: ClearScore.Row) = RunSummary.count(row)

    fun seconds(value: Double) = "%.1fs".format(Locale.ROOT, value)

    /** The headline of every design. It opens the map. */
    fun ChatLine.headline(content: ChatLine.() -> Unit) = part(RunSummary.plain(RunSummary.times(run) + "Click for the map", SOFT), OPEN_MAP, content)

    /** [end] is where the next thing in the line starts. The map's score gives way to it. */
    fun ChatLine.floorAndTime(end: Int) {
        text(run.floor, WHITE, bold = true).gap(5)
        clock((end - x).toInt())()
        if (run.late) gap(6).text("joined late", DIM)
        mapScore((end - x - 9).toInt())?.let { gap(9).it() }
    }

    /**
     * How long the clear took, or the whole run where that is unknown. The word `clear` is left out if the
     * map's score would not fit into [room] behind it: the colour says the same.
     */
    fun ChatLine.clock(room: Int, font: FontDescription? = null): ChatLine.() -> Unit {
        val time = run.clearTime ?: return { text(RunSummary.time(run.ticks), SOFT, font) }
        val short: ChatLine.() -> Unit = { text(RunSummary.time(time), GOLD, font) }
        val long: ChatLine.() -> Unit = { text("clear ", SOFT, font).short() }
        fun fits(clock: ChatLine.() -> Unit) = mapScore((room - width(clock) - 9).toInt(), font) != null
        return if (fits(long) || !fits(short)) long else short
    }

    /** `Map: Hard 17.0`, without the `Map:` where that is too wide for [room]. Null if even that is, or there is none. */
    fun ChatLine.mapScore(room: Int, font: FontDescription? = null): (ChatLine.() -> Unit)? {
        val map = run.mapScore ?: return null
        val short: ChatLine.() -> Unit = { text(map.grade.label, map.grade.colour, font).text(" ${map.figures}", WHITE, font) }
        val long: ChatLine.() -> Unit = { text("Map: ", DIM, font).short() }
        return listOf(long, short).firstOrNull { width(it) <= room }
    }

    private val totals: ChatLine.() -> Unit = {
        text((if (run.roomsCleared == 1) "1 room" else "${run.roomsCleared} rooms") + (run.floorSecrets?.let { ", $it secrets" } ?: ""), SOFT)
    }

    /** The floor and the time on the left, and the party's totals up to [end]. */
    fun ChatLine.ends(end: Int) {
        floorAndTime(end - Math.ceil(width(totals).toDouble()).toInt() - 6)
        right(end, totals)
    }

    /** A player's part of a line: pointing at it shows what the score is made of. */
    fun ChatLine.player(row: ClearScore.Row, content: ChatLine.() -> Unit) = part(RunSummary.hover(row), null, content)

    fun ChatLine.classIcon(row: ClearScore.Row) = icon(
        if (row.campOnly) Icon.DROP else when (row.dungeonClass.lowercase()) {
            "berserk" -> Icon.SWORD
            "archer" -> Icon.BOW
            "healer" -> Icon.HEART
            "mage" -> Icon.WAND
            else -> Icon.SHIELD
        },
        if (row.campOnly) RunSummary.RED else colour(row),
    )

    /** What follows a name: the crown of the best clearer, and a drop for one who camped besides clearing. */
    fun marks(row: ClearScore.Row) = listOfNotNull(
        (Icon.CROWN to GOLD).takeIf { row === run.clearers.firstOrNull() },
        (Icon.DROP to RunSummary.RED).takeIf { row.camper && !row.campOnly },
    )

    /** The name with its [marks], [room] wide at most. */
    fun ChatLine.named(row: ClearScore.Row, rgb: Int, room: Int, font: FontDescription? = null) {
        val marks = marks(row)
        name(row.name, rgb, room - marks.size * MARK, font)
        for ((icon, tint) in marks) to(Math.ceil(x.toDouble()).toInt() + 3).icon(icon, tint)
    }

    /** The camp's grade. Past a minute it is the way to the kick, except for one's own. */
    fun ChatLine.grade(row: ClearScore.Row, seconds: Double) {
        val grade = BloodCamp.grade(seconds)
        val chip: ChatLine.() -> Unit = { chip(grade, RunSummary.gradeColour(grade)) }
        if (grade != BloodCamp.KICK || row.name == run.self) return chip()
        // Only puts the command into the chat box. Sending it stays the player's decision.
        part(RunSummary.plain("Over 60 seconds. Click to type /p kick ${row.name}", SOFT), ClickEvent.SuggestCommand("/p kick ${row.name}"), chip)
    }

    /** The score next to the best one: from rooms, and darker from secrets and crypts. */
    fun ChatLine.scoreBar(row: ClearScore.Row, width: Int, shape: Shape) {
        val all = Math.round((row.score ?: 0.0) / best * width).toInt().coerceIn(1, width)
        val rooms = Math.round(row.rooms.sumOf { it.points } / best * width).toInt().coerceIn(0, all)
        fill(rooms, colour(row), shape).fill(all - rooms, mix(colour(row), SHADE, 0.45), shape).fill(width - all, TRACK, shape)
    }

    /** The grades from the best camp to the kick, with a mark where this one landed. */
    fun ChatLine.campScale(seconds: Double, width: Int) {
        val now = BloodCamp.grade(seconds)
        val mark = ((seconds - FASTEST) / (SLOWEST - FASTEST) * width).toInt().coerceIn(1, width - 3)
        val from = at
        fun gradeAt(i: Int) = BloodCamp.grade(FASTEST + (SLOWEST - FASTEST) * (i + 0.5) / width)
        var i = 0
        while (i < width) {
            if (i == mark) {
                fill(2, WHITE, Shape.FULL)
                i += 2
                continue
            }
            val grade = gradeAt(i)
            val end = (i + 1 until width).firstOrNull { it == mark || gradeAt(it) != grade } ?: width
            val colour = RunSummary.gradeColour(grade)
            // A pixel between two grades, but none before the mark.
            val gap = if (end < width && end != mark) 1 else 0
            fill(end - i - gap, if (grade == now) colour else mix(colour, SHADE, 0.6), Shape.SLIM)
            i = end
            to(from + i)
        }
    }

    companion object {
        const val WHITE = 0xFFFFFF
        const val PALE = 0xD5DAE1
        const val SOFT = 0xAEB7C4
        const val DIM = 0x79828F
        const val GOLD = 0xFFD166
        const val TRACK = 0x3A414C
        const val GROUND = 0x1B2028
        private const val SHADE = 0x15181D

        /** An icon after a name, with its gap. */
        private const val MARK = 11

        private const val FASTEST = 43.0
        private const val SLOWEST = 62.0

        val OPEN_MAP = ClickEvent.RunCommand("/sa")

        /** [amount] of [b] in [a]. */
        fun mix(a: Int, b: Int, amount: Double): Int {
            fun part(shift: Int): Int {
                val from = a shr shift and 0xFF
                return (from + ((b shr shift and 0xFF) - from) * amount).toInt() shl shift
            }
            return part(16) or part(8) or part(0)
        }
    }
}

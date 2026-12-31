package sighteaddons.chat

import net.minecraft.network.chat.Component
import sighteaddons.ClearScore
import sighteaddons.RunSummary
import sighteaddons.chat.ChatCard.Companion.DIM
import sighteaddons.chat.ChatCard.Companion.GROUND
import sighteaddons.chat.ChatCard.Companion.PALE
import sighteaddons.chat.ChatCard.Companion.SOFT
import sighteaddons.chat.ChatCard.Companion.TRACK
import sighteaddons.chat.ChatCard.Companion.WHITE
import sighteaddons.chat.ChatLine.Icon
import sighteaddons.chat.ChatLine.Shape

/** The designs without a map. Each is null where the chat is too narrow for it, or there is nobody to show. */
internal object ChatDesigns {
    /** What a design may lose of its names and bars before it is given up. */
    private const val GIVE = 60

    // --- the table -------------------------------------------------------------------------------

    /** The scores on plates that form a ladder of colours, and a bar for each. */
    fun table(card: ChatCard): List<Component>? = with(card) {
        val give = (308 - width).coerceAtLeast(0)
        if (give > GIVE) return null
        val name = 109 - give / 2
        val bars = 36 + 10 + name + 4
        val bar = 80 - (give - give / 2)
        val rooms = bars + bar + 14
        val secrets = rooms + 30
        val deaths = secrets + 25

        fun row(row: ClearScore.Row) = line {
            player(row) {
                val score = score(row)
                val figures = score.sumOf { if (it == '.') 2.toInt() else 6 }
                if (row.score == null) fill(30, colour(row), Shape.FULL)
                else fill(28 - figures, colour(row), Shape.FULL).cut(score, colour(row)).fill(2, colour(row), Shape.FULL)
                to(36).classIcon(row).gap(3)
                named(row, if (row === run.clearers.firstOrNull()) WHITE else PALE, name)
                to(bars)
                val seconds = row.bloodSeconds
                if (!row.campOnly) {
                    scoreBar(row, bar, Shape.BAR)
                    right(rooms) { text("${row.rooms.size}", WHITE) }
                    right(secrets) { text(secrets(row), WHITE) }
                } else if (seconds == null) {
                    text("not done", DIM)
                } else {
                    campScale(seconds, bar - 21)
                    right(rooms) { text(seconds(seconds), WHITE) }
                    right(secrets + 2) { grade(row, seconds) }
                }
                if (row.deaths > 0) right(deaths) { text("${row.deaths}", RunSummary.RED) }
            }
        }

        val head = line {
            headline {
                floorAndTime(rooms - 14)
                right(rooms) { icon(Icon.ROOM, DIM) }
                right(secrets) { icon(Icon.CHEST, DIM) }
                if (anyDeaths) right(deaths) { icon(Icon.SKULL, DIM) }
            }
        }
        listOf(head) + (run.clearers + listOfNotNull(run.camp)).map(::row)
    }

    // --- tiles -----------------------------------------------------------------------------------

    private const val TILE = 59
    private const val TILE_GAP = 5

    /** A tile per player, with a score two lines high. The line on top is that score next to the best one. */
    fun tiles(card: ChatCard): List<Component>? = with(card) {
        val rows = run.clearers + listOfNotNull(run.camp)
        val end = rows.size * (TILE + TILE_GAP) - TILE_GAP
        if (rows.isEmpty() || end >= width) return null

        fun each(content: ChatLine.(ClearScore.Row, Int) -> Unit) = line {
            rows.forEachIndexed { i, row ->
                val x = i * (TILE + TILE_GAP)
                player(row) { to(x).content(row, x) }
            }
        }

        listOf(
            line {
                headline {
                    // Two tiles are not wide enough for both ends of the headline.
                    if (rows.size > 2 && !(run.late && rows.size < 5)) ends(end) else floorAndTime(end)
                }
            },
            each { row, _ ->
                val seconds = row.bloodSeconds
                if (!row.campOnly) scoreBar(row, TILE, Shape.SLIM)
                else if (seconds != null) campScale(seconds, TILE)
                else fill(TILE, TRACK, Shape.SLIM)
            },
            each { row, x -> if (row.score != null) centre(x, TILE) { big(score(row), false, colour(row)) } },
            each { row, x -> if (row.score != null) centre(x, TILE) { big(score(row), true, colour(row)) } },
            each { row, x -> centre(x, TILE) { named(row, WHITE, TILE, ChatLine.NARROW) } },
            each { row, x ->
                centre(x, TILE) {
                    val seconds = row.bloodSeconds
                    if (!row.campOnly) {
                        icon(Icon.ROOM, DIM).gap(1).text("${row.rooms.size}", SOFT, ChatLine.NARROW).gap(4)
                        icon(Icon.CHEST, DIM).gap(1).text(secrets(row), SOFT, ChatLine.NARROW)
                    } else if (seconds == null) {
                        text("not done", DIM, ChatLine.NARROW)
                    } else {
                        text(seconds(seconds), SOFT, ChatLine.NARROW).gap(3).grade(row, seconds)
                    }
                    if (row.deaths > 0) gap(3).icon(Icon.SKULL, RunSummary.RED)
                }
            },
        )
    }

    // --- the bar ---------------------------------------------------------------------------------

    private const val SEGMENT = 42
    private const val INK = 0x14181E

    /** The party as one bar, two lines high, shared out by score. */
    fun bar(card: ChatCard): List<Component>? = with(card) {
        val end = minOf(width - 1, 312)
        if (run.clearers.isEmpty() || end < 5 * SEGMENT) return null
        val widths = shares(run.clearers.map { it.score ?: 0.0 }, end)

        fun segments(shape: Shape, content: ChatLine.(ClearScore.Row, Int) -> Unit) = line {
            run.clearers.forEachIndexed { i, row ->
                val from = at
                player(row) { over(widths[i] - 1, colour(row), shape) { content(row, widths[i] - 7) } }
                to(from + widths[i])
            }
        }

        val lines = mutableListOf(
            line {
                headline {
                    ends(end - 1)
                }
            },
            segments(Shape.TALL) { _, _ -> },
            segments(Shape.FOOT) { row, room ->
                val from = at + 4
                to(from).name(row.name, INK, room, ChatLine.NARROW_UP)
                to(from).text(score(row), INK, ChatLine.NARROW_LOW)
            },
        )
        run.rows.firstOrNull { it.camper || it.campOnly }?.let { row ->
            lines += line {
                player(row) {
                    icon(Icon.DROP, RunSummary.RED).gap(4).name(row.name, colour(row), 102)
                    val seconds = row.bloodSeconds
                    if (seconds == null) {
                        to(120).text("not done", DIM)
                    } else {
                        to(120).campScale(seconds, end - 192)
                        right(end - 34) { text(seconds(seconds), WHITE) }
                        right(end - 1) { grade(row, seconds) }
                    }
                }
            }
        }
        lines
    }

    /** [width] shared out by [values], but nobody gets less than a name needs. The widest pay for that. */
    fun shares(values: List<Double>, width: Int): IntArray {
        val total = values.sum()
        val out = IntArray(values.size) { if (total > 0.0) (values[it] / total * width).toInt() else width / values.size }
        out[0] += width - out.sum()
        while (true) {
            val least = out.indices.minBy { out[it] }
            val most = out.indices.maxBy { out[it] }
            if (out[least] >= SEGMENT || out[most] <= SEGMENT) return out
            out[least]++
            out[most]--
        }
    }

    // --- the best first --------------------------------------------------------------------------

    /** The best clearer on a plate of their own, in the menu's type, and everybody else below. */
    fun best(card: ChatCard): List<Component>? = with(card) {
        val first = run.clearers.firstOrNull() ?: return null
        // A pixel short of the chat: Minecraft counts one behind each picture, and would break the line there.
        val end = minOf(width - 1, 312)
        val give = 312 - end
        if (give > GIVE) return null
        val names = 50
        val name = 96 - give / 2
        val bars = names + name + 4
        val bar = 68 - (give - give / 2)
        val facts = bars + bar + 8
        val plate = ChatCard.mix(GROUND, colour(first), 0.22)

        fun row(row: ClearScore.Row) = line {
            player(row) {
                fill(2, colour(row), Shape.FULL)
                right(42) { text(score(row), WHITE, ChatLine.STRONG) }
                to(names).named(row, colour(row), name, ChatLine.STRONG)
                to(bars)
                val seconds = row.bloodSeconds
                if (!row.campOnly) {
                    scoreBar(row, bar, Shape.SLIM)
                    to(facts).icon(Icon.ROOM, DIM).gap(3).text("${row.rooms.size}", SOFT, ChatLine.TEXT)
                    to(facts + 28).icon(Icon.CHEST, DIM).gap(3).text(secrets(row), SOFT, ChatLine.TEXT)
                } else if (seconds == null) {
                    text("not done", DIM, ChatLine.TEXT)
                } else {
                    campScale(seconds, bar)
                    to(facts).text(seconds(seconds), SOFT, ChatLine.TEXT).gap(5).grade(row, seconds)
                }
                if (row.deaths > 0) right(end - 1) { icon(Icon.SKULL, RunSummary.RED) }
            }
        }

        val head = line {
            headline {
                over(end, plate, Shape.TALL) {
                    fill(2, colour(first), Shape.TALL)
                    val room = end - 6 - names - name - 9
                    val clock = clock((room - width { text(run.floor, WHITE, ChatLine.STRONG) } - 4).toInt(), ChatLine.TEXT)
                    val floor: ChatLine.() -> Unit = {
                        if (run.late) text("joined late", DIM, ChatLine.TEXT).gap(5)
                        text(run.floor, WHITE, ChatLine.STRONG).gap(4).clock()
                    }
                    // The best clearer's name reaches up into this line.
                    val map = mapScore((room - width(floor)).toInt(), ChatLine.TEXT)
                    right(end - 6) {
                        map?.let { it().also { gap(9) } }
                        floor()
                    }
                }
            }
        }
        val leader = line {
            player(first) {
                over(end, plate, Shape.FOOT) {
                    fill(2, colour(first), Shape.FOOT)
                    to(8).text(score(first), colour(first), ChatLine.LARGE)
                    to(names).name(first.name, WHITE, name, ChatLine.STRONG_UP)
                    to(names).text(first.dungeonClass, colour(first), ChatLine.TEXT)
                    for ((icon, tint) in marks(first)) to(Math.ceil(x.toDouble()).toInt() + 4).icon(icon, tint)
                    val deaths = if (first.deaths == 0) "" else if (first.deaths == 1) ", 1 death" else ", ${first.deaths} deaths"
                    to(bars).name("${RunSummary.rooms(first)}, ${secrets(first)} secrets$deaths", SOFT, end - 4 - bars, ChatLine.TEXT)
                }
            }
        }
        listOf(head, leader) + (run.clearers.drop(1) + listOfNotNull(run.camp)).map(::row)
    }
}

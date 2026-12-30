package sighteaddons.chat

import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FontDescription
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.TextColor
import net.minecraft.resources.Identifier

/**
 * A chat line under construction, which knows how far it has come.
 *
 * The pictures are glyphs of a font of our own, `font/chat/glyphs.json`: plates and map cells as high as a
 * chat line, so that they join up with the next one, and spaces of any width, negative ones included, that
 * put everything on its column. [measure] is the width of a piece of text.
 */
internal class ChatLine(private val measure: (Component) -> Float) {
    /** Which rows of a line a plate fills. [TALL] and [FOOT] are the two halves of one two lines high. */
    enum class Shape(val first: Char) { FULL('\uE020'), BAR('\uE030'), SLIM('\uE040'), TALL('\uE050'), FOOT('\uE060') }

    /** In the order they have in the font. */
    enum class Icon { SWORD, BOW, HEART, WAND, SHIELD, DROP, ROOM, CHEST, SKULL, CROWN }

    var out: MutableComponent = Component.empty()
        private set
    var x = 0f
        private set

    /** The column the next piece starts at. */
    val at get() = Math.round(x)

    private fun put(piece: Component) = apply {
        out.append(piece)
        x += measure(piece)
    }

    /** What [content] adds shows [hover] and does [click]. */
    fun part(hover: Component, click: ClickEvent? = null, content: ChatLine.() -> Unit) = apply {
        val around = out
        out = Component.empty().withStyle { it.withHoverEvent(HoverEvent.ShowText(hover)).withClickEvent(click) }
        content()
        around.append(out)
        out = around
    }

    /** In [font], or in Minecraft's own. */
    fun text(text: String, rgb: Int, font: FontDescription? = null, bold: Boolean = false) = put(literal(text, rgb, font, bold))

    private fun glyphs(glyphs: String, rgb: Int) = text(glyphs, rgb, GLYPHS)

    private fun width(content: ChatLine.() -> Unit) = ChatLine(measure).apply(content).x

    // --- columns ---------------------------------------------------------------------------------

    fun gap(width: Int) = if (width == 0) this else glyphs(space(width), WHITE)

    /** Barlow's letters have widths in fractions. Those are made up for, or plates would not line up. */
    fun to(column: Float): ChatLine {
        gap(Math.floor(column - x + 0.06).toInt())
        val eighths = Math.round((column - x) * 8)
        return if (eighths <= 0) this else glyphs(FRACTIONS.filterIndexed { i, _ -> eighths and (4 shr i) != 0 }, WHITE)
    }

    fun to(column: Int) = to(column.toFloat())

    /** [content], ending at [column]. */
    fun right(column: Int, content: ChatLine.() -> Unit) = to(column - width(content)).apply(content)

    /** [content] in the middle of the [width] that starts at [column]. */
    fun centre(column: Int, width: Int, content: ChatLine.() -> Unit) =
        to(column + Math.round((width - width(content)) / 2)).apply(content)

    // --- pictures --------------------------------------------------------------------------------

    fun icon(icon: Icon, rgb: Int) = glyphs("${ICONS + icon.ordinal}", rgb)

    fun fill(width: Int, rgb: Int, shape: Shape): ChatLine {
        if (width <= 0) return this
        val pieces = List(width / WIDEST) { WIDEST_BIT } + (WIDEST_BIT - 1 downTo 0).filter { width shr it and 1 == 1 }
        return glyphs(pieces.joinToString("") { "${shape.first + it}$TAKE_BACK" }, rgb)
    }

    /** A plate with [content] on top of it. */
    fun over(width: Int, rgb: Int, shape: Shape, content: ChatLine.() -> Unit): ChatLine {
        val from = at
        fill(width, rgb, shape).to(from).content()
        return to(from + width)
    }

    /** A cell of the map. [joined] has a bit for each side it is open to: west, east, north, south, and that corner. */
    fun cell(joined: Int, rgb: Int): ChatLine {
        val from = at
        return glyphs("${CELLS + joined}", rgb).to(from + CELL)
    }

    /** A door from the [cell] just drawn to the next one, or to the one below it in the next line. */
    fun door(east: Boolean, rgb: Int): ChatLine {
        val from = at
        return to(from - if (east) 2 else 7).glyphs("${DOORS + if (east) 0 else 1}", rgb).to(from)
    }

    /** [text] cut out of a plate, without the plate's ends. */
    fun cut(text: String, rgb: Int) = glyphs(text.uppercase().map { "${CUT + 1 + LETTERS.indexOf(it)}$TAKE_BACK" }.joinToString(""), rgb)

    fun chip(text: String, rgb: Int): ChatLine {
        val end = "$CUT$TAKE_BACK"
        return glyphs(end, rgb).fill(1, rgb, Shape.FULL).cut(text, rgb).glyphs(end, rgb)
    }

    /** One half of a number two lines high. */
    fun big(number: String, bottom: Boolean, rgb: Int): ChatLine {
        for (char in number) {
            val from = at
            if (char != '.') glyphs("${(if (bottom) BIG_BOTTOM else BIG_TOP) + (char - '0')}", rgb).to(from + 12)
            else if (bottom) glyphs("${BIG_BOTTOM + 10}", rgb).to(from + 4)
            else to(from + 4)
        }
        return this
    }

    /** [name], cut short where it is wider than [room]. */
    fun name(name: String, rgb: Int, room: Int, font: FontDescription? = null): ChatLine {
        fun fits(text: String) = measure(literal(text, rgb, font, false)) <= room
        return text(if (fits(name)) name else (name.length - 1 downTo 1).map { name.take(it) + "…" }.firstOrNull(::fits) ?: "…", rgb, font)
    }

    companion object {
        const val CELL = 9
        private const val WHITE = 0xFFFFFF

        private fun font(name: String) = FontDescription.Resource(Identifier.fromNamespaceAndPath("sighteaddons", "chat/$name"))

        private val GLYPHS = font("glyphs")
        val TEXT = font("text")
        val STRONG = font("strong")
        val NARROW = font("narrow")

        /**
         * Chat draws a line over the one before it. So what reaches into two is written in the second:
         * [LARGE] is as high as both, and the others are raised into the first or lowered within the second.
         */
        val LARGE = font("large")
        val STRONG_UP = font("strong_up")
        val NARROW_UP = font("narrow_up")
        val NARROW_LOW = font("narrow_low")

        // The characters of the glyph font. Spaces and plates come in powers of two.
        private const val FORWARD = '\uE000'
        private const val BACK = '\uE010'
        private const val FRACTIONS = "\uE01A\uE01B\uE01C"
        private const val ICONS = '\uE080'
        private const val CUT = '\uE0A0'
        private const val LETTERS = "0123456789.ABCDFSKI+"
        private const val BIG_TOP = '\uE0C0'
        private const val BIG_BOTTOM = '\uE0D0'
        private const val DOORS = '\uE0E0'
        private const val CELLS = '\uE100'
        private const val WIDEST_BIT = 6
        private const val WIDEST = 1 shl WIDEST_BIT

        /** Minecraft leaves a pixel after each picture. This takes it back. */
        private const val TAKE_BACK = BACK

        private fun space(width: Int): String {
            val size = Math.abs(width)
            return (8 downTo 0).filter { size shr it and 1 == 1 }.joinToString("") { "${(if (width > 0) FORWARD else BACK) + it}" }
        }

        private fun literal(text: String, rgb: Int, font: FontDescription?, bold: Boolean): Component = Component.literal(text).withStyle {
            val style = it.withColor(TextColor.fromRgb(rgb))
            if (font == null) style.withBold(bold) else style.withFont(font).withoutShadow()
        }
    }
}

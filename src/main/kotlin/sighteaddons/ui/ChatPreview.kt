package sighteaddons.ui

import sighteaddons.RunSummary
import sighteaddons.chat.ChatStyle
import sighteaddons.ui.sk.Sk
import sighteaddons.ui.sk.Type

/** Each chat design in small, as a sketch: enough to tell them apart in the settings. */
internal object ChatPreview {
    const val W = 100f
    const val H = 42f

    private val PARTY = listOf("berserk", "healer", "archer", "tank").map(::colour)
    private val MAGE = colour("mage")
    private val SCORES = listOf(1f, 0.62f, 0.45f, 0.3f)
    private const val ROW = 7f

    private fun colour(dungeonClass: String) = 0xFF000000.toInt() or RunSummary.classColour(dungeonClass)

    fun draw(style: ChatStyle, x: Float, y: Float) = when (style) {
        ChatStyle.MAP -> map(x, y)
        ChatStyle.TABLE -> table(x, y)
        ChatStyle.TILES -> tiles(x, y)
        ChatStyle.BAR -> bar(x, y)
        ChatStyle.BEST -> best(x, y)
        ChatStyle.TEXT -> text(x, y)
    }

    private fun words(x: Float, y: Float, w: Float, colour: Int) = Sk.fill(x, y + 2f, w, 3f, colour, 1f)

    private fun headline(x: Float, y: Float) {
        words(x, y, 10f, Look.TEXT)
        words(x + 13f, y, 14f, Look.FAINT)
    }

    private fun map(x: Float, y: Float) {
        // Who has each cell; 4 is the Mage in the blood room, 5 a room nobody is paid for.
        val cells = listOf("150000", "220011", "231011", "332511", "223314", "221133")
        cells.forEachIndexed { row, line ->
            line.forEachIndexed { column, who ->
                val colour = PARTY.getOrNull(who - '0') ?: if (who == '4') MAGE else Look.FAINT
                Sk.fill(x + column * ROW, y + row * ROW, ROW - 0.8f, ROW - 0.8f, colour, 1.2f)
            }
        }
        headline(x + 49f, y)
        (PARTY + MAGE).forEachIndexed { i, colour ->
            val at = y + (i + 1) * ROW
            words(x + 49f, at, 7f, Look.TEXT)
            words(x + 59f, at, 26f - i * 3f, colour)
            words(x + 93f, at, 7f, Look.SOFT)
        }
    }

    private fun table(x: Float, y: Float) {
        headline(x, y)
        (PARTY + MAGE).forEachIndexed { i, colour ->
            val at = y + (i + 1) * ROW
            Sk.fill(x, at, 12f, ROW, colour)
            words(x + 16f, at, 24f - i * 2f, Look.TEXT)
            Sk.fill(x + 46f, at + 2f, 40f, 3f, Look.LINE)
            Sk.fill(x + 46f, at + 2f, 40f * (SCORES.getOrNull(i) ?: 0.7f), 3f, colour)
            words(x + 93f, at, 7f, Look.SOFT)
        }
    }

    private fun tiles(x: Float, y: Float) {
        headline(x, y)
        val w = 16f
        (PARTY + MAGE).forEachIndexed { i, colour ->
            val at = x + i * (w + 5f)
            Sk.fill(at, y + 9f, w, 2f, Look.LINE)
            Sk.fill(at, y + 9f, w * (SCORES.getOrNull(i) ?: 0.8f), 2f, colour)
            Look.textCentre("${listOf(14, 7, 5, 3, 9)[i]}", at + w / 2, y + 12f, 16f, 15f, colour, Type.CONDENSED)
            words(at + 1f, y + 28f, w - 2f, Look.TEXT)
            words(at + 3f, y + 34f, w - 6f, Look.FAINT)
        }
    }

    private fun bar(x: Float, y: Float) {
        headline(x, y + 7f)
        var from = x
        PARTY.forEachIndexed { i, colour ->
            val w = W * SCORES[i] / SCORES.sum()
            Sk.fill(from, y + 14f, w - 0.8f, 14f, colour)
            words(from + 2.5f, y + 14f, (w - 6f).coerceAtMost(20f), Look.GROUND)
            words(from + 2.5f, y + 20f, 7f, Look.GROUND)
            from += w
        }
        words(x, y + 29f, 20f, MAGE)
        Sk.fill(x + 34f, y + 31f, 44f, 2f, Look.LINE)
        Sk.fill(x + 48f, y + 29f, 1.5f, 6f, Look.TEXT)
        words(x + 88f, y + 29f, 12f, Look.SOFT)
    }

    private fun best(x: Float, y: Float) {
        Sk.fill(x, y, W, 14f, Look.mix(Look.GROUND, PARTY[0], 0.28f))
        Sk.fill(x, y, 1.5f, 14f, PARTY[0])
        Look.text("14", x + 4f, y - 0.5f, 15f, 14f, PARTY[0], Type.CONDENSED)
        words(x + 21f, y, 24f, Look.TEXT)
        words(x + 21f, y + 6.5f, 16f, PARTY[0])
        (PARTY.drop(1) + MAGE).forEachIndexed { i, colour ->
            val at = y + 14f + i * ROW
            Sk.fill(x, at, 1.5f, ROW, colour)
            words(x + 9f, at, 7f, Look.TEXT)
            words(x + 21f, at, 24f - i * 2f, colour)
            Sk.fill(x + 50f, at + 2.5f, 32f, 2f, Look.LINE)
            Sk.fill(x + 50f, at + 2.5f, 32f * (SCORES.getOrNull(i + 1) ?: 0.7f), 2f, colour)
            words(x + 88f, at, 12f, Look.FAINT)
        }
    }

    private fun text(x: Float, y: Float) {
        words(x, y, 26f, Look.TEXT)
        words(x + 29f, y, 34f, Look.FAINT)
        (PARTY + MAGE).forEachIndexed { i, colour ->
            val at = y + (i + 1) * ROW
            words(x, at, 8f, Look.TEXT)
            words(x + 11f, at, 22f - i * 2f, colour)
            words(x + 37f, at, 50f - i * 4f, Look.FAINT)
        }
    }
}

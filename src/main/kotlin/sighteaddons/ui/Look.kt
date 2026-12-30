package sighteaddons.ui

import org.blackaddons.blackskija.api.Skija
import sighteaddons.ui.sk.Sk
import sighteaddons.ui.sk.Type

/**
 * What the screen is made of: warm stone, and on it the dungeon in the colours of Hypixel's own map, brown
 * rooms and all. Everything else that has a colour is a player, but for one: [TORCH].
 */
internal object Look {
    const val GROUND = 0xFF262321.toInt()

    /** Below the ground: what the map lies on. */
    const val WELL = 0xFF1B1917.toInt()
    const val RAISED = 0xFF322E2B.toInt()
    const val LINE = 0xFF423D38.toInt()
    const val TEXT = 0xFFF6F2EB.toInt()
    const val SOFT = 0xFFBDB4A9.toInt()
    const val FAINT = 0xFF8D847A.toInt()
    const val BLOOD = 0xFFE5484D.toInt()
    const val BLOOD_GROUND = 0xFF3C2423.toInt()

    /** What is switched on, complete, or best. */
    const val TORCH = 0xFFFFC857.toInt()

    /** Plates per room type, all about equally dark, so a route reads the same on each of them. */
    fun plate(kind: String): Int = when (kind) {
        "PUZZLE" -> 0xFF573768.toInt()
        "TRAP" -> 0xFF80491A.toInt()
        "CHAMPION", "MINIBOSS", "RARE" -> 0xFF75611B.toInt()
        "BLOOD" -> 0xFF7A2622.toInt()
        "ENTRANCE" -> 0xFF2E5C33.toInt()
        "FAIRY" -> 0xFF6C3F5B.toInt()
        else -> 0xFF513F30.toInt()
    }

    fun alpha(argb: Int, amount: Float): Int = argb and 0xFFFFFF or ((amount.coerceIn(0f, 1f) * 255).toInt() shl 24)

    /** [amount] of [b] in [a], opaque. */
    fun mix(a: Int, b: Int, amount: Float): Int {
        fun part(shift: Int): Int {
            val from = a shr shift and 0xFF
            return (from + ((b shr shift and 0xFF) - from) * amount).toInt() and 0xFF shl shift
        }
        return 0xFF000000.toInt() or part(16) or part(8) or part(0)
    }

    /** One line of text, centred in a row [h] high. Returns where it ends. */
    fun text(text: String, x: Float, y: Float, h: Float, size: Float, colour: Int = TEXT, family: String = Type.REGULAR): Float {
        Sk.text(text, x, Sk.centreY(y, h, size, family), size, colour, family)
        return x + Sk.width(text, size, family)
    }

    /** The same, ending at [right]. Returns where it starts. */
    fun textRight(text: String, right: Float, y: Float, h: Float, size: Float, colour: Int = TEXT, family: String = Type.REGULAR): Float {
        val x = right - Sk.width(text, size, family)
        text(text, x, y, h, size, colour, family)
        return x
    }

    fun textCentre(text: String, centre: Float, y: Float, h: Float, size: Float, colour: Int = TEXT, family: String = Type.REGULAR) {
        text(text, centre - Sk.width(text, size, family) / 2, y, h, size, colour, family)
    }

    /** Marks the best clearer. [y] is its top. */
    fun crown(x: Float, y: Float) {
        Skija.polygon(floatArrayOf(x, y + 1.5f, x + 2.8f, y + 4f, x + 5f, y, x + 7.2f, y + 4f, x + 10f, y + 1.5f, x + 9f, y + 7.5f, x + 1f, y + 7.5f), Sk.color(TORCH), 0f)
    }

    const val SWITCH_W = 26f
    const val SWITCH_H = 14f

    /** [on] runs from 0 to 1 and may overshoot. */
    fun switch(x: Float, y: Float, on: Float) {
        val part = on.coerceIn(0f, 1f)
        Sk.fill(x, y, SWITCH_W, SWITCH_H, mix(LINE, TORCH, part), SWITCH_H / 2)
        val knob = SWITCH_H - 4f
        Sk.fill(x + 2f + on * (SWITCH_W - SWITCH_H), y + 2f, knob, knob, mix(SOFT, GROUND, part), knob / 2)
    }
}

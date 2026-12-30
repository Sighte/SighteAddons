package sighteaddons.ui

import sighteaddons.ui.sk.Sk
import sighteaddons.ui.sk.Type

/**
 * What the screen is made of: a slate ground, quiet plates for the rooms, and colour only where it means
 * somebody. The routes are the loud part, so nothing else is.
 */
internal object Look {
    const val GROUND = 0xFF171E2B.toInt()
    const val RAISED = 0xFF202939.toInt()
    const val LINE = 0xFF2E394D.toInt()
    const val TEXT = 0xFFEDF1F8.toInt()
    const val SOFT = 0xFFA3AFC4.toInt()
    const val FAINT = 0xFF75829A.toInt()
    const val BLOOD = 0xFFE5484D.toInt()
    const val BLOOD_GROUND = 0xFF33202B.toInt()

    /** Plates per room type, all about equally dark, so a route reads the same on each of them. */
    fun plate(kind: String): Int = when (kind) {
        "PUZZLE" -> 0xFF43366A.toInt()
        "TRAP" -> 0xFF5A4126.toInt()
        "CHAMPION", "MINIBOSS", "RARE" -> 0xFF565025.toInt()
        "BLOOD" -> 0xFF5E2632.toInt()
        "ENTRANCE" -> 0xFF23513F.toInt()
        "FAIRY" -> 0xFF5C3656.toInt()
        else -> 0xFF2F3B52.toInt()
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

    const val SWITCH_W = 26f
    const val SWITCH_H = 14f

    /** [on] runs from 0 to 1 and may overshoot. */
    fun switch(x: Float, y: Float, on: Float) {
        val part = on.coerceIn(0f, 1f)
        Sk.fill(x, y, SWITCH_W, SWITCH_H, mix(LINE, TEXT, part), SWITCH_H / 2)
        val knob = SWITCH_H - 4f
        Sk.fill(x + 2f + on * (SWITCH_W - SWITCH_H), y + 2f, knob, knob, mix(SOFT, GROUND, part), knob / 2)
    }
}

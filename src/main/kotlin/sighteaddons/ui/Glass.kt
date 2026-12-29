package sighteaddons.ui

import sighteaddons.ui.sk.Sk
import sighteaddons.ui.sk.Type

/** Colours and surfaces: dark glass over the blurred game, iOS system colours on top. */
internal object Glass {
    const val LABEL = 0xFFFFFFFF.toInt()
    const val SECONDARY = 0xA8EBEBF5.toInt()
    const val TERTIARY = 0x70EBEBF5
    const val BLUE = 0xFF0A84FF.toInt()
    const val GREEN = 0xFF30D158.toInt()
    const val ORANGE = 0xFFFF9F0A.toInt()
    const val RED = 0xFFFF453A.toInt()
    const val SEPARATOR = 0x1FFFFFFF

    fun alpha(argb: Int, amount: Float): Int =
        (Math.round((argb ushr 24) * amount.coerceIn(0f, 1f)) shl 24) or (argb and 0xFFFFFF)

    /** Light that the panel sits in front of; what makes the glass read as glass. */
    fun glow(x: Float, y: Float, w: Float, h: Float) {
        Sk.shadow(x + w * 0.02f, y + h * 0.05f, w * 0.34f, h * 0.3f, 0x6A0A84FF, 60f, 70f)
        Sk.shadow(x + w * 0.62f, y + h * 0.62f, w * 0.36f, h * 0.32f, 0x5ABF5AF2, 60f, 70f)
        Sk.shadow(x + w * 0.66f, y - h * 0.02f, w * 0.28f, h * 0.22f, 0x3064D2FF, 50f, 60f)
    }

    fun panel(x: Float, y: Float, w: Float, h: Float, radius: Float) {
        Sk.shadow(x, y, w, h, 0x73000000, radius, blur = 34f, dy = 10f)
        glow(x, y, w, h)
        Sk.gradient(x, y, w, h, 0xB82C2C34.toInt(), 0xCC141418.toInt(), radius = radius)
        // Light falling in from above.
        Sk.gradient(x, y, w, h * 0.42f, 0x1CFFFFFF, 0x00FFFFFF, radius = radius)
        rim(x, y, w, h, radius, 0x2EFFFFFF)
        Sk.gradient(x + radius, y + 0.25f, (w - radius * 2) / 2, 0.75f, 0x00FFFFFF, 0x8CFFFFFF.toInt(), vertical = false)
        Sk.gradient(x + w / 2, y + 0.25f, (w - radius * 2) / 2, 0.75f, 0x8CFFFFFF.toInt(), 0x00FFFFFF, vertical = false)
    }

    /** A raised pane on the panel. [lift] 0..1 brightens it, for hover and selection. */
    fun card(x: Float, y: Float, w: Float, h: Float, radius: Float, lift: Float = 0f) {
        Sk.gradient(x, y, w, h, alpha(-1, 0.085f + 0.07f * lift), alpha(-1, 0.045f + 0.05f * lift), radius = radius)
        rim(x, y, w, h, radius, alpha(-1, 0.09f + 0.14f * lift))
    }

    private fun rim(x: Float, y: Float, w: Float, h: Float, radius: Float, argb: Int) =
        Sk.border(x, y, w, h, argb, radius, thickness = 0.5f)

    fun separator(x: Float, y: Float, w: Float) = Sk.fill(x, y, w, 0.5f, SEPARATOR)

    /** The iOS switch. [on] is animated from 0 to 1. */
    fun switch(x: Float, y: Float, on: Float) {
        val t = on.coerceIn(0f, 1f)
        Sk.fill(x, y, SWITCH_W, SWITCH_H, 0x3DFFFFFF, SWITCH_H / 2)
        Sk.fill(x, y, SWITCH_W, SWITCH_H, alpha(GREEN, t), SWITCH_H / 2)
        val knob = SWITCH_H - 2f
        val knobX = x + 1f + (SWITCH_W - knob - 2f) * t
        Sk.shadow(knobX, y + 1f, knob, knob, 0x50000000, knob / 2, blur = 2f, dy = 0.75f)
        Sk.fill(knobX, y + 1f, knob, knob, LABEL, knob / 2)
    }

    /** A score bar with a sheen on it. */
    fun bar(x: Float, y: Float, w: Float, h: Float, fraction: Float, argb: Int) {
        Sk.fill(x, y, w, h, 0x1AFFFFFF, h / 2)
        val filled = w * fraction.coerceIn(0f, 1f)
        if (filled <= 0f) return
        val length = maxOf(filled, h)
        Sk.shadow(x, y, length, h, alpha(argb, 0.45f), h / 2, blur = 4f)
        Sk.gradient(x, y, length, h, alpha(argb, 0.72f), argb, vertical = false, radius = h / 2)
        Sk.gradient(x + 1f, y + 0.4f, length - 2f, h * 0.4f, 0x66FFFFFF, 0x0DFFFFFF, radius = h / 5)
    }

    /** Text vertically centred in a line starting at [top]. */
    fun text(text: String, x: Float, top: Float, height: Float, size: Float, argb: Int = LABEL, bold: Boolean = false) =
        Sk.text(text, x, Sk.centreY(top, height, size, face(bold)), size, argb, face(bold))

    fun textRight(text: String, right: Float, top: Float, height: Float, size: Float, argb: Int = LABEL, bold: Boolean = false) =
        Glass.text(text, right - width(text, size, bold), top, height, size, argb, bold)

    fun textCentre(text: String, centre: Float, top: Float, height: Float, size: Float, argb: Int = LABEL, bold: Boolean = false) =
        Glass.text(text, centre - width(text, size, bold) / 2, top, height, size, argb, bold)

    fun width(text: String, size: Float, bold: Boolean = false) = Sk.width(text, size, face(bold))

    private fun face(bold: Boolean) = if (bold) Type.SEMIBOLD else Type.REGULAR

    const val SWITCH_W = 26f
    const val SWITCH_H = 16f
}

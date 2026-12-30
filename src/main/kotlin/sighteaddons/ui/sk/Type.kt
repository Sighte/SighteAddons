package sighteaddons.ui.sk

import org.blackaddons.blackskija.api.SkijaFonts

/** Barlow, drawn after road signs: two weights for text, the condensed cut for figures and room names. */
internal object Type {
    const val REGULAR = "sighteaddons-barlow"
    const val SEMIBOLD = "sighteaddons-barlow-semibold"
    const val CONDENSED = "sighteaddons-barlow-condensed"

    private var registered = false

    /** Call before measuring or drawing text; needs Skija to be loaded. */
    fun ensure() {
        if (registered) return
        registered = true
        SkijaFonts.register(REGULAR, "/assets/sighteaddons/font/barlow-medium.ttf")
        SkijaFonts.register(SEMIBOLD, "/assets/sighteaddons/font/barlow-semibold.ttf")
        SkijaFonts.register(CONDENSED, "/assets/sighteaddons/font/barlow-condensed-semibold.ttf")
    }
}

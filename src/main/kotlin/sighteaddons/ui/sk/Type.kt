package sighteaddons.ui.sk

import org.blackaddons.blackskija.api.SkijaFonts

/** Inter, in the two weights the screen uses. */
internal object Type {
    const val REGULAR = "sighteaddons-inter"
    const val SEMIBOLD = "sighteaddons-inter-semibold"

    private var registered = false

    /** Call before measuring or drawing text; needs Skija to be loaded. */
    fun ensure() {
        if (registered) return
        registered = true
        SkijaFonts.register(REGULAR, "/assets/sighteaddons/font/inter-regular.ttf")
        SkijaFonts.register(SEMIBOLD, "/assets/sighteaddons/font/inter-semibold.ttf")
    }
}

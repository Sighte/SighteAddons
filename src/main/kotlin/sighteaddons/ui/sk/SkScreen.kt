package sighteaddons.ui.sk

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import org.blackaddons.blackskija.api.screen.SkijaOverlay
import org.blackaddons.blackskija.api.screen.SkijaScreen
import sighteaddons.ui.motion.Clock

/**
 * A screen drawn with Skija, which says so when Skija is not drawing.
 *
 * Skija's native library is downloaded on the first launch. Until it is there - or on a GPU it cannot
 * use - [draw] is simply never called and nothing reports an error. So this counts the frames since the
 * last call and falls back to a plain message drawn by Minecraft.
 *
 * Everything here is in pixels of the window, and nothing in GUI units. BlackSkija draws the screen again
 * whenever something renders a GUI, and mods that give a screen a GUI scale of its own do that a second time
 * per frame, at another scale. In GUI units the same panel then stood there twice, in two sizes.
 */
internal abstract class SkScreen(title: Component) : SkijaScreen(title) {
    private var silentFrames = 0

    private val window get() = Minecraft.getInstance().window
    private val mouse get() = Minecraft.getInstance().mouseHandler

    protected val viewW get() = window.width.toFloat()
    protected val viewH get() = window.height.toFloat()

    /** The GUI scale the player has set, whatever it is for the moment. */
    protected val guiScale get() = Minecraft.getInstance().let { it.window.calculateScale(it.options.guiScale().get(), it.isEnforceUnicode) }.coerceAtLeast(1)

    protected val pointerX get() = (mouse.xpos() * window.width / window.screenWidth.coerceAtLeast(1)).toFloat()
    protected val pointerY get() = (mouse.ypos() * window.height / window.screenHeight.coerceAtLeast(1)).toFloat()

    final override val respectGuiScale get() = false

    protected abstract fun content()

    final override fun draw() {
        silentFrames = 0
        content()
    }

    final override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        Clock.frame(paused = false)
        if (silentFrames > 2) fallback(graphics)
        silentFrames++
        // One failed frame switches the overlay off for good. Asking again costs nothing.
        SkijaOverlay.enabled = true
    }

    private fun fallback(graphics: GuiGraphicsExtractor) {
        FALLBACK.forEachIndexed { i, line ->
            graphics.text(font, line, (width - font.width(line)) / 2, height / 2 - 24 + i * 12, -1, false)
        }
    }

    override fun isPauseScreen(): Boolean = false

    private companion object {
        val FALLBACK = listOf(
            "Sighte Addons is still loading its renderer.",
            "It is downloaded once, on the first launch with a connection.",
            "/sa score prints the last run in chat.",
        )
    }
}

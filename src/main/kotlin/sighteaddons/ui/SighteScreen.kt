package sighteaddons.ui

import com.mojang.blaze3d.Blaze3D
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import sighteaddons.BloodCamp
import sighteaddons.ClearScore
import sighteaddons.Config
import sighteaddons.RunLog
import sighteaddons.RunResult
import sighteaddons.RunSummary
import sighteaddons.SighteAddons
import sighteaddons.ui.motion.Animatable
import sighteaddons.ui.motion.Easing
import sighteaddons.ui.motion.Motion
import sighteaddons.ui.motion.Spring
import sighteaddons.ui.sk.Sk
import sighteaddons.ui.sk.SkScreen
import sighteaddons.ui.sk.Type
import java.nio.file.Files
import java.util.Locale

/** `/sa`: the last run, and the settings. */
internal class SighteScreen(private var tab: Tab = Tab.RUN) : SkScreen(Component.literal("Sighte Addons")) {
    enum class Tab(val label: String) { RUN("Last Run"), SETTINGS("Settings") }

    /** Something to click, collected while drawing so the two can never disagree about where it is. */
    private class Hit(val x: Float, val y: Float, val w: Float, val h: Float, val action: () -> Unit) {
        fun contains(px: Float, py: Float) = px >= x && px < x + w && py >= y && py < y + h
    }

    private class Setting(val title: String, val caption: String, val get: () -> Boolean, val set: (Boolean) -> Unit)

    private val groups: List<Pair<String, List<Setting>>> = listOf(
        "Summary" to listOf(
            Setting("Run summary", "One line per player in chat when a run ends", { Config.summary }, { Config.summary = it }),
        ),
        "Exact secrets" to listOf(
            Setting("Read other mods", "Counts printed by NoammAddons, Stella, Odin, Skyblocker, Devonian, Frost", { Config.otherMods }, { Config.otherMods = it }),
            Setting("Secret lookup", "Asks our API proxy. Sends the party's UUIDs, never the run", { Config.secretLookup }, { Config.secretLookup = it }),
        ),
        "Debug" to listOf(
            Setting("Debug file", "Logs each run to a local file without names. Share it by hand", { Config.debugFile }, { Config.debugFile = it }),
        ),
        "Appearance" to listOf(
            Setting("Reduce motion", "No sliding and no springs", { Config.reduceMotion }, {
                Config.reduceMotion = it
                Motion.reduceMotion = it
            }),
        ),
    )

    private val hits = ArrayList<Hit>()
    private val tweens = HashMap<String, Animatable>()
    private val springs = HashMap<String, Spring>()
    private var selected = 0
    private var scroll = 0f
    private var scrollMax = 0f

    init {
        Motion.reduceMotion = Config.reduceMotion
    }

    override val backdrop get() = Backdrop.BLUR
    override val backdropDimTop get() = 0x40000000
    override val backdropDimBottom get() = 0x66000000

    /**
     * The panel has one size and is scaled to the window, whatever the GUI scale: down where it would not
     * fit, up where it would be lost.
     */
    private val zoom get() = minOf(width / (PANEL_W + 24f), height / (PANEL_H + 20f), maxOf(1f, height / 720f))
    private val mouseX get() = pointerX / zoom
    private val mouseY get() = pointerY / zoom

    // --- drawing ---------------------------------------------------------------------------------

    override fun content() {
        hits.clear()
        val open = tween("open", 1f, Motion.SLOW, Easing.ENTRANCE)
        val x = (width / zoom - PANEL_W) / 2
        val y = (height / zoom - PANEL_H) / 2 + (1f - open) * 10f
        Sk.push()
        Sk.scale(zoom)
        Sk.alpha(open)
        Glass.panel(x, y, PANEL_W, PANEL_H, RADIUS)
        header(x, y)
        val top = y + HEADER
        val bottom = y + PANEL_H - PAD
        when (tab) {
            Tab.RUN -> RunSummary.last?.takeIf { it.rows.isNotEmpty() }?.let { run(it, x + PAD, top, PANEL_W - PAD * 2, bottom - top) }
                ?: empty(x, top, bottom)
            Tab.SETTINGS -> settings(x + PAD, top, PANEL_W - PAD * 2, bottom - top)
        }
        Sk.pop()
    }

    private fun header(x: Float, y: Float) {
        val result = RunSummary.last
        Glass.text(if (tab == Tab.RUN) "Clear Score" else "Settings", x + PAD, y + 10f, 16f, 15f, bold = true)
        val sub = when {
            tab == Tab.SETTINGS -> "Sighte Addons ${SighteAddons.version()}"
            result == null -> "No run yet"
            else -> listOfNotNull(
                result.floor, RunSummary.time(result.ticks), "${result.roomsCleared} rooms", result.secrets?.let { "$it secrets" },
            ).joinToString("  ·  ")
        }
        Glass.text(sub, x + PAD, y + 28.5f, 10f, 8f, Glass.SECONDARY)

        // The segmented control.
        val w = 74f
        val h = 20f
        val left = x + PANEL_W - PAD - w * 2
        val top = y + 14f
        Sk.fill(left, top, w * 2, h, 0x33000000, h / 2)
        Sk.border(left, top, w * 2, h, 0x1AFFFFFF, h / 2, 0.5f)
        val at = spring("tab", tab.ordinal.toFloat())
        val thumb = left + 1.5f + at * w
        Sk.shadow(thumb, top + 1.5f, w - 3f, h - 3f, 0x40000000, h / 2, blur = 4f, dy = 1f)
        Sk.gradient(thumb, top + 1.5f, w - 3f, h - 3f, 0x5CFFFFFF, 0x38FFFFFF, radius = h / 2)
        Sk.border(thumb, top + 1.5f, w - 3f, h - 3f, 0x40FFFFFF, h / 2, 0.5f)
        for (entry in Tab.entries) {
            val cell = left + entry.ordinal * w
            Glass.textCentre(entry.label, cell + w / 2, top, h, 8.5f, if (entry == tab) Glass.LABEL else Glass.SECONDARY, bold = true)
            hit(cell, top, w, h) { show(entry) }
        }
    }

    private fun empty(x: Float, top: Float, bottom: Float) {
        val middle = (top + bottom) / 2
        Glass.textCentre("No run yet", x + PANEL_W / 2, middle - 16f, 14f, 13f, bold = true)
        Glass.textCentre("Finish a Catacombs run and it shows up here.", x + PANEL_W / 2, middle + 2f, 12f, 9f, Glass.SECONDARY)
    }

    private fun run(result: RunResult, x: Float, y: Float, w: Float, h: Float) {
        selected = selected.coerceIn(0, result.rows.lastIndex)
        val left = w * 0.56f
        val gap = 8f
        val each = minOf(54f, (h - gap * 0.5f * (result.rows.size - 1)) / result.rows.size)
        result.rows.forEachIndexed { i, row -> player(result, row, i, x, y + i * (each + gap * 0.5f), left, each) }
        detail(result.rows[selected], x + left + gap, y, w - left - gap, h)
    }

    private fun player(result: RunResult, row: ClearScore.Row, i: Int, x: Float, y: Float, w: Float, h: Float) {
        val lift = maxOf(if (i == selected) 1f else 0f, if (hovered(x, y, w, h)) 0.45f else 0f)
        Glass.card(x, y, w, h, 11f, tween("row$i", lift, Motion.FAST))
        val colour = 0xFF000000.toInt() or RunSummary.classColour(row.dungeonClass)
        val inset = 11f
        val score = RunSummary.score(row.score)
        val scoreW = Glass.width(score, 17f, true)
        val nameTop = y + h / 2 - 13.5f
        val room = w - inset * 2 - scoreW - 8f
        val name = Sk.fit(row.name, room - 40f, 10.5f, Type.SEMIBOLD)
        Glass.text(name, x + inset, nameTop, 12f, 10.5f, bold = true)
        Glass.text(row.dungeonClass, x + inset + Glass.width(name, 10.5f, true) + 5f, nameTop, 12.5f, 8f, colour)
        Glass.textRight(score, x + w - inset, y, h, 17f, bold = true)
        val grow = tween("bar$i.${System.identityHashCode(result)}", if (result.best > 0) ((row.score ?: 0.0) / result.best).toFloat() else 0f, 650, Easing.ENTRANCE)
        Glass.bar(x + inset, y + h / 2 + 0.5f, room, 3.5f, grow, colour)
        val deaths = if (row.deaths > 0) " · ${row.deaths} ${if (row.deaths == 1) "death" else "deaths"}" else ""
        Glass.text(Sk.fit(RunSummary.detail(row) + deaths, room, 7.5f), x + inset, y + h / 2 + 5.5f, 10f, 7.5f, Glass.SECONDARY)
        hit(x, y, w, h) { select(i) }
    }

    private fun detail(row: ClearScore.Row, x: Float, y: Float, w: Float, h: Float) {
        Glass.card(x, y, w, h, 13f, 0.15f)
        val inset = 11f
        Glass.text("Where it came from", x + inset, y + 7f, 12f, 8.5f, Glass.SECONDARY, bold = true)
        Glass.separator(x + inset, y + 22f, w - inset * 2)
        val top = y + 24f
        val view = h - 28f
        val mage = row.camper && row.dungeonClass.equals("Mage", ignoreCase = true)
        val lines = ArrayList<Triple<String, String, String>>()
        row.bloodSeconds?.let {
            lines.add(Triple("Blood camp", "%.1fs".format(Locale.ROOT, it), points(BloodCamp.points(it))))
        }
        if (!mage) {
            val rooms = row.rooms.sumOf { it.points }
            val secrets = row.secrets * ClearScore.SECRET
            lines.add(Triple("Secrets", if (row.secretsExact) "exact" else "estimated", points(secrets)))
            val crypts = (row.score ?: 0.0) - rooms - secrets - (row.bloodSeconds?.let(BloodCamp::points) ?: 0.0)
            if (crypts > 0.005) lines.add(Triple("Crypts", "", points(crypts)))
            for (r in row.rooms) lines.add(Triple(r.label, if (r.share < 0.995) "${Math.round(r.share * 100)}%" else "", points(r.points)))
        }
        val lineH = 14f
        val note = if (!mage) emptyList() else if (row.bloodSeconds == null) listOf("Blood was never finished,", "so there is no score.")
        else listOf("The Mage is scored on the camp alone.", "44s or faster is 12 points, 60s is 6.")
        scrollMax = (lines.size * lineH - view).coerceAtLeast(0f)
        scroll = scroll.coerceIn(0f, scrollMax)
        Sk.clip(x, top, w, view)
        lines.forEachIndexed { i, (label, meta, value) ->
            val lineY = top + i * lineH - scroll
            if (lineY + lineH < top || lineY > top + view) return@forEachIndexed
            val valueW = Glass.width(value, 8.5f, true)
            val metaW = if (meta.isEmpty()) 0f else Glass.width(meta, 7.5f) + 6f
            Glass.text(Sk.fit(label, w - inset * 2 - 30f - metaW, 8.5f), x + inset, lineY, lineH, 8.5f)
            Glass.textRight(meta, x + w - inset - maxOf(valueW, 24f) - 4f, lineY, lineH, 7.5f, Glass.TERTIARY)
            Glass.textRight(value, x + w - inset, lineY, lineH, 8.5f, bold = true)
        }
        note.forEachIndexed { i, line ->
            Glass.text(Sk.fit(line, w - inset * 2, 8f), x + inset, top + lines.size * lineH + (if (row.bloodSeconds == null) 4f else 40f) + i * 11f, 11f, 8f, Glass.SECONDARY)
        }
        if (mage) row.bloodSeconds?.let { gauge(it, x + inset, top + lineH + 12f, w - inset * 2) }
        Sk.unclip()
        if (scrollMax > 0f) {
            val thumb = view * view / (view + scrollMax)
            Sk.fill(x + w - 4.5f, top + (view - thumb) * scroll / scrollMax, 2f, thumb, 0x4DFFFFFF, 1f)
        }
    }

    /** Where this camp lies between the best and a slow one. */
    private fun gauge(seconds: Double, x: Float, y: Float, w: Float) {
        val from = BloodCamp.BEST_SECONDS
        val to = BloodCamp.SLOW_SECONDS
        val h = 5f
        Sk.gradient(x, y, w / 2 + 1f, h, Glass.GREEN, Glass.ORANGE, vertical = false, radius = h / 2)
        Sk.gradient(x + w / 2 - 1f, y, w / 2 + 1f, h, Glass.ORANGE, Glass.RED, vertical = false, radius = h / 2)
        // Covers the two rounded ends that meet in the middle.
        Sk.fill(x + w / 2 - h, y, h * 2, h, Glass.ORANGE)
        val at = tween("gauge", ((seconds - from) / (to - from)).toFloat().coerceIn(0f, 1f), 650, Easing.ENTRANCE)
        val knob = 10f
        val knobX = x + at * (w - knob)
        Sk.shadow(knobX, y + h / 2 - knob / 2, knob, knob, 0x70000000, knob / 2, blur = 3f, dy = 1f)
        Sk.fill(knobX, y + h / 2 - knob / 2, knob, knob, Glass.LABEL, knob / 2)
        Glass.text("44s", x, y + 8f, 10f, 7.5f, Glass.TERTIARY)
        Glass.textRight("60s", x + w, y + 8f, 10f, 7.5f, Glass.TERTIARY)
    }

    private fun points(value: Double) = "%.2f".format(Locale.ROOT, value)

    private fun settings(x: Float, y: Float, w: Float, h: Float) {
        val rowH = 30f
        val total = groups.sumOf { (_, rows) -> (18f + rows.size * rowH + 6f).toDouble() }.toFloat() + rowH
        scrollMax = (total - h).coerceAtLeast(0f)
        scroll = scroll.coerceIn(0f, scrollMax)
        Sk.clip(x - 2f, y, w + 4f, h)
        var at = y - scroll
        for ((title, rows) in groups) {
            Glass.text(title, x + 11f, at + 3f, 13f, 8.5f, Glass.SECONDARY, bold = true)
            at += 18f
            val extra = if (title == "Debug") 1 else 0
            Glass.card(x, at, w, (rows.size + extra) * rowH, 11f, 0.15f)
            rows.forEachIndexed { i, setting ->
                if (i > 0) Glass.separator(x + 11f, at, w - 11f)
                row(setting, x, at, w, rowH, y, h)
                at += rowH
            }
            if (extra == 1) {
                Glass.separator(x + 11f, at, w - 11f)
                val over = hovered(x, at, w, rowH)
                Glass.text("Open debug folder", x + 11f, at, rowH, 9.5f, if (over) 0xFF64B5FF.toInt() else Glass.BLUE)
                clippedHit(x, at, w, rowH, y, h) { openFolder() }
                at += rowH
            }
            at += 6f
        }
        Sk.unclip()
        if (scrollMax > 0f) {
            val thumb = h * h / (h + scrollMax)
            Sk.fill(x + w + 5f, y + (h - thumb) * scroll / scrollMax, 2f, thumb, 0x4DFFFFFF, 1f)
        }
    }

    private fun row(setting: Setting, x: Float, y: Float, w: Float, h: Float, clipY: Float, clipH: Float) {
        val hover = tween("set.${setting.title}", if (hovered(x, y, w, h)) 1f else 0f, Motion.FAST)
        if (hover > 0f) Sk.fill(x + 2f, y + 2f, w - 4f, h - 4f, Glass.alpha(-1, 0.05f * hover), 9f)
        Glass.text(setting.title, x + 11f, y + 4f, 12f, 9.5f)
        Glass.text(Sk.fit(setting.caption, w - 30f - Glass.SWITCH_W, 7.5f), x + 11f, y + 15.5f, 10f, 7.5f, Glass.SECONDARY)
        Glass.switch(x + w - 11f - Glass.SWITCH_W, y + (h - Glass.SWITCH_H) / 2, spring("sw.${setting.title}", if (setting.get()) 1f else 0f))
        clippedHit(x, y, w, h, clipY, clipH) {
            setting.set(!setting.get())
            Config.save()
        }
    }

    private fun openFolder() {
        try {
            Files.createDirectories(RunLog.DIR)
            Blaze3D.openPath(RunLog.DIR)
        } catch (e: Exception) {
            SighteAddons.LOGGER.warn("Could not open {}", RunLog.DIR, e)
        }
    }

    // --- input -----------------------------------------------------------------------------------

    private fun hit(x: Float, y: Float, w: Float, h: Float, action: () -> Unit) {
        hits.add(Hit(x, y, w, h, action))
    }

    /** A hit area cut to the scrolled view, so a row scrolled out of sight cannot be clicked. */
    private fun clippedHit(x: Float, y: Float, w: Float, h: Float, clipY: Float, clipH: Float, action: () -> Unit) {
        val top = maxOf(y, clipY)
        val bottom = minOf(y + h, clipY + clipH)
        if (bottom > top) hit(x, top, w, bottom - top, action)
    }

    private fun hovered(x: Float, y: Float, w: Float, h: Float) =
        mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h

    private fun show(next: Tab) {
        if (tab == next) return
        tab = next
        scroll = 0f
    }

    private fun select(row: Int) {
        selected = row
        scroll = 0f
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            val x = event.x().toFloat() / zoom
            val y = event.y().toFloat() / zoom
            hits.firstOrNull { it.contains(x, y) }?.let {
                it.action()
                return true
            }
        }
        return super.mouseClicked(event, doubleClick)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        scroll = (scroll - scrollY.toFloat() * 16f).coerceIn(0f, scrollMax)
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        when (event.input()) {
            InputConstants.KEY_TAB, InputConstants.KEY_LEFT, InputConstants.KEY_RIGHT -> show(Tab.entries[1 - tab.ordinal])
            InputConstants.KEY_UP -> if (tab == Tab.RUN) select((selected - 1).coerceAtLeast(0))
            InputConstants.KEY_DOWN -> if (tab == Tab.RUN) select(selected + 1)
            else -> return super.keyPressed(event)
        }
        return true
    }

    private fun tween(key: String, target: Float, ms: Int, easing: Easing = Easing.STANDARD): Float {
        val tween = tweens.getOrPut(key) { Animatable(0f) }
        tween.animateTo(target, ms, easing)
        return tween.value
    }

    private fun spring(key: String, target: Float): Float {
        val spring = springs.getOrPut(key) { Spring(target) }
        spring.springTo(target)
        return spring.value
    }

    private companion object {
        const val PANEL_W = 500f
        const val PANEL_H = 336f
        const val RADIUS = 22f
        const val PAD = 14f
        const val HEADER = 44f
    }
}

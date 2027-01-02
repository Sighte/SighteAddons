package sighteaddons.ui

import com.mojang.blaze3d.Blaze3D
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.blackaddons.blackskija.api.Skija
import sighteaddons.BloodCamp
import sighteaddons.ClearScore
import sighteaddons.Config
import sighteaddons.RunLog
import sighteaddons.RunRecord
import sighteaddons.RunStore
import sighteaddons.RunSummary
import sighteaddons.SighteAddons
import sighteaddons.chat.ChatStyle
import sighteaddons.ui.motion.Animatable
import sighteaddons.ui.motion.Clock
import sighteaddons.ui.motion.Easing
import sighteaddons.ui.motion.Motion
import sighteaddons.ui.motion.Spring
import sighteaddons.ui.sk.Sk
import sighteaddons.ui.sk.SkScreen
import sighteaddons.ui.sk.Type
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** `/sa`: the map of a run with everybody's route and points, the solo clears, the runs before it, and the settings. */
internal class SighteScreen(private var tab: Tab = Tab.RUN) : SkScreen(Component.literal("Sighte Addons")) {
    enum class Tab(val label: String) { RUN("Run"), SOLO("Solo"), HISTORY("History"), SETTINGS("Settings") }

    /** Something to click, collected while drawing so the two can never disagree about where it is. */
    private class Hit(val x: Float, val y: Float, val w: Float, val h: Float, val action: () -> Unit) {
        fun contains(px: Float, py: Float) = px >= x && px < x + w && py >= y && py < y + h
    }

    private class Setting(val title: String, val caption: String, val get: () -> Boolean, val set: (Boolean) -> Unit)

    private val settings = listOf(
        Setting("Run summary", "Print everybody's score in chat when a run ends", { Config.summary }, { Config.summary = it }),
        Setting("Secrets from other mods", "Take the counts that ADM, NoammAddons, Odin and others print after a run. Without them it is an estimate, marked ~", { Config.otherMods }, { Config.otherMods = it }),
        Setting("Tell the party", "Send one message to party chat after a run: clear time, map score and everybody's score", { Config.partyNote }, { Config.partyNote = it }),
        Setting("Reduce motion", "Show changes at once instead of moving them", { Config.reduceMotion }, {
            Config.reduceMotion = it
            Motion.reduceMotion = it
        }),
        Setting("Debug file", "Write each run to a file without names, for you to share by hand", { Config.debugFile }, { Config.debugFile = it }),
    )

    private val kept = RunStore.runs
    private val solos = RunStore.solos

    /** What the open run can be stepped through: the solo clears or all others, whichever it is from. */
    private var runs = if (RunStore.latest?.solo == true) solos else kept
    private var index = 0

    /** The floor whose solo clears are listed. */
    private var floor = solos.firstOrNull()?.floor
    private var map: RunMap? = null

    /** The player singled out, by name, and the room pinned with a click. */
    private var player: String? = null
    private var pinned: RunRecord.Room? = null

    /** The moment the map shows, in ticks. */
    private var moment = 0f
    private var speed = 0f
    private var lastMs = 0.0
    private var scrubbing = false

    /** Whether the list of replay speeds is open. */
    private var choosingSpeed = false

    private val hits = ArrayList<Hit>()
    private val stamps = HashMap<RunRecord, RunStamp>()
    private val tweens = HashMap<String, Animatable>()
    private val springs = HashMap<String, Spring>()
    private var scroll = 0f
    private var scrollMax = 0f
    private var trackX = 0f
    private var trackW = 1f

    init {
        Motion.reduceMotion = Config.reduceMotion
        show(0)
    }

    override val backdrop get() = Backdrop.BLUR
    override val backdropDimTop get() = 0x66100D0A
    override val backdropDimBottom get() = 0x80100D0A.toInt()

    /** One size, scaled to the window whatever the GUI scale. */
    private val zoom get() = minOf(viewW / (PANEL_W + 20f), viewH / (PANEL_H + 16f), maxOf(guiScale.toFloat(), viewH / 540f))
    private val mouseX get() = pointerX / zoom
    private val mouseY get() = pointerY / zoom

    override fun removed() {
        map?.release()
        super.removed()
    }

    // --- drawing ---------------------------------------------------------------------------------

    override fun content() {
        hits.clear()
        advance()
        val x = (viewW / zoom - PANEL_W) / 2
        val y = (viewH / zoom - PANEL_H) / 2
        Sk.push()
        Sk.scale(zoom)
        Sk.shadow(x, y, PANEL_W, PANEL_H, 0x80000000.toInt(), RADIUS, blur = 30f, dy = 10f)
        Sk.fill(x, y, PANEL_W, PANEL_H, Look.GROUND, RADIUS)
        if (tab == Tab.RUN && map != null) {
            // The map lies lower than the scores next to it.
            val split = PAD + MAP + GUTTER / 2
            Sk.fill(x, y, split, PANEL_H, Look.WELL, RADIUS)
            Sk.fill(x + split - RADIUS, y, RADIUS, PANEL_H, Look.WELL)
        }
        Sk.border(x, y, PANEL_W, PANEL_H, Look.LINE, RADIUS)
        tabs(x, y)
        val top = y + HEADER
        val h = PANEL_H - HEADER - PAD
        when (tab) {
            Tab.RUN -> map?.let { run(it, x + PAD, y, top, h) } ?: empty(x, top, h)
            Tab.SOLO -> if (solos.isEmpty()) {
                empty(x, top, h, "No solo clear yet", "Reach 300 score alone in a dungeon, with a mod that announces it, like Odin or NoammAddons.")
            } else {
                solo(x + PAD, y, top, h)
            }
            Tab.HISTORY -> if (kept.isEmpty()) empty(x, top, h) else history(x + PAD, y, top, h)
            Tab.SETTINGS -> settings(x + PAD, y, top, h)
        }
        Sk.pop()
    }

    private fun tabs(x: Float, y: Float) {
        var right = x + PANEL_W - PAD
        for (entry in Tab.entries.reversed()) {
            val w = Sk.width(entry.label, 11f, Type.SEMIBOLD)
            val over = hovered(right - w - 8f, y + 8f, w + 16f, 28f)
            Look.text(entry.label, right - w, y + 8f, 28f, 11f, if (entry == tab || over) Look.TEXT else Look.FAINT, Type.SEMIBOLD)
            if (entry == tab) Sk.fill(right - w, y + 32f, w, 2f, Look.TORCH, 1f)
            hit(right - w - 8f, y + 8f, w + 16f, 28f) { open(entry) }
            right -= w + 20f
        }
    }

    private fun empty(x: Float, top: Float, h: Float, title: String = "No run yet", hint: String = "Play a Catacombs run and its map shows up here.") {
        Look.textCentre(title, x + PANEL_W / 2, top + h / 2 - 24f, 20f, 18f, family = Type.SEMIBOLD)
        Look.textCentre(hint, x + PANEL_W / 2, top + h / 2, 16f, 11f, Look.SOFT)
    }

    // --- the run ---------------------------------------------------------------------------------

    private fun run(map: RunMap, x: Float, y: Float, top: Float, h: Float) {
        val run = map.run
        var at = Look.text(run.floor, x, y + 7f, 30f, 26f, family = Type.CONDENSED) + 9f
        at = Look.text(RunSummary.time(run.clearTime ?: run.ticks), at, y + 7f, 30f, 26f, if (run.clearTime != null) Look.TORCH else Look.FAINT, Type.CONDENSED) + 12f
        val facts = listOfNotNull(
            if (run.solo) "solo clear" else if (run.clearTime != null) "clear" else null,
            "${run.roomsCleared} rooms", run.floorSecrets?.let { "$it secrets" }, if (run.late) "joined late" else null, if (run.finished || run.solo) null else "left early",
        )
        for (fact in facts) at = Look.text(fact, at, y + 8f, 30f, 10.5f, Look.SOFT) + 10f
        run.mapScore?.let { score ->
            at = Look.text("Map:", at, y + 8f, 30f, 10.5f, Look.SOFT) + 3f
            at = Look.text(score.grade.label, at, y + 8f, 30f, 10.5f, 0xFF000000.toInt() or score.grade.colour, Type.SEMIBOLD) + 3f
            Look.text(score.figures, at, y + 8f, 30f, 10.5f, family = Type.SEMIBOLD)
        }
        stepper(x + MAP + GUTTER, y)

        val bar = top + MAP + 8f
        val menuX = x + MAP - SPEEDS_W
        val menuY = bar - 5f - SPEEDS_H
        if (choosingSpeed) speedHits(menuX, menuY)
        map.layout(x, top, MAP)
        val pointed = if (scrubbing || choosingSpeed && hovered(menuX, menuY, SPEEDS_W, SPEEDS_H)) null else map.roomAt(mouseX, mouseY)
        val focus = pointed ?: pinned
        val row = run.rows.firstOrNull { it.name == player }
        map.draw(moment, row, focus)
        hit(x, top, MAP, MAP) {
            pinned = map.roomAt(mouseX, mouseY).takeIf { it !== pinned }
            scroll = 0f
        }
        timeline(map, x, bar)
        if (choosingSpeed) speeds(run, menuX, menuY)

        val right = x + MAP + GUTTER
        val w = PANEL_W - PAD * 2 - MAP - GUTTER
        var line = top
        for (each in run.clearers) {
            clearer(run, each, map.colour(each.name), right, line, w)
            line += ROW
        }
        run.camp?.let {
            line += 5f
            camp(run, it, map.colour(it.name), right, line, w)
            line += CAMP
        }
        line += 10f
        val left = top + h - line
        when {
            focus != null -> room(map, focus, right, line, w, left)
            row != null -> player(run, row, right, line, w, left)
            else -> rooms(map, right, line, w, left)
        }
    }

    /** Which of the kept runs this is, with the way to its neighbours. */
    private fun stepper(x: Float, y: Float) {
        val run = runs[index]
        val end = Look.text(WHEN.format(Instant.ofEpochMilli(run.startedAt)), x + 20f, y + 8f, 28f, 10.5f, Look.SOFT)
        arrow(x, y + 15f, back = true, enabled = index < runs.lastIndex) { show(index + 1) }
        arrow(end + 6f, y + 15f, back = false, enabled = index > 0) { show(index - 1) }
    }

    private fun arrow(x: Float, y: Float, back: Boolean, enabled: Boolean, action: () -> Unit) {
        val size = 14f
        val colour = Sk.color(if (!enabled) Look.LINE else if (hovered(x, y, size, size)) Look.TEXT else Look.SOFT)
        val tip = if (back) x + 5f else x + 9f
        val tail = if (back) x + 9f else x + 5f
        Skija.line(tail, y + 3f, tip, y + 7f, 1.6f, colour)
        Skija.line(tip, y + 7f, tail, y + 11f, 1.6f, colour)
        if (enabled) hit(x - 3f, y - 5f, size + 6f, size + 10f, action)
    }

    /** The score, the disc that is this player on the map, and a bar as long as the points: rooms, secrets, and crypts, Mimic and Prince. */
    private fun clearer(run: RunRecord, row: ClearScore.Row, colour: Int, x: Float, y: Float, w: Float) {
        backing(row, x, y, w, ROW - 2f)
        Look.textRight(RunSummary.score(row.score), x + SCORE, y, ROW - 2f, 23f, family = Type.CONDENSED)
        val taken = title(row, row.dungeonClass, colour, x, y + 4f, crown = row === run.clearers.first() && run.best > 0)
        val facts = listOfNotNull(
            RunSummary.rooms(row), RunSummary.secrets(row),
            if (row.deaths == 0) null else if (row.deaths == 1) "1 death" else "${row.deaths} deaths",
            row.bloodSeconds?.let { "%.1fs camp".format(Locale.ROOT, it) },
        )
        Look.textRight(Sk.fit(facts.joinToString(", "), x + w - 18f - taken, 9.5f), x + w - 8f, y + 4f, 14f, 9.5f, Look.SOFT)
        val space = w - SCORE - 18f
        val full = if (run.best > 0) space / run.best.toFloat() else 0f
        val grow = tween("grow", 1f, 600, Easing.ENTRANCE)
        var from = x + SCORE + 10f
        Sk.fill(from, y + 23.5f, space, 5f, Look.alpha(Look.LINE, 0.6f), 1.5f)
        val parts = listOf(
            row.rooms.sumOf { it.points } to 1f, (row.secrets ?: 0.0) * ClearScore.SECRET to 0.6f, row.bonus to 0.35f,
        )
        for ((points, strength) in parts) {
            val length = points.toFloat() * full * grow
            Sk.fill(from, y + 23.5f, length - 1f, 5f, Look.mix(Look.GROUND, colour, strength), 1.5f)
            from += length
        }
    }

    /** The player's disc, name and [what] they are. Returns where it ends. */
    private fun title(row: ClearScore.Row, what: String, colour: Int, x: Float, y: Float, crown: Boolean = false): Float {
        val disc = x + SCORE + 16f
        Skija.circle(disc, y + 7f, 6f, Sk.color(colour))
        Look.textCentre(row.dungeonClass.take(1), disc, y, 14f, 8.5f, Look.WELL, Type.CONDENSED)
        var end = Look.text(Sk.fit(row.name, 130f, 12.5f, Type.SEMIBOLD), disc + 11f, y, 14f, 12.5f, family = Type.SEMIBOLD)
        if (crown) {
            Look.crown(end + 6f, y + 3f)
            end += 16f
        }
        return Look.text(what, end + 6f, y + 0.5f, 14f, 9.5f, colour)
    }

    /** The Mage is not in the ranking: no rooms, no bar, only how long blood took. */
    private fun camp(run: RunRecord, row: ClearScore.Row, colour: Int, x: Float, y: Float, w: Float) {
        val on = tween("row.${row.name}", if (player == row.name) 1f else if (hovered(x, y, w, CAMP)) 0.5f else 0f, Motion.FAST)
        Sk.fill(x, y, w, CAMP, Look.mix(Look.BLOOD_GROUND, Look.BLOOD, on * 0.14f), 6f)
        hit(x, y, w, CAMP) { choose(row.name) }
        val seconds = row.bloodSeconds
        title(row, "${row.dungeonClass}, blood camp only", colour, x, y + 7f)
        Look.textRight(RunSummary.score(row.score), x + SCORE, y, CAMP, 23f, if (row.score == null) Look.FAINT else Look.TEXT, Type.CONDENSED)
        val barX = x + SCORE + 10f
        if (seconds == null) {
            Look.text(if (run.late) "Joined after blood was opened, so there is no score." else "Blood was never finished, so there is no score.", barX, y + 27f, 14f, 10f, Look.SOFT)
            return
        }
        val grade = BloodCamp.grade(seconds)
        Look.textRight("%.1fs".format(Locale.ROOT, seconds), x + w - 8f, y + 5f, 18f, 16f, Look.TEXT, Type.CONDENSED)

        // The scale runs past both ends, so a record and a disaster still have somewhere to be.
        val from = BloodCamp.BEST_SECONDS - 2
        val span = BloodCamp.KICK_SECONDS + 3 - from
        val barW = w - SCORE - 18f
        fun place(at: Double) = barX + ((at - from) / span).toFloat().coerceIn(0f, 1f) * barW
        var start = from
        for (step in BloodCamp.GRADES + BloodCamp.Grade(BloodCamp.KICK, from + span)) {
            val here = step.label == grade
            val tone = 0xFF000000.toInt() or RunSummary.gradeColour(step.label)
            val left = place(start)
            val width = place(step.until) - left - 1f
            Sk.fill(left, y + 28f, width, 5f, Look.mix(Look.BLOOD_GROUND, tone, if (here) 1f else 0.38f), 1.5f)
            Look.textCentre(step.label, left + width / 2, y + 36f, 11f, 9f, if (here) tone else Look.FAINT, if (here) Type.SEMIBOLD else Type.REGULAR)
            start = step.until
        }
        val mark = place(seconds)
        Sk.fill(mark - 2f, y + 24.5f, 4f, 12f, Look.BLOOD_GROUND, 2f)
        Sk.fill(mark - 1f, y + 25.5f, 2f, 10f, Look.TEXT, 1f)
    }

    private fun backing(row: ClearScore.Row, x: Float, y: Float, w: Float, h: Float) {
        val on = tween("row.${row.name}", if (player == row.name) 1f else if (hovered(x, y, w, h)) 0.5f else 0f, Motion.FAST)
        if (on > 0f) Sk.fill(x, y, w, h, Look.alpha(Look.LINE, on * 0.75f), 5f)
        hit(x, y, w, h) { choose(row.name) }
    }

    // --- the table below the scores ----------------------------------------------------------------

    /** One line of it: a name, up to two muted columns and the points. [parts] are who shares it, in place of [second]. */
    private class Line(val label: String, val first: String, val second: String, val points: String, val colour: Int = Look.TEXT, val parts: List<Pair<Int, Double>> = emptyList(), val action: (() -> Unit)? = null)

    private fun table(title: String, first: String, second: String, lines: List<Line>, x: Float, y: Float, w: Float, h: Float, scrolls: Boolean = true) {
        Look.text(Sk.fit(title, w - 170f, 11f, Type.SEMIBOLD), x, y, 15f, 11f, family = Type.SEMIBOLD)
        val columns = floatArrayOf(x + w - 104f, x + w - 54f, x + w - 8f)
        Look.textRight(first, columns[0], y, 15f, 9f, Look.FAINT)
        Look.textRight(second, columns[1], y, 15f, 9f, Look.FAINT)
        Look.textRight("Points", columns[2], y, 15f, 9f, Look.FAINT)
        Sk.fill(x, y + 17f, w, 1f, Look.LINE)
        val top = y + 19f
        val view = h - 19f
        // A room is often only pointed at in passing, and the list behind it keeps its place.
        if (scrolls) scrollable(lines.size * LINE, view)
        val offset = if (scrolls) scroll else 0f
        Sk.clip(x, top, w, view)
        lines.forEachIndexed { i, line ->
            val at = top + i * LINE - offset
            if (at + LINE < top || at > top + view) return@forEachIndexed
            if (line.action != null) {
                if (hovered(x, at, w, LINE) && mouseY in top..top + view) Sk.fill(x, at, w, LINE, Look.RAISED, 3f)
                clippedHit(x, at, w, LINE, top, view, line.action)
            }
            Look.text(Sk.fit(line.label, w - 150f, 10f), x + 3f, at, LINE, 10f, line.colour)
            Look.textRight(line.first, columns[0], at, LINE, 11f, Look.SOFT, Type.CONDENSED)
            Look.textRight(line.second, columns[1], at, LINE, 11f, Look.SOFT, Type.CONDENSED)
            var part = columns[1] - PARTS
            for ((colour, share) in line.parts) {
                val width = share.toFloat() * PARTS
                Sk.fill(part, at + LINE / 2 - 2.5f, width - 1f, 5f, colour, 1.5f)
                part += width
            }
            Look.textRight(line.points, columns[2], at, LINE, 11f, if (line.points == NOTHING) Look.FAINT else Look.TEXT, Type.CONDENSED)
        }
        Sk.unclip()
        if (scrolls) scrollbar(x + w + 3f, top, view)
    }

    private fun rooms(map: RunMap, x: Float, y: Float, w: Float, h: Float) {
        val rooms = map.run.rooms.filter { it.score.worth > 0.0 }.sortedBy { it.clearedAt ?: Int.MAX_VALUE }
        table("Rooms in the order they were cleared", "Cleared", "By", rooms.map { room ->
            Line(
                room.label, room.clearedAt?.let(RunSummary::time) ?: NOTHING, "",
                if (room.score.cleared) points(room.score.worth) else NOTHING, if (room.score.cleared) Look.TEXT else Look.FAINT,
                map.run.shares(room).let { shares -> map.run.players.mapNotNull { each -> shares[each.name]?.let { map.colour(each.name) to it } } },
            ) { pinned = room; scroll = 0f }
        }, x, y, w, h)
    }

    private fun room(map: RunMap, room: RunRecord.Room, x: Float, y: Float, w: Float, h: Float) {
        val run = map.run
        val lines = run.players.filter { (room.score.allTicks[it.name] ?: 0) > 0 }
            .sortedByDescending { room.score.clearTicks[it.name] ?: 0 }
            .map { each ->
                val before = room.score.clearTicks[each.name] ?: 0
                Line(
                    each.name, RunSummary.time(before), RunSummary.time((room.score.allTicks[each.name] ?: 0) - before),
                    run.points(room, each.name)?.let(::points) ?: NOTHING, map.colour(each.name),
                )
            }
        val worth = if (room.score.cleared && room.score.worth > 0.0) ", worth ${points(room.score.worth)}" else ""
        val found = when {
            room.score.maxSecrets == 0 -> ""
            room.secretsAt.isEmpty() && room.score.secrets == 0 -> ", ${room.score.maxSecrets} secrets, counter never seen"
            else -> ", ${room.secretsAt.lastOrNull()?.found ?: room.score.secrets} of ${room.score.maxSecrets} secrets"
        }
        val solved = run.shares(room).keys.singleOrNull()?.takeIf { room.score.solvedBy.isNotEmpty() }?.let { ", solved by $it" }.orEmpty()
        table(room.label, "Until clear", "After", lines, x, y, w, h - 18f, scrolls = false)
        val state = when {
            room.preCleared && lines.isEmpty() -> "Already cleared, and nobody was seen in here$found"
            room.preCleared -> "Already cleared when somebody first came by$found"
            room.clearedAt != null -> "Cleared at ${RunSummary.time(room.clearedAt)}$solved$worth$found"
            room.score.worth <= 0.0 -> "Nothing to clear here"
            else -> "Not cleared$found"
        }
        Look.text(Sk.fit(state, w, 9.5f), x + 3f, minOf(y + 24f + lines.size * LINE, y + h - 14f), 14f, 9.5f, Look.SOFT)
    }

    private fun player(run: RunRecord, row: ClearScore.Row, x: Float, y: Float, w: Float, h: Float) {
        val lines = ArrayList<Line>()
        if (row.campOnly) {
            lines.add(Line("Blood camp", row.bloodSeconds?.let { "%.1fs".format(Locale.ROOT, it) } ?: NOTHING, "", row.score?.let(::points) ?: NOTHING))
        } else {
            row.bloodSeconds?.let { lines.add(Line("Blood camp", "%.1fs".format(Locale.ROOT, it), "", points(BloodCamp.points(it)))) }
            val sure = if (row.secrets == null) "Secrets, no mod printed a count" else if (row.secretsExact) "Secrets" else if (row.secretsGuessed) "Secrets, estimated" else "Secrets, what the others left"
            lines.add(Line(sure, "", RunSummary.count(row), row.secrets?.let { points(it * ClearScore.SECRET) } ?: NOTHING))
            if (row.crypts > 0.0) lines.add(Line("Crypts", "", "%.1f".format(Locale.ROOT, row.crypts), points(row.crypts * ClearScore.SECRET)))
            for ((kill, share) in row.kills) lines.add(Line(kill.label, "", if (share < 0.995) "${Math.round(share * 100)}%" else "", points(kill.worth * share)))
        }
        val visited = run.rooms.filter { (it.score.allTicks[row.name] ?: 0) >= ClearScore.MIN_TICKS || run.points(it, row.name) != null }
        fun earned(room: RunRecord.Room) = run.points(room, row.name) ?: 0.0
        for (room in visited.sortedWith(compareByDescending<RunRecord.Room> { earned(it) }.thenByDescending { it.score.allTicks[row.name] ?: 0 })) {
            val got = earned(room)
            lines.add(
                Line(
                    room.label, RunSummary.time(room.score.allTicks[row.name] ?: 0),
                    if (got > 0.0) "${Math.round(got / room.score.worth * 100)}%" else "",
                    if (got > 0.0) points(got) else NOTHING, if (got > 0.0) Look.TEXT else Look.SOFT,
                ) { pinned = room; scroll = 0f },
            )
        }
        table(if (row.campOnly) "Where ${row.name} was" else "What ${row.name} got points for", "Time", if (row.campOnly) "" else "Share", lines, x, y, w, h)
    }

    // --- the timeline ----------------------------------------------------------------------------

    private fun timeline(map: RunMap, x: Float, y: Float) {
        val run = map.run
        val h = 22f
        val playing = speed > 0f
        val over = hovered(x, y, h, h)
        Skija.circle(x + h / 2, y + h / 2, h / 2, Sk.color(if (over) Look.TORCH else Look.LINE))
        val ink = if (over) Look.WELL else Look.TEXT
        if (playing) {
            Sk.fill(x + 7.5f, y + 7f, 2.6f, 8f, ink)
            Sk.fill(x + 12f, y + 7f, 2.6f, 8f, ink)
        } else {
            Skija.polygon(floatArrayOf(x + 8.5f, y + 6.5f, x + 15.5f, y + 11f, x + 8.5f, y + 15.5f), Sk.color(ink), 0f)
        }
        hit(x, y, h, h) { play() }

        trackX = x + h + 10f
        trackW = MAP - h - 10f - 34f - SPEED_W - 6f
        val middle = y + h / 2
        fun place(tick: Float) = trackX + (tick / run.clearTicks).coerceIn(0f, 1f) * trackW
        Sk.fill(trackX, middle - 1.5f, trackW, 3f, Look.LINE, 1.5f)
        Sk.fill(trackX, middle - 1.5f, place(moment) - trackX, 3f, Look.FAINT, 1.5f)
        val from = run.bloodOpenAt?.toFloat()
        if (from != null) {
            val to = (run.bloodDoneAt ?: run.clearTicks).toFloat()
            Sk.fill(place(from), middle - 1.5f, place(to) - place(from), 3f, Look.mix(Look.WELL, Look.BLOOD, 0.4f))
            Sk.fill(place(from), middle - 1.5f, place(minOf(to, moment)) - place(from), 3f, Look.BLOOD)
        }
        val now = place(moment)
        for (room in run.rooms) {
            val at = room.clearedAt?.toFloat() ?: continue
            Sk.fill(place(at) - 0.5f, middle - 7f, 1f, 4f, if (at <= moment) Look.SOFT else Look.LINE)
        }
        for (death in run.deaths) {
            if (death.at > run.clearTicks) continue
            val at = place(death.at.toFloat())
            val colour = Sk.color(map.colour(death.player))
            Skija.line(at - 2f, middle + 4f, at + 2f, middle + 8f, 1.2f, colour)
            Skija.line(at + 2f, middle + 4f, at - 2f, middle + 8f, 1.2f, colour)
        }
        run.reached?.let {
            val at = place(it.at.toFloat())
            Sk.fill(at - 0.75f, middle - 8f, 1.5f, 16f, Look.TORCH, 0.7f)
            Look.textCentre("300", at, middle + 8f, 10f, 8.5f, Look.TORCH, Type.SEMIBOLD)
        }
        Sk.fill(now - 3f, middle - 7.5f, 6f, 15f, Look.WELL, 3f)
        Sk.fill(now - 1.5f, middle - 6f, 3f, 12f, Look.TEXT, 1.5f)
        val chip = x + MAP - SPEED_W
        Look.textRight(RunSummary.time(moment.toInt()), chip - 6f, y, h, 13f, family = Type.CONDENSED)
        val lit = choosingSpeed || hovered(chip, y, SPEED_W, h)
        Sk.fill(chip, y + 2f, SPEED_W, h - 4f, if (lit) Look.LINE else Look.RAISED, 5f)
        Look.textCentre(times(Config.replaySpeed), chip + SPEED_W / 2, y, h, 12f, if (lit) Look.TEXT else Look.SOFT, Type.CONDENSED)
        hit(chip, y, SPEED_W, h) { choosingSpeed = !choosingSpeed }
        hit(trackX - 5f, y, trackW + 10f, h) {
            scrubbing = true
            scrub()
        }
    }

    /** Taken before the map's, which lies under the list. A click next to the list only closes it. */
    private fun speedHits(x: Float, y: Float) {
        for ((i, each) in Config.REPLAY_SPEEDS.withIndex()) hit(x, y + SPEEDS_PAD + i * SPEED_H, SPEEDS_W, SPEED_H) { pace(each) }
        hit(-FAR, -FAR, FAR * 2, FAR * 2) { choosingSpeed = false }
    }

    /** The replay speeds, each with how long this run takes at it. */
    private fun speeds(run: RunRecord, x: Float, y: Float) {
        Sk.shadow(x, y, SPEEDS_W, SPEEDS_H, 0x99000000.toInt(), 7f, blur = 14f, dy = 4f)
        Sk.fill(x, y, SPEEDS_W, SPEEDS_H, Look.RAISED, 7f)
        Sk.border(x, y, SPEEDS_W, SPEEDS_H, Look.LINE, 7f)
        for ((i, each) in Config.REPLAY_SPEEDS.withIndex()) {
            val at = y + SPEEDS_PAD + i * SPEED_H
            if (hovered(x, at, SPEEDS_W, SPEED_H)) Sk.fill(x + 4f, at, SPEEDS_W - 8f, SPEED_H, Look.LINE, 4f)
            val chosen = each == Config.replaySpeed
            val end = Look.text(times(each), x + 11f, at, SPEED_H, 13f, if (chosen) Look.TORCH else Look.TEXT, Type.CONDENSED)
            if (each == 1) Look.text("Original speed", end + 7f, at, SPEED_H, 10f, Look.SOFT)
            Look.textRight(RunSummary.time(run.clearTicks / each), x + SPEEDS_W - 11f, at, SPEED_H, 12f, Look.SOFT, Type.CONDENSED)
        }
    }

    /** Sets the replay speed, at once if one is running. Opening a run still draws its routes in quickly. */
    private fun pace(times: Int) {
        if (speed == Config.replaySpeed.toFloat()) speed = times.toFloat()
        Config.replaySpeed = times
        Config.save()
        choosingSpeed = false
    }

    private fun scrub() {
        speed = 0f
        val run = map?.run ?: return
        moment = ((mouseX - trackX) / trackW).coerceIn(0f, 1f) * run.clearTicks
    }

    private fun play() {
        val run = map?.run ?: return
        if (speed > 0f) {
            speed = 0f
            return
        }
        if (moment >= run.clearTicks) moment = 0f
        speed = Config.replaySpeed.toFloat()
    }

    private fun advance() {
        val passed = (Clock.nowMs - lastMs).coerceIn(0.0, 250.0)
        lastMs = Clock.nowMs
        if (scrubbing) scrub()
        if (speed <= 0f) return
        val end = map?.run?.clearTicks?.toFloat() ?: return
        moment = (moment + (passed / 50.0 * speed).toFloat()).coerceAtMost(end)
        if (moment >= end) speed = 0f
    }

    // --- solo ------------------------------------------------------------------------------------

    /** The fastest clear of each floor on the left, and all of the chosen one's on the right, fastest first. */
    private fun solo(x: Float, y: Float, top: Float, h: Float) {
        Look.text("Solo clears", x, y + 7f, 30f, 18f, family = Type.SEMIBOLD)
        val floors = solos.groupBy { it.floor }.toSortedMap(compareByDescending<String> { it.firstOrNull() == 'M' }.thenByDescending { it })
        Look.textRight("Best", x + FLOORS, top, 16f, 9.5f, Look.FAINT)
        Sk.fill(x, top + 18f, FLOORS + 8f, 1f, Look.LINE)
        // Fourteen floors at most, and they always fit.
        val tileH = minOf(44f, (h - 22f) / floors.size)
        floors.entries.forEachIndexed { i, (name, clears) ->
            val at = top + 22f + i * tileH
            val on = tween("floor.$name", if (name == floor) 1f else if (hovered(x, at, FLOORS + 8f, tileH)) 0.5f else 0f, Motion.FAST)
            if (on > 0f) Sk.fill(x, at, FLOORS + 8f, tileH - 2f, Look.alpha(Look.LINE, on * 0.75f), 5f)
            val end = Look.text(name, x + 8f, at, tileH - 2f, 20f, family = Type.CONDENSED)
            Look.text(if (clears.size == 1) "1 clear" else "${clears.size} clears", end + 8f, at + 1f, tileH - 2f, 9.5f, Look.SOFT)
            Look.textRight(RunSummary.time(clears.minOf { it.clearTime!! }), x + FLOORS, at, tileH - 2f, 20f, Look.TORCH, Type.CONDENSED)
            hit(x, at, FLOORS + 8f, tileH) {
                floor = name
                scroll = 0f
            }
        }

        val clears = floors[floor].orEmpty().sortedBy { it.clearTime }
        val left = x + FLOORS + 8f + GUTTER
        val right = x + PANEL_W - PAD * 2
        val w = right - left
        val columns = floatArrayOf(left + 96f, right - 154f, right - 102f, right - 56f, right - 8f)
        val mapAt = left + 214f
        listOf("Clear", "Score", "Rooms", "Secrets", "Deaths").forEachIndexed { i, head -> Look.textRight(head, columns[i], top, 16f, 9.5f, Look.FAINT) }
        Look.text("Map", mapAt, top, 16f, 9.5f, Look.FAINT)
        Sk.fill(left, top + 18f, w, 1f, Look.LINE)
        val from = top + 20f
        val view = h - 20f
        val rowH = 38f
        scrollable(clears.size * rowH, view)
        Sk.clip(left, from, w, view)
        clears.forEachIndexed { i, run ->
            val at = from + i * rowH - scroll
            if (at + rowH < from || at > from + view) return@forEachIndexed
            if (hovered(left, at, w, rowH) && mouseY in from..from + view) Sk.fill(left, at, w, rowH, Look.RAISED, 4f)
            stamps.getOrPut(run) { RunStamp(run) }.draw(left + 24f, at + 4f, rowH - 8f)
            Look.textRight("${i + 1}", left + 17f, at, rowH, 14f, if (i == 0) Look.TORCH else Look.FAINT, Type.CONDENSED)
            Look.textRight(RunSummary.time(run.clearTime!!), columns[0], at, rowH, 20f, if (i == 0) Look.TORCH else Look.TEXT, Type.CONDENSED)
            val behind = run.clearTime / 20 - clears.first().clearTime!! / 20
            if (i == 0) {
                Look.crown(columns[0] + 9f, at + 5f)
            } else {
                Look.text("+" + RunSummary.time(behind * 20), columns[0] + 9f, at + 4f, 15f, 12f, Look.SOFT, Type.CONDENSED)
            }
            Look.text(WHEN.format(Instant.ofEpochMilli(run.startedAt)), columns[0] + 9f, at + 19f, 13f, 9.5f, Look.FAINT)
            run.mapScore?.let { score ->
                Look.text(score.grade.label, mapAt, at, rowH, 10.5f, 0xFF000000.toInt() or score.grade.colour, Type.SEMIBOLD)
                Look.textRight(score.figures, mapAt + 80f, at, rowH, 14f, Look.SOFT, Type.CONDENSED)
            }
            val deaths = run.players.single().deaths
            val values = listOf(RunSummary.score(run.best), "${run.roomsCleared}", run.floorSecrets?.toString() ?: NOTHING, "$deaths")
            values.forEachIndexed { c, value ->
                Look.textRight(value, columns[c + 1], at, rowH, 14f, if (c == 3 && deaths == 0) Look.FAINT else Look.SOFT, Type.CONDENSED)
            }
            clippedHit(left, at, w, rowH, from, view) { show(solos, solos.indexOf(run)) }
        }
        Sk.unclip()
        scrollbar(right + 3f, from, view)
    }

    // --- history ---------------------------------------------------------------------------------

    private fun history(x: Float, y: Float, top: Float, h: Float) {
        Look.text("History", x, y + 7f, 30f, 18f, family = Type.SEMIBOLD)
        val w = PANEL_W - PAD * 2
        val columns = floatArrayOf(x + 194f, x + 330f, x + 381f, x + 452f, x + 529f, x + 568f)
        val mapAt = x + 212f
        val heads = listOf("Clear", "Rooms", "Secrets", "Your score", "Best clearer")
        heads.forEachIndexed { i, head -> Look.textRight(head, columns[i], top, 16f, 9.5f, Look.FAINT) }
        Look.text("Map", mapAt, top, 16f, 9.5f, Look.FAINT)
        Look.text("Blood camp", columns[5], top, 16f, 9.5f, Look.FAINT)
        Sk.fill(x, top + 18f, w, 1f, Look.LINE)
        val from = top + 20f
        val view = h - 20f
        val rowH = 38f
        scrollable(kept.size * rowH, view)
        Sk.clip(x, from, w, view)
        kept.forEachIndexed { i, run ->
            val at = from + i * rowH - scroll
            if (at + rowH < from || at > from + view) return@forEachIndexed
            if (hovered(x, at, w, rowH) && mouseY in from..from + view) Sk.fill(x, at, w, rowH, Look.RAISED, 4f)
            stamps.getOrPut(run) { RunStamp(run) }.draw(x + 6f, at + 4f, rowH - 8f)
            Look.text(run.floor, x + 48f, at, rowH, 18f, family = Type.CONDENSED)
            Look.text(WHEN.format(Instant.ofEpochMilli(run.startedAt)), x + 78f, at, rowH, 10.5f, Look.SOFT)
            val own = run.rows.firstOrNull { it.name == run.self }
            val values = listOf(
                "", "${run.roomsCleared}", run.floorSecrets?.toString() ?: NOTHING,
                own?.let { RunSummary.score(it.score) } ?: NOTHING, RunSummary.score(run.best),
            )
            values.forEachIndexed { c, value ->
                val best = c == 3 && own != null && !own.campOnly && own.score == run.best
                Look.textRight(value, columns[c], at, rowH, if (c == 3) 18f else 14f, if (best) Look.TORCH else if (c == 3) Look.TEXT else Look.SOFT, Type.CONDENSED)
            }
            val clear = run.clearTime
            Look.textRight(clear?.let(RunSummary::time) ?: NOTHING, columns[0], at + 4f, 17f, 14f, if (clear == null) Look.FAINT else Look.TORCH, Type.CONDENSED)
            Look.textRight(if (run.finished) "run ${RunSummary.time(run.ticks)}" else "left early", columns[0], at + 20f, 12f, 9.5f, Look.FAINT)
            run.mapScore?.let { score ->
                Look.text(score.grade.label, mapAt, at, rowH, 10.5f, 0xFF000000.toInt() or score.grade.colour, Type.SEMIBOLD)
                Look.textRight(score.figures, mapAt + 80f, at, rowH, 14f, Look.SOFT, Type.CONDENSED)
            }
            val camp = run.rows.firstOrNull { it.camper }?.takeIf { it.bloodSeconds != null }
            if (camp != null) {
                val seconds = camp.bloodSeconds!!
                val grade = BloodCamp.grade(seconds)
                val end = Look.text("%.1fs".format(Locale.ROOT, seconds), columns[5], at, rowH, 14f, Look.SOFT, Type.CONDENSED)
                val after = Look.text(grade, end + 6f, at, rowH, 11f, 0xFF000000.toInt() or RunSummary.gradeColour(grade), Type.SEMIBOLD)
                Look.text(Sk.fit(camp.name, x + w - after - 8f, 10f), after + 6f, at, rowH, 10f, Look.FAINT)
            }
            clippedHit(x, at, w, rowH, from, view) { show(kept, i) }
        }
        Sk.unclip()
        scrollbar(x + w + 3f, from, view)
    }

    // --- settings --------------------------------------------------------------------------------

    private fun settings(x: Float, y: Float, top: Float, h: Float) {
        Look.text("Settings", x, y + 7f, 30f, 18f, family = Type.SEMIBOLD)
        val w = PANEL_W - PAD * 2
        var at = top
        for (setting in settings) {
            setting(setting, x, at, w)
            at += SETTING
            // What the summary looks like belongs to the switch for it.
            if (setting === settings.first()) at += designs(x, at, w)
        }
        val right = button("Open debug folder", x, at + 8f, ::openFolder) + 8f
        RunStore.latest?.let { run ->
            button("Show the last run in chat", right, at + 8f) {
                onClose()
                RunSummary.print(run)
            }
        }
        Look.text("Sighte Addons ${SighteAddons.version()}", x, top + h - 14f, 14f, 9.5f, Look.FAINT)
    }

    private fun setting(setting: Setting, x: Float, y: Float, w: Float) {
        if (hovered(x, y, w, SETTING)) Sk.fill(x - 8f, y, w + 16f, SETTING - 2f, Look.RAISED, 5f)
        if (setting !== settings.first()) Sk.fill(x, y - 1f, w, 1f, Look.alpha(Look.LINE, 0.6f))
        Look.text(setting.title, x, y + 6f, 15f, 12f, family = Type.SEMIBOLD)
        Look.text(Sk.fit(setting.caption, w - 70f, 10f), x, y + 21f, 14f, 10f, Look.SOFT)
        Look.switch(x + w - Look.SWITCH_W, y + (SETTING - 2f - Look.SWITCH_H) / 2, spring(setting.title, if (setting.get()) 1f else 0f))
        hit(x, y, w, SETTING) {
            setting.set(!setting.get())
            Config.save()
        }
    }

    /** A sketch of every chat design, to be picked with one click. Returns how high it is. */
    private fun designs(x: Float, y: Float, w: Float): Float {
        val gap = 8f
        val tileW = (w - gap * (ChatStyle.entries.size - 1)) / ChatStyle.entries.size
        val tileH = ChatPreview.H + 16f
        var shown = Config.chatStyle
        ChatStyle.entries.forEachIndexed { i, style ->
            val left = x + i * (tileW + gap)
            val chosen = style == Config.chatStyle
            val over = hovered(left, y, tileW, tileH + 18f)
            if (over) shown = style
            if (chosen) Sk.fill(left - 1.5f, y - 1.5f, tileW + 3f, tileH + 3f, Look.TORCH, 6.5f)
            Sk.fill(left, y, tileW, tileH, if (over && !chosen) Look.RAISED else Look.WELL, 5f)
            ChatPreview.draw(style, left + (tileW - ChatPreview.W) / 2, y + 8f)
            Look.textCentre(style.label, left + tileW / 2, y + tileH + 3f, 15f, 10.5f, if (chosen || over) Look.TEXT else Look.SOFT, Type.SEMIBOLD)
            hit(left, y, tileW, tileH + 18f) {
                Config.chatStyle = style
                Config.save()
            }
        }
        Look.text(Sk.fit(shown.caption, w, 10f), x, y + tileH + 20f, 14f, 10f, Look.SOFT)
        return tileH + 42f
    }

    /** Returns where it ends. */
    private fun button(label: String, x: Float, y: Float, action: () -> Unit): Float {
        val w = Sk.width(label, 11f, Type.SEMIBOLD) + 24f
        val over = hovered(x, y, w, 26f)
        Sk.fill(x, y, w, 26f, if (over) Look.TORCH else Look.LINE, 5f)
        Look.textCentre(label, x + w / 2, y, 26f, 11f, if (over) Look.WELL else Look.TEXT, Type.SEMIBOLD)
        hit(x, y, w, 26f, action)
        return x + w
    }

    private fun openFolder() {
        try {
            Files.createDirectories(RunLog.DIR)
            Blaze3D.openPath(RunLog.DIR)
        } catch (e: Exception) {
            SighteAddons.LOGGER.warn("Could not open {}", RunLog.DIR, e)
        }
    }

    // --- state -----------------------------------------------------------------------------------

    /** Opens a run out of one of the lists. */
    private fun show(list: List<RunRecord>, i: Int) {
        runs = list
        show(i)
        open(Tab.RUN)
    }

    /** Opens run [i] and draws its routes in once, from the first step to the last. */
    private fun show(i: Int) {
        val run = runs.getOrNull(i) ?: return
        map?.release()
        map = RunMap(run)
        index = i
        player = null
        pinned = null
        scroll = 0f
        lastMs = Clock.nowMs
        tweens.remove("grow")
        moment = if (Motion.reduceMotion) run.clearTicks.toFloat() else 0f
        speed = if (Motion.reduceMotion) 0f else run.clearTicks / REVEAL_TICKS
    }

    private fun open(next: Tab) {
        if (tab == next) return
        tab = next
        choosingSpeed = false
        scroll = 0f
    }

    private fun choose(name: String) {
        player = if (player == name) null else name
        pinned = null
        scroll = 0f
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

    private fun scrollable(content: Float, view: Float) {
        scrollMax = (content - view).coerceAtLeast(0f)
        scroll = scroll.coerceIn(0f, scrollMax)
    }

    private fun scrollbar(x: Float, y: Float, view: Float) {
        if (scrollMax <= 0f) return
        val thumb = view * view / (view + scrollMax)
        Sk.fill(x, y + (view - thumb) * scroll / scrollMax, 2.5f, thumb, Look.FAINT, 1.2f)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            hits.firstOrNull { it.contains(mouseX, mouseY) }?.let {
                it.action()
                return true
            }
        }
        return super.mouseClicked(event, doubleClick)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        scrubbing = false
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        scroll = (scroll - scrollY.toFloat() * 18f).coerceIn(0f, scrollMax)
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val key = event.input()
        if (choosingSpeed && key == InputConstants.KEY_ESCAPE) {
            choosingSpeed = false
            return true
        }
        if (key == InputConstants.KEY_TAB) {
            open(Tab.entries[(tab.ordinal + 1) % Tab.entries.size])
            return true
        }
        if (tab != Tab.RUN || map == null) return super.keyPressed(event)
        when (key) {
            InputConstants.KEY_LEFT -> if (index < runs.lastIndex) show(index + 1)
            InputConstants.KEY_RIGHT -> if (index > 0) show(index - 1)
            InputConstants.KEY_UP -> step(-1)
            InputConstants.KEY_DOWN -> step(1)
            InputConstants.KEY_SPACE -> play()
            in InputConstants.KEY_1..InputConstants.KEY_5 -> pace(Config.REPLAY_SPEEDS[key - InputConstants.KEY_1])
            else -> return super.keyPressed(event)
        }
        return true
    }

    /** Up and down go through the players, with everybody at once in between. */
    private fun step(by: Int) {
        val names = listOf(null) + (map?.run?.rows?.map { it.name } ?: return)
        player = names[Math.floorMod(names.indexOf(player) + by, names.size)]
        pinned = null
        scroll = 0f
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
        const val PANEL_W = 772f
        const val PANEL_H = 456f
        const val RADIUS = 10f
        const val PAD = 16f
        const val HEADER = 44f
        const val MAP = 366f
        const val GUTTER = 22f
        const val ROW = 37f
        const val CAMP = 52f
        const val LINE = 16f

        /** Where the best times of the solo clears end. */
        const val FLOORS = 158f

        /** Where the column of scores ends. */
        const val SCORE = 40f

        /** The bar of who shares a room. */
        const val PARTS = 34f
        const val SETTING = 44f

        const val NOTHING = "–"

        /** The button for the replay speed, and the list it opens. */
        const val SPEED_W = 28f
        const val SPEED_H = 20f
        const val SPEEDS_W = 146f
        const val SPEEDS_PAD = 5f
        val SPEEDS_H = Config.REPLAY_SPEEDS.size * SPEED_H + SPEEDS_PAD * 2

        /** Beyond any window. */
        const val FAR = 10_000f

        /** The routes draw in within a second and a bit, however long the run was. */
        const val REVEAL_TICKS = 24f

        val WHEN: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH).withZone(ZoneId.systemDefault())

        fun times(speed: Int) = "$speed×"

        fun points(value: Double) = "%.2f".format(Locale.ROOT, value)
    }
}

package sighteaddons

import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.TextColor
import java.util.Locale

/** A finished run, scored. What the chat prints and the screen shows. */
class RunResult(val floor: String, val ticks: Int, val roomsCleared: Int, val secrets: Int?, val rows: List<ClearScore.Row>) {
    val best = rows.maxOfOrNull { it.score ?: 0.0 } ?: 0.0
}

/** The end-of-run summary: one headline and one line per player, with the detail in the hover text. */
object RunSummary {
    /** Long enough for Hypixel's own block to have scrolled by and for other mods to have spoken. */
    private const val WAIT_TICKS = 50

    /** The longest a slow lookup may hold the summary back. */
    private const val WAIT_MAX_TICKS = 160
    private const val BAR = 20

    var last: RunResult? = null

    private var waited = -1

    val running get() = waited >= 0

    fun reset() {
        waited = -1
    }

    fun begin() {
        waited = 0
    }

    fun tick() {
        if (waited < 0) return
        waited++
        if (waited < WAIT_TICKS || (SecretApi.waiting && waited < WAIT_MAX_TICKS)) return
        finish()
    }

    /** Scores the run now and prints it. Also called when the player leaves while it is still waiting. */
    fun finish() {
        if (waited < 0) return
        waited = -1
        val result = score()
        last = result
        log(result)
        if (Config.summary) say(lines(result))
    }

    fun score(): RunResult {
        val rooms = RoomTracker.rooms()
        val members = PartyTracker.members()
        val known = HashMap<String, Int>()
        if (Config.otherMods) known.putAll(OtherMods.counts())
        SecretApi.counts()?.let(known::putAll)
        val rows = ClearScore.rows(
            ClearScore.Run(
                players = members.filter { it.dungeonClass.isNotEmpty() }
                    .map { ClearScore.Player(it.name, it.dungeonClass, it.deaths) },
                rooms = rooms.map { it.toScore() },
                bloodSeconds = BloodCamp.seconds,
                floorSecrets = PartyTracker.floorSecrets,
                knownSecrets = known,
            ),
        )
        return RunResult(
            DungeonSession.floor ?: "?", DungeonSession.runTicks,
            rooms.count { it.cleared && !it.preCleared }, PartyTracker.floorSecrets, rows,
        )
    }

    private fun log(result: RunResult) {
        if (!RunLog.enabled) return
        for (room in RoomTracker.rooms()) {
            val scored = room.toScore()
            RunLog.event(
                "result_room", "room" to room.label, "kind" to room.kind, "worth" to scored.worth,
                "cleared" to scored.cleared, "preCleared" to room.preCleared, "secrets" to scored.secrets,
                "before" to RunLog.aliased(room.before), "after" to RunLog.aliased(room.after),
            )
        }
        for (row in result.rows) {
            RunLog.event(
                "result_player", "player" to RunLog.alias(row.name), "class" to row.dungeonClass, "score" to row.score,
                "rooms" to row.rooms.size, "secrets" to row.secrets, "secretsExact" to row.secretsExact,
                "camper" to row.camper, "bloodSeconds" to row.bloodSeconds, "deaths" to row.deaths,
            )
        }
    }

    // --- the text --------------------------------------------------------------------------------

    fun time(ticks: Int): String = "%d:%02d".format(Locale.ROOT, ticks / 1200, ticks / 20 % 60)

    fun score(value: Double?): String = value?.let { "%.1f".format(Locale.ROOT, it) } ?: "–"

    fun secrets(row: ClearScore.Row): String =
        "${if (row.secretsExact) "" else "~"}${Math.round(row.secrets)} secrets"

    /** `8 rooms · 14 secrets`, or `blood 47.3s`. */
    fun detail(row: ClearScore.Row): String {
        val blood = row.bloodSeconds?.let { "blood %.1fs".format(Locale.ROOT, it) }
        val mage = row.camper && row.dungeonClass.equals("Mage", ignoreCase = true)
        if (mage) return blood ?: "blood not finished"
        val rooms = if (row.rooms.size == 1) "1 room" else "${row.rooms.size} rooms"
        return listOfNotNull(blood, rooms, secrets(row)).joinToString(" · ")
    }

    fun classColour(dungeonClass: String): Int = when (dungeonClass.lowercase()) {
        "archer" -> 0xFF9F0A
        "berserk" -> 0xFF453A
        "healer" -> 0xFF7AC6
        "mage" -> 0x64D2FF
        "tank" -> 0x30D158
        else -> 0xAEAEB2
    }

    fun lines(result: RunResult): List<Component> {
        val out = ArrayList<Component>()
        out.add(
            Component.empty()
                .append(text("Clear Score", 0xFFFFFF).withStyle(ChatFormatting.BOLD))
                .append(text("  ${result.floor}", 0x0A84FF).withStyle(ChatFormatting.BOLD))
                .append(text("  ${time(result.ticks)} · ${result.roomsCleared} rooms" + (result.secrets?.let { " · $it secrets" } ?: ""), GREY))
                .withStyle {
                    it.withClickEvent(ClickEvent.RunCommand("/sa"))
                        .withHoverEvent(HoverEvent.ShowText(text("Click for the full breakdown", GREY)))
                },
        )
        for (row in result.rows) out.add(line(row, result.best))
        return out
    }

    private fun line(row: ClearScore.Row, best: Double): Component {
        val colour = classColour(row.dungeonClass)
        val value = score(row.score).padStart(4, '0')
        val dim = if (row.score == null) 0 else value.length - score(row.score).length
        val filled = if (best <= 0.0) 0 else Math.round((row.score ?: 0.0) / best * BAR).toInt().coerceIn(0, BAR)
        val line = Component.empty()
            .append(text(" "))
            // The leading zero keeps the columns straight in a font without tabular spaces.
            .append(faint(value.take(dim)).withStyle(ChatFormatting.BOLD))
            .append(text(if (row.score == null) " –  " else value.drop(dim), 0xFFFFFF).withStyle(ChatFormatting.BOLD))
            .append(text(" "))
            .append(text("|".repeat(filled), colour))
            .append(faint("|".repeat(BAR - filled)))
            .append(text(" ${row.name}", colour))
            .append(text(" ${detail(row)}", GREY))
        if (row.deaths > 0) line.append(text(" ☠${row.deaths}", 0xFF453A))
        return line.withStyle { it.withHoverEvent(HoverEvent.ShowText(hover(row))) }
    }

    private fun hover(row: ClearScore.Row): Component {
        val out = text("${row.name}  ${row.dungeonClass}", classColour(row.dungeonClass)).withStyle(ChatFormatting.BOLD)
        if (row.camper && row.dungeonClass.equals("Mage", ignoreCase = true)) {
            return out.append(plain("\nScored on the blood camp alone: 44s is 12 points, 60s is 6.", GREY))
        }
        for (room in row.rooms.take(HOVER_ROOMS)) {
            out.append(plain("\n%.2f  ".format(Locale.ROOT, room.points), 0xFFFFFF)).append(plain(room.label, 0xD1D1D6))
            if (room.share < 0.995) out.append(plain("  %d%%".format(Locale.ROOT, Math.round(room.share * 100)), GREY))
        }
        if (row.rooms.size > HOVER_ROOMS) out.append(plain("\n+${row.rooms.size - HOVER_ROOMS} more", GREY))
        out.append(plain("\n%.2f  ".format(Locale.ROOT, row.secrets * ClearScore.SECRET), 0xFFFFFF)).append(plain(secrets(row), 0xD1D1D6))
        if (!row.secretsExact) out.append(plain("  estimated", GREY))
        return out
    }

    private const val HOVER_ROOMS = 12
    private const val GREY = 0xAEAEB2

    private fun text(text: String, rgb: Int = GREY): MutableComponent =
        Component.literal(text).withStyle { it.withColor(TextColor.fromRgb(rgb)) }

    private fun faint(text: String) = text(text, 0x48484A).withStyle { it.withoutShadow() }

    /** [text], but not inheriting a bold parent. */
    private fun plain(text: String, rgb: Int) = text(text, rgb).withStyle { it.withBold(false) }

    fun say(lines: List<Component>) {
        val chat = Minecraft.getInstance().gui.hud.chat
        lines.forEach(chat::addClientSystemMessage)
    }

    fun say(line: String) = say(listOf(text("Sighte Addons  ", 0xFFFFFF).append(text(line, GREY))))
}

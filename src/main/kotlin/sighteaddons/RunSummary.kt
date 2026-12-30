package sighteaddons

import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.TextColor
import java.util.Locale

/** The end-of-run summary: a line per clearer, and the Mage's camp on its own below them. */
object RunSummary {
    /** Long enough for Hypixel's own block to have scrolled by and for other mods to have spoken. */
    private const val WAIT_TICKS = 50

    /** The longest a slow lookup may hold the summary back. */
    private const val WAIT_MAX_TICKS = 160
    private const val BAR = 20
    private const val WORTH_KEEPING = 3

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
        if (result.rows.isEmpty()) return
        log(result)
        RunStore.add(result)
        if (Config.summary) say(lines(result))
    }

    /** A run left before its end is kept for the map as well, once there is something to see. */
    fun abandon() {
        val result = score(finished = false)
        log(result)
        if (result.rows.isNotEmpty() && result.roomsCleared >= WORTH_KEEPING) RunStore.add(result)
    }

    /** The run as it stands. */
    fun score(finished: Boolean = true): RunRecord {
        val members = PartyTracker.members().filter { it.dungeonClass.isNotEmpty() }
        val known = HashMap<String, Int>()
        if (Config.otherMods) known.putAll(OtherMods.counts())
        SecretApi.counts()?.let { known.putAll(SecretApi.plausible(it, PartyTracker.floorSecrets, members.size)) }
        // Tracking ends at the boss. A death in there says nothing about the clear.
        val end = members.maxOfOrNull { it.seenAt } ?: 0
        val deaths = PartyTracker.deaths().toList()
        return RunRecord(
            startedAt = System.currentTimeMillis() - DungeonSession.runTicks * 50L,
            floor = DungeonSession.floor ?: "?",
            finished = finished,
            late = DungeonSession.late,
            ticks = DungeonSession.runTicks,
            self = PartyTracker.self,
            players = members.map { ClearScore.Player(it.name, it.dungeonClass, deaths.count { d -> d.player == it.name && d.at <= end }) },
            rooms = RoomTracker.rooms().map { RunRecord.Room(it.kind, it.cells.toList(), it.clearedAt, it.toScore(), it.preCleared) },
            bloodSeconds = BloodCamp.seconds,
            bloodOpenAt = BloodCamp.openedAt,
            bloodDoneAt = BloodCamp.doneAt,
            floorSecrets = PartyTracker.floorSecrets,
            knownSecrets = known,
            tracks = members.associate { it.name to it.track.snapshot() },
            deaths = deaths,
        )
    }

    private fun log(result: RunRecord) {
        if (!RunLog.enabled) return
        PartyTracker.logSources()
        SecretApi.log()
        RunLog.event("totals", "secrets" to result.floorSecrets, "crypts" to PartyTracker.crypts, "finished" to result.finished)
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

    /** `8 rooms · 14 secrets`; for the Mage what the camp took. */
    fun detail(row: ClearScore.Row): String {
        val blood = row.bloodSeconds?.let { "%.1fs camp".format(Locale.ROOT, it) }
        if (row.campOnly) return blood ?: "camp not finished"
        return listOfNotNull(rooms(row), secrets(row), blood).joinToString(" · ")
    }

    fun rooms(row: ClearScore.Row) = if (row.rooms.size == 1) "1 room" else "${row.rooms.size} rooms"

    fun classColour(dungeonClass: String): Int = when (dungeonClass.lowercase()) {
        "archer" -> 0xF5A524
        "berserk" -> 0xFF6B5E
        "healer" -> 0xF08BD1
        "mage" -> 0x5CC8FF
        "tank" -> 0x5BD08A
        else -> 0xAEB7C4
    }

    fun lines(result: RunRecord): List<Component> {
        val out = ArrayList<Component>()
        out.add(
            Component.empty()
                .append(text("Clear Score", 0xFFFFFF).withStyle(ChatFormatting.BOLD))
                .append(text("  ${result.floor}", 0x7FB2FF).withStyle(ChatFormatting.BOLD))
                .append(text("  ${time(result.ticks)} · ${result.roomsCleared} rooms" + (result.floorSecrets?.let { " · $it secrets" } ?: "") + if (result.late) " · joined late" else "", GREY))
                .withStyle {
                    it.withClickEvent(ClickEvent.RunCommand("/sa"))
                        .withHoverEvent(HoverEvent.ShowText(text("Click for the map", GREY)))
                },
        )
        for (row in result.clearers) out.add(clearer(row, result.best))
        result.camp?.let { out.add(camp(it, result.self)) }
        return out
    }

    private fun clearer(row: ClearScore.Row, best: Double): Component {
        val colour = classColour(row.dungeonClass)
        val value = score(row.score).padStart(4, '0')
        val dim = value.length - score(row.score).length
        val filled = if (best <= 0.0) 0 else Math.round((row.score ?: 0.0) / best * BAR).toInt().coerceIn(0, BAR)
        val line = Component.empty()
            .append(text(" "))
            // The leading zero keeps the columns straight in a font without tabular spaces.
            .append(faint(value.take(dim)).withStyle(ChatFormatting.BOLD))
            .append(text(value.drop(dim), 0xFFFFFF).withStyle(ChatFormatting.BOLD))
            .append(text(" "))
            .append(text("|".repeat(filled), colour))
            .append(faint("|".repeat(BAR - filled)))
            .append(text(" ${row.name}", colour))
            .append(text(" ${detail(row)}", GREY))
        if (row.deaths > 0) line.append(text(" ☠${row.deaths}", RED))
        return line.withStyle { it.withHoverEvent(HoverEvent.ShowText(hover(row))) }
    }

    /** The Mage did not clear, so there is no bar to compare: only the camp, its grade and its points. */
    private fun camp(row: ClearScore.Row, self: String?): Component {
        val seconds = row.bloodSeconds
        val line = Component.empty()
            .append(text(" Blood camp ", RED).withStyle(ChatFormatting.BOLD))
            .append(text(row.name, classColour(row.dungeonClass)))
        if (seconds == null) {
            line.append(text(" not finished", GREY))
        } else {
            val grade = BloodCamp.grade(seconds)
            line.append(text(" %.1fs".format(Locale.ROOT, seconds), 0xFFFFFF).withStyle(ChatFormatting.BOLD))
                .append(text("  $grade", gradeColour(grade)).withStyle(ChatFormatting.BOLD))
                .append(text("  ${score(row.score)} points", GREY))
        }
        if (row.deaths > 0) line.append(text(" ☠${row.deaths}", RED))
        line.withStyle { it.withHoverEvent(HoverEvent.ShowText(hover(row))) }
        if (seconds != null && BloodCamp.grade(seconds) == BloodCamp.KICK && row.name != self) {
            // Only puts the command into the chat box. Sending it stays the player's decision.
            line.append(
                text("  [/p kick]", RED).withStyle {
                    it.withClickEvent(ClickEvent.SuggestCommand("/p kick ${row.name}"))
                        .withHoverEvent(HoverEvent.ShowText(text("Over 60 seconds. Click to type the command", GREY)))
                },
            )
        }
        return line
    }

    fun gradeColour(grade: String): Int = when (grade) {
        "S+" -> 0xFFD166
        "S", "A" -> 0x5BD08A
        "B", "C" -> 0xF2C14E
        "D" -> 0xF08A4B
        else -> RED
    }

    private fun hover(row: ClearScore.Row): Component {
        val out = text("${row.name}  ${row.dungeonClass}", classColour(row.dungeonClass)).withStyle(ChatFormatting.BOLD)
        if (row.campOnly) {
            return out.append(plain("\nCamped blood instead of clearing, so only the camp counts.", 0xD1D1D6))
                .append(plain("\n45s is 12 points, 50s is 7.5, 55s is 3, 60s is 0.", GREY))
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

    private const val RED = 0xE5484D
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

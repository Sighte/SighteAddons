package sighteaddons

import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.ChatComponent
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

    /** The longest other mods may hold the summary back with their secret counts. */
    private const val WAIT_MAX_TICKS = 240

    /** For how long after it a count may still correct the saved run. */
    private const val LATE_TICKS = 600
    private const val BAR = 20
    private const val WORTH_KEEPING = 3

    private var waited = -1

    /** The run already printed, while counts for it may still come. */
    private var printed: RunRecord? = null
    private var since = 0
    private var corrected = false
    private var ending = false

    /** Printing right now. */
    private var speaking = false

    /** The debug file of that run is closed. */
    private var left = false

    fun begin() {
        done()
        waited = 0
        left = false
        OtherMods.begin()
        PartyNote.begin()
    }

    fun tick() {
        if (printed != null) late()
        if (waited < 0) return
        waited++
        val owed = Config.otherMods && PartyTracker.members().size > 1 && OtherMods.waiting()
        if (waited < WAIT_TICKS || (owed && waited < WAIT_MAX_TICKS)) return
        finish()
    }

    /** The player has gone elsewhere. Counts may still come, and still belong to that run. */
    fun left() {
        left = true
    }

    /** Counts that came after the summary: the saved run gets them, and chat says so once. */
    private fun late() {
        val run = printed ?: return
        since++
        if (corrected && !OtherMods.waiting(emptySet())) {
            corrected = false
            val known = OtherMods.settled(OtherMods.counts(), run.floorSecrets, ClearScore.guess(run.asScored()))
            if (known != run.knownSecrets) {
                val better = run.withSecrets(known)
                RunStore.replace(run, better)
                printed = better
                if (Config.summary) say("Secret counts came in late, /sa shows the new scores")
            }
        }
        if (since < LATE_TICKS) return
        done()
    }

    private fun done() {
        // Mods print nothing about a party of one, and may not get to it if the player is off at once.
        if (Config.otherMods && !left && (printed?.players?.size ?: 0) > 1) OtherMods.end()
        printed = null
    }

    /** A chat line that may be another mod's. [local] ones never came from the server, so nobody said them. */
    fun onOtherMod(text: String, local: Boolean = false) {
        val run = printed
        if (!Config.otherMods || (waited < 0 && run == null)) return
        // This mod's own lines name everybody and their secrets, too.
        if (speaking) return
        val party = run?.players?.map { it.name } ?: PartyTracker.members().map { it.name }
        val self = run?.self ?: PartyTracker.self
        // Some mods tell the party instead. What this client's own player sends there is as good.
        val said = OWN_WORDS.matchEntire(text)?.takeIf { it.groupValues[1] == self }?.groupValues?.get(2)
        // ADM relays what others say in its own party chat, and that is as good as anybody's word.
        val own = said != null || (local && !CHANNEL.containsMatchIn(text))
        val new = OtherMods.onLine(said ?: text, party.toSet(), if (run == null) PartyTracker.floorSecrets else run.floorSecrets, own, self)
        if (new) corrected = true
        // What the player tells the party is nobody's business, unless it is a count.
        val telling = own && (text.contains("secret", ignoreCase = true) || (said == null && party.any { it in text }))
        if (!left && (new || telling)) {
            RunLog.event("mod_chat", "after" to if (run == null) waited else waited + since, "used" to new, "line" to party.fold(text.take(200)) { line, name -> line.replace(name, RunLog.alias(name)) })
        }
    }

    private val CHANNEL = Regex("""^(?:Party|Guild|Officer|Co-op) > |^(?:From|To) """)
    private val OWN_WORDS = Regex("""Party > (?:\[[^]]+] )*(\w{1,16})(?: \S)?: (.*)""")

    /** Scores the run now and prints it. Also called when the player leaves while it is still waiting. */
    fun finish() {
        if (waited < 0) return
        ending = true
        val result = score()
        ending = false
        waited = -1
        if (result.rows.isEmpty()) return
        printed = result
        since = 0
        corrected = false
        log(result)
        keep(result)
    }

    /** A run left before its end is kept for the map as well, once there is something to see. */
    fun abandon() {
        val result = score(finished = false)
        log(result)
        if (result.rows.isEmpty() || result.roomsCleared < WORTH_KEEPING) return
        // Alone, many leave as soon as they have the score. The clear is done all the same.
        if (result.solo) keep(result) else RunStore.add(result)
    }

    private fun keep(result: RunRecord) {
        val before = if (result.solo) RunStore.best(result.floor) else null
        RunStore.add(result)
        PartyNote.queue(result)
        if (!Config.summary) return
        print(result)
        if (result.solo) say(solo(result, before))
    }

    /** What a solo clear is said to be, next to the fastest one [before] it. */
    internal fun solo(run: RunRecord, before: RunRecord?): String {
        val time = run.clearTime!!
        val best = before?.clearTime
        val rank = when {
            best == null -> "your first on this floor"
            time / 20 < best / 20 -> "new best, ${time(best / 20 * 20 - time / 20 * 20)} faster"
            time / 20 == best / 20 -> "as fast as your best"
            else -> "your best is ${time(best)}"
        }
        return "Solo clear ${run.floor} in ${time(time)}, $rank"
    }

    /** The run as it stands. */
    fun score(finished: Boolean = true): RunRecord {
        val members = PartyTracker.members().filter { it.dungeonClass.isNotEmpty() }
        // Only a finished run has any: before that they are still the last one's.
        val counted = finished && Config.otherMods && ending
        // Tracking ends at the boss. A death in there says nothing about the clear.
        val end = members.maxOfOrNull { it.seenAt } ?: 0
        val deaths = PartyTracker.deaths().toList()
        val entrance = DungeonSession.mapEntrance
        val physical = DungeonSession.physicalEntrance
        val size = DungeonSession.mapRoomSize
        // Whoever joins late does not hear the door open, but sees the room behind it.
        val bloodAt = BloodCamp.openedAt ?: if (DungeonSession.late && RoomTracker.rooms().any { it.type == RoomType.BLOOD }) 0 else null
        val run = RunRecord(
            startedAt = System.currentTimeMillis() - (DungeonSession.runTicks + waited.coerceAtLeast(0)) * 50L,
            floor = DungeonSession.floor ?: "?",
            finished = finished,
            late = DungeonSession.late,
            ticks = DungeonSession.runTicks,
            self = PartyTracker.self,
            players = members.map { ClearScore.Player(it.name, it.dungeonClass, deaths.count { d -> d.player == it.name && d.at <= end }) },
            rooms = RoomTracker.rooms().map { RunRecord.Room(it.kind, it.cells.toList(), it.clearedAt, it.toScore(), it.preCleared, it.secretsAt.toList()) },
            bloodSeconds = BloodCamp.seconds,
            bloodOpenAt = BloodCamp.openedAt,
            bloodDoneAt = BloodCamp.doneAt,
            floorSecrets = PartyTracker.floorSecrets,
            knownSecrets = emptyMap(),
            tracks = members.associate { it.name to it.track.snapshot() },
            deaths = deaths,
            seenDoors = if (entrance == null || physical == null) null else DoorTracker.doors(entrance, size, physical, bloodAt),
            unopened = if (entrance == null || physical == null) emptyList() else DoorTracker.unopened(entrance, size, physical),
            reached = ScoreTime.reached,
            kills = BonusKills.shares(),
        )
        if (!counted) return run
        val counts = OtherMods.counts()
        return run.withSecrets(OtherMods.settled(counts, run.floorSecrets, ClearScore.guess(run.asScored()), everybody = run.players.all { it.name in counts }))
    }

    private fun log(result: RunRecord) {
        if (!RunLog.enabled) return
        PartyTracker.logSources()
        RunLog.event("totals", "secrets" to result.floorSecrets, "crypts" to PartyTracker.crypts, "clear" to result.clearTime, "solo" to result.solo, "finished" to result.finished)
        for (room in RoomTracker.rooms()) {
            val scored = room.toScore()
            RunLog.event(
                "result_room", "room" to room.label, "kind" to room.kind, "worth" to scored.worth,
                "cleared" to scored.cleared, "preCleared" to room.preCleared, "secrets" to scored.secrets,
                "before" to RunLog.aliased(room.before), "after" to RunLog.aliased(room.after),
            )
        }
        val guess = ClearScore.guess(result.asScored())
        for (row in result.rows) {
            RunLog.event(
                "result_player", "player" to RunLog.alias(row.name), "class" to row.dungeonClass, "score" to row.score,
                "rooms" to row.rooms.size, "secrets" to row.secrets, "secretsExact" to row.secretsExact, "estimate" to guess[row.name],
                "camper" to row.camper, "bloodSeconds" to row.bloodSeconds, "deaths" to row.deaths,
            )
        }
    }

    // --- the text --------------------------------------------------------------------------------

    fun time(ticks: Int): String = "%d:%02d".format(Locale.ROOT, ticks / 1200, ticks / 20 % 60)

    /** `clear 3:12` up to 300 score. Without that, the time of the whole run and no word for it. */
    fun time(run: RunRecord): String = run.clearTime?.let { "clear ${time(it)}" } ?: time(run.ticks)

    /** Both times, for whoever points at the headline. */
    fun times(run: RunRecord): String = run.clearTime?.let { "300 score after ${time(it)}" + if (run.finished) ", whole run ${time(run.ticks)}\n" else "\n" }.orEmpty()

    fun score(value: Double?): String = value?.let { "%.1f".format(Locale.ROOT, it) } ?: "–"

    fun secrets(row: ClearScore.Row): String =
        "${count(row)} secrets"

    /** `14` as another mod counted, `~14` worked out or estimated, and `?` with nothing to go by. */
    fun count(row: ClearScore.Row): String = row.secrets?.let { (if (row.secretsExact) "" else "~") + Math.round(it) } ?: "?"

    /** `8 rooms · 14 secrets`; for the Mage what the camp took. */
    fun detail(row: ClearScore.Row): String {
        val blood = row.bloodSeconds?.let { "%.1fs camp".format(Locale.ROOT, it) }
        if (row.campOnly) return blood ?: "camp not finished"
        return listOfNotNull(rooms(row), secrets(row), blood).joinToString(" · ")
    }

    fun rooms(row: ClearScore.Row) = if (row.rooms.size == 1) "1 room" else "${row.rooms.size} rooms"

    fun classColour(dungeonClass: String): Int = when (dungeonClass.lowercase()) {
        "archer" -> 0xFF6B5E
        "berserk" -> 0xF5A524
        "healer" -> 0xF08BD1
        "mage" -> 0x5CC8FF
        "tank" -> 0x5BD08A
        else -> 0xAEB7C4
    }

    /** The summary in chat, in the design from the settings. */
    fun print(result: RunRecord) {
        val client = Minecraft.getInstance()
        val width = ChatComponent.getWidth(client.options.chatWidth().get()) / client.options.chatScale().get().coerceAtLeast(0.1)
        // It is drawn in the middle of a game tick. A picture that fails must not take the game with it.
        val lines = try {
            Config.chatStyle.lines(result, width.toInt(), client.font.splitter::stringWidth)
        } catch (e: RuntimeException) {
            SighteAddons.LOGGER.error("Could not draw the summary as {}", Config.chatStyle, e)
            lines(result)
        }
        say(lines)
    }

    /** The summary as plain text. */
    fun lines(result: RunRecord): List<Component> {
        val out = ArrayList<Component>()
        out.add(
            Component.empty()
                .append(text("Clear Score", 0xFFFFFF).withStyle(ChatFormatting.BOLD))
                .append(text("  ${result.floor}", 0x7FB2FF).withStyle(ChatFormatting.BOLD))
                .append(text("  ${time(result)} · ${result.roomsCleared} rooms" + (result.floorSecrets?.let { " · $it secrets" } ?: "") + if (result.late) " · joined late" else "", GREY))
                .withStyle {
                    it.withClickEvent(ClickEvent.RunCommand("/sa"))
                        .withHoverEvent(HoverEvent.ShowText(text(times(result) + "Click for the map", GREY)))
                },
        )
        // On a line of its own: the one above is nearly as wide as the chat.
        result.mapScore?.let { map ->
            out.add(
                Component.empty()
                    .append(text(" Map: ", GREY))
                    .append(text(map.grade.label, map.grade.colour).withStyle(ChatFormatting.BOLD))
                    .append(text(" ${map.figures}", 0xFFFFFF)),
            )
        }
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

    internal fun hover(row: ClearScore.Row): Component {
        val out = text("${row.name}  ${row.dungeonClass}", classColour(row.dungeonClass)).withStyle(ChatFormatting.BOLD)
        if (row.campOnly) {
            return out.append(plain("\nCamped blood instead of clearing, so only the camp counts.", 0xD1D1D6))
                .append(plain("\n45s is 12 points, 50s is 7.5, 55s is 3, 60s is 0.", GREY))
                .append(deaths(row))
        }
        for (room in row.rooms.take(HOVER_ROOMS)) {
            out.append(plain("\n%.2f  ".format(Locale.ROOT, room.points), 0xFFFFFF)).append(plain(room.label, 0xD1D1D6))
            if (room.share < 0.995) out.append(plain("  %d%%".format(Locale.ROOT, Math.round(room.share * 100)), GREY))
        }
        if (row.rooms.size > HOVER_ROOMS) out.append(plain("\n+${row.rooms.size - HOVER_ROOMS} more", GREY))
        out.append(plain("\n%.2f  ".format(Locale.ROOT, (row.secrets ?: 0.0) * ClearScore.SECRET), 0xFFFFFF)).append(plain(secrets(row), 0xD1D1D6))
        if (row.secrets == null) out.append(plain("  no mod printed a count", GREY)) else if (!row.secretsExact) out.append(plain(if (row.secretsGuessed) "  estimated" else "  what the others left", GREY))
        if (row.crypts > 0.0) out.append(plain("\n%.2f  ".format(Locale.ROOT, row.crypts * ClearScore.SECRET), 0xFFFFFF)).append(plain("crypts", 0xD1D1D6))
        for ((kill, share) in row.kills) {
            out.append(plain("\n%.2f  ".format(Locale.ROOT, kill.worth * share), 0xFFFFFF)).append(plain(kill.label, 0xD1D1D6))
            if (share < 0.995) out.append(plain("  %d%%".format(Locale.ROOT, Math.round(share * 100)), GREY))
        }
        row.bloodSeconds?.let { out.append(plain("\n%.2f  ".format(Locale.ROOT, BloodCamp.points(it)), 0xFFFFFF)).append(plain("%.1fs blood camp".format(Locale.ROOT, it), 0xD1D1D6)) }
        return out.append(deaths(row))
    }

    private fun deaths(row: ClearScore.Row) =
        plain(if (row.deaths == 0) "" else if (row.deaths == 1) "\n1 death" else "\n${row.deaths} deaths", RED)

    internal const val RED = 0xE5484D
    private const val HOVER_ROOMS = 12
    private const val GREY = 0xAEAEB2

    private fun text(text: String, rgb: Int = GREY): MutableComponent =
        Component.literal(text).withStyle { it.withColor(TextColor.fromRgb(rgb)) }

    private fun faint(text: String) = text(text, 0x48484A).withStyle { it.withoutShadow() }

    /** [text], but not inheriting a bold parent. */
    internal fun plain(text: String, rgb: Int) = text(text, rgb).withStyle { it.withBold(false) }

    fun say(lines: List<Component>) {
        val chat = Minecraft.getInstance().gui.hud.chat
        speaking = true
        try {
            lines.forEach(chat::addClientSystemMessage)
        } finally {
            speaking = false
        }
    }

    fun say(line: String) = say(listOf(text("Sighte Addons  ", 0xFFFFFF).append(text(line, GREY))))
}

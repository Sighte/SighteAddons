package sighteaddons

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * A finished run: what was observed, not what it was worth. The scores follow from it, so an older run is
 * judged by the same rules as a new one.
 */
class RunRecord(
    val startedAt: Long,
    val floor: String,
    /** Whether the results came, or the party left before. */
    val finished: Boolean,
    /** Joined while it was already going: what happened before is missing. */
    val late: Boolean,
    val ticks: Int,
    val self: String?,
    val players: List<ClearScore.Player>,
    val rooms: List<Room>,
    val bloodSeconds: Double?,
    val bloodOpenAt: Int?,
    val bloodDoneAt: Int?,
    val floorSecrets: Int?,
    val knownSecrets: Map<String, Int>,
    val tracks: Map<String, Track>,
    val deaths: List<PartyTracker.Death>,
    /** Null for a run from before 2.0.0-dev6, which did not look at them. */
    private val seenDoors: List<Door>? = null,
    /** Cells of rooms that the map showed, but nobody ever opened. */
    val unopened: List<Pos> = emptyList(),
    /** When 300 score was reached. Null if it never was, or if no mod said so. */
    val reached: ScoreTime.Reached? = null,
    /** Who killed the Mimic and the Prince, and their parts of it. */
    val kills: Map<BonusKill, Map<String, Double>> = emptyMap(),
) {
    class Room(
        val kind: String,
        val cells: List<Pos>,
        val clearedAt: Int?,
        val score: ClearScore.Room,
        /** Already done when somebody first came by. Nobody is paid for it. */
        val preCleared: Boolean = false,
        /** The room's secret counter over the run, each time it was seen with a new value. */
        val secretsAt: List<Count> = emptyList(),
    ) {
        val label get() = score.label

        /** The last count seen by tick [at]. Null if nobody had seen the counter by then. */
        fun secretsBy(at: Int): Count? = secretsAt.lastOrNull { it.at <= at }
    }

    class Count(val at: Int, val found: Int)

    val doors by lazy { seenDoors ?: Door.walked(rooms, tracks.values) }

    internal fun asScored() = ClearScore.Run(players, rooms.map { it.score }, bloodSeconds, floorSecrets, knownSecrets, late, kills)

    val rows by lazy { ClearScore.rows(asScored()) }
    val clearers get() = rows.filterNot { it.campOnly }
    val camp get() = rows.firstOrNull { it.campOnly }

    private val shares by lazy { rooms.associateWith { if (it.score.cleared && it.score.worth > 0.0) ClearScore.shares(it.score, camp?.name) else emptyMap() } }

    /** The share of [room] each player is paid for. Empty when nobody is. */
    fun shares(room: Room): Map<String, Double> = shares[room].orEmpty()

    /** What [room] paid [player]. Null for nothing, and always for the camping Mage. */
    fun points(room: Room, player: String): Double? = if (player == camp?.name) null else shares(room)[player]?.times(room.score.worth)

    /** The best clearer's score. The Mage is on another scale. */
    val best by lazy { clearers.maxOfOrNull { it.score ?: 0.0 } ?: 0.0 }
    val mapScore by lazy { MapScore.of(this) }
    val roomsCleared get() = rooms.count { it.score.cleared }

    /** How long the clear took, up to 300 score, in ticks. Null without that. */
    val clearTime: Int? = reached?.let { it.seconds?.times(20) ?: it.at.takeUnless { late } }

    /** Cleared alone, from the first room to 300 score. Those have a list of their own. */
    val solo = players.size == 1 && !late && clearTime != null

    /** Where the replay ends: the last thing that happened on the map. */
    val clearTicks by lazy {
        maxOf(
            tracks.values.maxOfOrNull { if (it.size == 0) 0 else it.tick(it.size - 1) } ?: 0,
            rooms.maxOfOrNull { it.clearedAt ?: 0 } ?: 0,
            bloodDoneAt ?: 0,
        ).coerceAtLeast(1)
    }

    /** The same run, with better secret counts. */
    fun withSecrets(known: Map<String, Int>) = RunRecord(
        startedAt, floor, finished, late, ticks, self, players, rooms, bloodSeconds, bloodOpenAt, bloodDoneAt, floorSecrets, known, tracks, deaths, seenDoors, unopened, reached, kills,
    )

    fun toJson(): JsonObject {
        val out = JsonObject()
        out.addProperty("v", VERSION)
        out.addProperty("startedAt", startedAt)
        out.addProperty("floor", floor)
        out.addProperty("finished", finished)
        out.addProperty("late", late)
        out.addProperty("ticks", ticks)
        out.addProperty("self", self)
        out.addProperty("bloodSeconds", bloodSeconds)
        out.addProperty("bloodOpenAt", bloodOpenAt)
        out.addProperty("bloodDoneAt", bloodDoneAt)
        out.addProperty("floorSecrets", floorSecrets)
        reached?.let {
            out.add("reached", JsonObject().apply {
                addProperty("at", it.at)
                addProperty("seconds", it.seconds)
            })
        }
        if (kills.isNotEmpty()) out.add("kills", JsonObject().also { all -> kills.forEach { (kill, by) -> all.add(kill.name, counts(by)) } })
        out.add("knownSecrets", counts(knownSecrets))
        out.add("players", array(players) { player ->
            JsonObject().apply {
                addProperty("name", player.name)
                addProperty("class", player.dungeonClass)
                addProperty("deaths", player.deaths)
                tracks[player.name]?.let { add("track", it.toJson()) }
            }
        })
        out.add("rooms", array(rooms) { room ->
            JsonObject().apply {
                addProperty("name", room.label)
                addProperty("kind", room.kind)
                add("cells", JsonArray().also { cells -> room.cells.forEach { cells.add(it.x); cells.add(it.z) } })
                addProperty("clearedAt", room.clearedAt)
                addProperty("worth", room.score.worth)
                addProperty("cleared", room.score.cleared)
                addProperty("preCleared", room.preCleared)
                add("clearTicks", counts(room.score.clearTicks))
                add("allTicks", counts(room.score.allTicks))
                addProperty("secrets", room.score.secrets)
                addProperty("maxSecrets", room.score.maxSecrets)
                add("secretsAt", JsonArray().also { counts -> room.secretsAt.forEach { counts.add(it.at); counts.add(it.found) } })
                add("crypts", counts(room.score.crypts))
                addProperty("blood", room.score.blood)
                if (room.score.solvedBy.isNotEmpty()) add("solvedBy", counts(room.score.solvedBy))
            }
        })
        out.add("deaths", array(deaths) { death ->
            JsonObject().apply {
                addProperty("at", death.at)
                addProperty("player", death.player)
            }
        })
        seenDoors?.let { doors ->
            out.add("doors", array(doors) { door ->
                JsonObject().apply {
                    addProperty("x", door.cell.x)
                    addProperty("z", door.cell.z)
                    addProperty("east", door.east)
                    addProperty("kind", door.kind.name)
                    addProperty("openedAt", door.openedAt)
                }
            })
        }
        out.add("unopened", JsonArray().also { cells -> unopened.forEach { cells.add(it.x); cells.add(it.z) } })
        return out
    }

    companion object {
        private const val VERSION = 1

        private fun counts(map: Map<String, Number>) = JsonObject().also { obj -> map.forEach { (name, count) -> obj.addProperty(name, count) } }

        private fun <T> array(items: List<T>, one: (T) -> JsonObject) = JsonArray().also { array -> items.forEach { array.add(one(it)) } }

        private fun JsonObject.counts(key: String) = getAsJsonObject(key).entrySet().associate { it.key to it.value.asInt }

        private fun JsonObject.optional(key: String) = get(key)?.takeUnless { it.isJsonNull }

        fun fromJson(json: JsonObject): RunRecord {
            require(json["v"].asInt == VERSION) { "unknown version ${json["v"]}" }
            val players = json.getAsJsonArray("players").map { it.asJsonObject }
            return RunRecord(
                startedAt = json["startedAt"].asLong,
                floor = json["floor"].asString,
                finished = json["finished"].asBoolean,
                late = json["late"].asBoolean,
                ticks = json["ticks"].asInt,
                self = json.optional("self")?.asString,
                players = players.map { ClearScore.Player(it["name"].asString, it["class"].asString, it["deaths"].asInt) },
                rooms = json.getAsJsonArray("rooms").map { it.asJsonObject }.map { room ->
                    val cells = room.getAsJsonArray("cells")
                    Room(
                        room["kind"].asString,
                        List(cells.size() / 2) { Pos(cells[it * 2].asInt, cells[it * 2 + 1].asInt) },
                        room.optional("clearedAt")?.asInt,
                        ClearScore.Room(
                            label = room["name"].asString,
                            worth = room["worth"].asDouble,
                            cleared = room["cleared"].asBoolean,
                            clearTicks = room.counts("clearTicks"),
                            allTicks = room.counts("allTicks"),
                            secrets = room["secrets"].asInt,
                            maxSecrets = room["maxSecrets"].asInt,
                            crypts = room.getAsJsonObject("crypts").entrySet().associate { it.key to it.value.asDouble },
                            blood = room["blood"].asBoolean,
                            // Runs from before 2.0.0-dev7 do not know.
                            solvedBy = room.optional("solvedBy")?.asJsonObject?.entrySet()?.associate { it.key to it.value.asDouble }.orEmpty(),
                        ),
                        room.optional("preCleared")?.asBoolean ?: false,
                        // Runs from before 2.0.0-dev4 only know the last one.
                        room.optional("secretsAt")?.asJsonArray?.let { counts -> List(counts.size() / 2) { Count(counts[it * 2].asInt, counts[it * 2 + 1].asInt) } }.orEmpty(),
                    )
                },
                bloodSeconds = json.optional("bloodSeconds")?.asDouble,
                bloodOpenAt = json.optional("bloodOpenAt")?.asInt,
                bloodDoneAt = json.optional("bloodDoneAt")?.asInt,
                floorSecrets = json.optional("floorSecrets")?.asInt,
                knownSecrets = json.counts("knownSecrets"),
                tracks = players.filter { it.has("track") }.associate { it["name"].asString to Track.fromJson(it.getAsJsonArray("track")) },
                deaths = json.getAsJsonArray("deaths").map { it.asJsonObject }.map { PartyTracker.Death(it["at"].asInt, it["player"].asString) },
                seenDoors = json.optional("doors")?.asJsonArray?.map { it.asJsonObject }?.map { door ->
                    Door(Pos(door["x"].asInt, door["z"].asInt), door["east"].asBoolean, Door.Kind.valueOf(door["kind"].asString), door.optional("openedAt")?.asInt)
                },
                unopened = json.optional("unopened")?.asJsonArray?.let { cells -> List(cells.size() / 2) { Pos(cells[it * 2].asInt, cells[it * 2 + 1].asInt) } }.orEmpty(),
                // Runs from before 2.2.0 do not know.
                reached = json.optional("reached")?.asJsonObject?.let { ScoreTime.Reached(it["at"].asInt, it.optional("seconds")?.asInt) },
                // Nor those from before 2.3.0.
                kills = json.optional("kills")?.asJsonObject?.entrySet()?.mapNotNull { (name, by) ->
                    BonusKill.entries.firstOrNull { it.name == name }?.let { kill -> kill to by.asJsonObject.entrySet().associate { it.key to it.value.asDouble } }
                }?.toMap().orEmpty(),
            )
        }
    }
}

/**
 * The last runs, on this machine: one compressed file each in `config/sighteaddons/runs/`. They hold the
 * party's names, because the map needs them, and are never sent anywhere.
 *
 * Solo clears are kept apart from them in `config/sighteaddons/solo/`, so no party run pushes one out.
 */
object RunStore {
    private const val KEEP = 50
    private const val SUFFIX = ".json.gz"
    private const val KEEP_SOLO = 200
    private val DIR: Path = Config.DIR.resolve("runs")
    private val SOLO: Path = Config.DIR.resolve("solo")
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss").withZone(ZoneId.systemDefault())
    private val NAME = Regex("""\d{4}-\d\d-\d\d_\d\d-\d\d-\d\d-\w+\.json\.gz""")

    /** Newest first. Replaced as a whole, so the screen may hold on to a copy. */
    @Volatile
    var runs: List<RunRecord> = emptyList()
        private set

    /** The solo clears, newest first. */
    @Volatile
    var solos: List<RunRecord> = emptyList()
        private set

    val latest get() = listOfNotNull(runs.firstOrNull(), solos.firstOrNull()).maxByOrNull { it.startedAt }

    /** Reads what is there. Called once, off the client thread. */
    fun load() {
        val read = files(DIR).take(KEEP).mapNotNull(::read)
        val alone = files(SOLO).mapNotNull(::read)
        synchronized(this) {
            runs = (runs + read).take(KEEP)
            solos = solos + alone
        }
    }

    fun add(run: RunRecord) {
        synchronized(this) {
            if (run.solo) {
                val old = tooMany(solos)
                solos = listOf(run) + (solos - old)
                writer.execute { old.forEach { delete(SOLO, it) } }
            } else {
                runs = (listOf(run) + runs).take(KEEP)
            }
        }
        save(run)
    }

    /** Puts [new] in the place of [old]. They started at the same time, so the file is the same as well. */
    fun replace(old: RunRecord, new: RunRecord) {
        synchronized(this) {
            runs = runs.map { if (it === old) new else it }
            solos = solos.map { if (it === old) new else it }
        }
        save(new)
    }

    /** One thread, so an older version of the same run is never written last. */
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "sighteaddons-runs").apply { isDaemon = true } }

    private fun save(run: RunRecord) {
        writer.execute { if (run.solo) write(SOLO, run, Int.MAX_VALUE) else write(DIR, run) }
    }

    /** Waits for the last run to be on disk: the game is closing. */
    fun flush() {
        runCatching { writer.submit {}.get(2, TimeUnit.SECONDS) }
    }

    /** The fastest solo clear of [floor]. */
    fun best(floor: String): RunRecord? = solos.filter { it.floor == floor }.minByOrNull { it.clearTime!! }

    /** What has to go for one more to fit in: the oldest, but never the fastest of a floor. */
    internal fun tooMany(solos: List<RunRecord>, keep: Int = KEEP_SOLO): Set<RunRecord> {
        val fastest = solos.groupBy { it.floor }.values.map { floor -> floor.minBy { it.clearTime!! } }.toSet()
        return solos.filter { it !in fastest }.takeLast((solos.size + 1 - keep).coerceAtLeast(0)).toSet()
    }

    private fun file(dir: Path, run: RunRecord): Path {
        val floor = run.floor.filter(Char::isLetterOrDigit).ifEmpty { "unknown" }
        return dir.resolve("${STAMP.format(Instant.ofEpochMilli(run.startedAt))}-$floor$SUFFIX")
    }

    private fun delete(dir: Path, run: RunRecord) {
        runCatching { Files.deleteIfExists(file(dir, run)) }
    }

    internal fun write(dir: Path, run: RunRecord, keep: Int = KEEP) {
        try {
            Files.createDirectories(dir)
            Files.write(file(dir, run), encode(run))
            files(dir).drop(keep).forEach { Files.deleteIfExists(it) }
        } catch (e: Exception) {
            SighteAddons.LOGGER.error("Could not save the run", e)
        }
    }

    /** This mod's own files, newest first. The name sorts by date. */
    internal fun files(dir: Path): List<Path> {
        if (!Files.isDirectory(dir)) return emptyList()
        return Files.newDirectoryStream(dir).use { all ->
            all.filter { NAME.matches(it.fileName.toString()) }.sortedByDescending { it.fileName.toString() }
        }
    }

    private fun read(file: Path): RunRecord? = try {
        decode(Files.readAllBytes(file))
    } catch (e: Exception) {
        SighteAddons.LOGGER.warn("Could not read the run in {}", file, e)
        null
    }

    internal fun encode(run: RunRecord): ByteArray {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(run.toJson().toString().toByteArray()) }
        return bytes.toByteArray()
    }

    internal fun decode(bytes: ByteArray): RunRecord =
        GZIPInputStream(ByteArrayInputStream(bytes)).use { RunRecord.fromJson(JsonParser.parseReader(it.reader()).asJsonObject) }
}

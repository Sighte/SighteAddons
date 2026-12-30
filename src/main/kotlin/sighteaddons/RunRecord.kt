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
) {
    class Room(
        val kind: String,
        val cells: List<Pos>,
        val clearedAt: Int?,
        val score: ClearScore.Room,
        /** Already done when somebody first came by. Nobody is paid for it. */
        val preCleared: Boolean = false,
    ) {
        val label get() = score.label
    }

    val rows by lazy { ClearScore.rows(ClearScore.Run(players, rooms.map { it.score }, bloodSeconds, floorSecrets, knownSecrets, late)) }
    val clearers get() = rows.filterNot { it.campOnly }
    val camp get() = rows.firstOrNull { it.campOnly }

    private val shares by lazy { rooms.associateWith { if (it.score.cleared && it.score.worth > 0.0) ClearScore.shares(it.score, camp?.name) else emptyMap() } }

    /** The share of [room] each player is paid for. Empty when nobody is. */
    fun shares(room: Room): Map<String, Double> = shares[room].orEmpty()

    /** What [room] paid [player]. Null for nothing, and always for the camping Mage. */
    fun points(room: Room, player: String): Double? = if (player == camp?.name) null else shares(room)[player]?.times(room.score.worth)

    /** The best clearer's score. The Mage is on another scale. */
    val best by lazy { clearers.maxOfOrNull { it.score ?: 0.0 } ?: 0.0 }
    val roomsCleared get() = rooms.count { it.score.cleared }

    /** When the clear was over: the last thing that happened on the map. */
    val clearTicks by lazy {
        maxOf(
            tracks.values.maxOfOrNull { if (it.size == 0) 0 else it.tick(it.size - 1) } ?: 0,
            rooms.maxOfOrNull { it.clearedAt ?: 0 } ?: 0,
            bloodDoneAt ?: 0,
        ).coerceAtLeast(1)
    }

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
                add("crypts", counts(room.score.crypts))
                addProperty("blood", room.score.blood)
            }
        })
        out.add("deaths", array(deaths) { death ->
            JsonObject().apply {
                addProperty("at", death.at)
                addProperty("player", death.player)
            }
        })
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
                        ),
                        room.optional("preCleared")?.asBoolean ?: false,
                    )
                },
                bloodSeconds = json.optional("bloodSeconds")?.asDouble,
                bloodOpenAt = json.optional("bloodOpenAt")?.asInt,
                bloodDoneAt = json.optional("bloodDoneAt")?.asInt,
                floorSecrets = json.optional("floorSecrets")?.asInt,
                knownSecrets = json.counts("knownSecrets"),
                tracks = players.filter { it.has("track") }.associate { it["name"].asString to Track.fromJson(it.getAsJsonArray("track")) },
                deaths = json.getAsJsonArray("deaths").map { it.asJsonObject }.map { PartyTracker.Death(it["at"].asInt, it["player"].asString) },
            )
        }
    }
}

/**
 * The last runs, on this machine: one compressed file each in `config/sighteaddons/runs/`. They hold the
 * party's names, because the map needs them, and are never sent anywhere.
 */
object RunStore {
    private const val KEEP = 50
    private const val SUFFIX = ".json.gz"
    private val DIR: Path = Config.DIR.resolve("runs")
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss").withZone(ZoneId.systemDefault())
    private val NAME = Regex("""\d{4}-\d\d-\d\d_\d\d-\d\d-\d\d-\w+\.json\.gz""")

    /** Newest first. Replaced as a whole, so the screen may hold on to a copy. */
    @Volatile
    var runs: List<RunRecord> = emptyList()
        private set

    /** Reads what is there. Called once, off the client thread. */
    fun load() {
        val read = files(DIR).take(KEEP).mapNotNull(::read)
        synchronized(this) { runs = (runs + read).take(KEEP) }
    }

    fun add(run: RunRecord) {
        synchronized(this) { runs = (listOf(run) + runs).take(KEEP) }
        writer = Thread({ write(DIR, run) }, "sighteaddons-runs").also(Thread::start)
    }

    private var writer: Thread? = null

    /** Waits for the last run to be on disk: the game is closing. */
    fun flush() {
        writer?.join(2_000)
    }

    internal fun write(dir: Path, run: RunRecord) {
        try {
            Files.createDirectories(dir)
            val floor = run.floor.filter(Char::isLetterOrDigit).ifEmpty { "unknown" }
            Files.write(dir.resolve("${STAMP.format(Instant.ofEpochMilli(run.startedAt))}-$floor$SUFFIX"), encode(run))
            files(dir).drop(KEEP).forEach { Files.deleteIfExists(it) }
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

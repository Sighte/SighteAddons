package sighteaddons

import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * Exact secrets per player: each member's lifetime total before the run and after it.
 *
 * Hypixel's API wants a key, so the question goes through this project's own proxy, which holds one. What
 * is sent is the UUID of each party member and nothing else - no run, no rooms, no scores. The proxy
 * being down costs accuracy and nothing more: [ClearScore] then estimates.
 */
object SecretApi {
    private const val BASE = "https://217.160.51.229.sslip.io"

    /** Shipped in every jar, so not a secret; it only keeps strangers' crawlers out. */
    private const val TOKEN = "003c2cc7060f6029a94a4219ac7d7b5a9954eaf04cf89529"
    private val TIMEOUT: Duration = Duration.ofSeconds(6)

    private val client: HttpClient by lazy { HttpClient.newBuilder().connectTimeout(TIMEOUT).build() }

    /** Lifetime totals at the start of the run. Null until asked. */
    @Volatile
    private var before: CompletableFuture<Map<String, Int>>? = null

    @Volatile
    private var result: Map<String, Int>? = null

    /** The counts for this run, or null while there is no answer yet. */
    fun counts(): Map<String, Int>? = result

    val waiting get() = asked && result == null
    private var asked = false

    fun reset() {
        before = null
        result = null
        answered = null
        asked = false
    }

    fun begin(players: Map<String, UUID>) {
        if (!Config.secretLookup || before != null || players.isEmpty()) return
        before = totals(players).also { it.thenAccept { got -> answered = got.size } }
    }

    /** What came of it, for the debug file: how many of the party the first question was answered for. */
    fun log() = RunLog.event("secret_lookup", "on" to Config.secretLookup, "before" to answered, "counts" to result?.size)

    @Volatile
    private var answered: Int? = null

    fun end(players: Map<String, UUID>) {
        val start = before ?: return
        // Nothing to subtract from: the proxy did not answer then, so the summary does not wait for it now.
        if (asked || !start.isDone || start.getNow(null).isNullOrEmpty()) return
        asked = true
        start.thenCombine(totals(players)) { then, now -> delta(then, now) }.thenAccept {
            // A reset in the meantime means this answers a run nobody is asking about any more.
            if (before === start) result = it
        }
    }

    internal fun delta(before: Map<String, Int>, after: Map<String, Int>): Map<String, Int> =
        after.mapNotNull { (name, now) -> before[name]?.let { then -> name to now - then } }
            .filter { it.second >= 0 }.toMap()

    /**
     * The part of an answer that can be true. Hypixel's totals trail the game, so a lookup may come back with
     * nothing new, or with the last run's secrets on top. The run's own total is the check: nobody is said to
     * have found none, and an answer for the whole party has to add up to about that total.
     */
    internal fun plausible(counts: Map<String, Int>, total: Int?, party: Int): Map<String, Int> {
        val found = counts.filterValues { it > 0 }
        if (total == null) return found
        val sum = found.values.sum()
        return if (sum > total + LATE || (found.size == party && sum < total * ENOUGH)) emptyMap() else found
    }

    private const val ENOUGH = 0.8

    /** Secrets the tab list may still have been missing when the run ended. */
    private const val LATE = 2

    /** Off the client thread from the first line on: setting up TLS alone would cost it a few frames. */
    private fun totals(players: Map<String, UUID>): CompletableFuture<Map<String, Int>> = CompletableFuture.supplyAsync {
        val requests = players.mapValues { (_, id) -> total(id) }
        requests.mapNotNull { (name, answer) -> answer.join()?.let { name to it } }.toMap()
    }

    private fun total(id: UUID): CompletableFuture<Int?> {
        val request = HttpRequest.newBuilder(URI.create("$BASE/v1/secrets/$id"))
            .timeout(TIMEOUT)
            .header("Authorization", "Bearer $TOKEN")
            .build()
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
            .thenApply { if (it.statusCode() == 200) parse(it.body()) else null }
            .exceptionally { null }
    }

    internal fun parse(body: String): Int? = try {
        JsonParser.parseString(body).asJsonObject["secrets"]
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt
    } catch (_: Exception) {
        null
    }
}

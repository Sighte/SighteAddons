package sighteaddons

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import org.slf4j.LoggerFactory
import sighteaddons.ui.SighteScreen

/**
 * Wiring. Read-only towards the game: the item map, the tab list, the sidebar, blocks and chat go in;
 * client-side chat lines and one screen come out. Nothing is sent, except for the one message to the party that
 * [PartyNote] has a switch for, and nothing at all runs per frame unless the screen is open.
 *
 * What runs when, inside a dungeon:
 * - every tick: the clock, and at most one room looked up by its blocks;
 * - every 4th: positions and checkmarks;
 * - every 20th: the tab list.
 *
 * Outside one: a look at the sidebar once a second.
 */
class SighteAddons : ClientModInitializer {
    private var ticks = 0

    /** The headline came: nothing is tracked any more. */
    private var ended = false
    private var judged = false

    override fun onInitializeClient() {
        Config.load()
        Thread({ RoomDatabase.size; RoomWeights.warmUp(); RunStore.load() }, "sighteaddons-load").apply { isDaemon = true }.start()

        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(
                ClientCommands.literal("sa").executes { open(null) }
                    .then(ClientCommands.literal("settings").executes { open(SighteScreen.Tab.SETTINGS) })
                    .then(ClientCommands.literal("score").executes { scoreNow() }),
            )
        }
        ClientTickEvents.END_CLIENT_TICK.register(::tick)
        ClientChunkEvents.CHUNK_LOAD.register { _, chunk -> RoomTracker.onChunkLoad(chunk.pos.x, chunk.pos.z) }
        ClientReceiveMessageEvents.MODIFY_GAME.register { message, overlay -> if (overlay) message else PartyNote.arrived(message) }
        ClientReceiveMessageEvents.GAME.register { message, overlay ->
            if (overlay) onActionBar(message.string) else onChat(plain(message.string))
        }
        // Every dungeon is a server of its own, so a join is where one run ends and the next can start.
        // Not deferred: the first chunks follow at once and must land after the reset.
        ClientPlayConnectionEvents.JOIN.register { _, _, _ -> leave() }
        ClientPlayConnectionEvents.DISCONNECT.register { _, client -> client.execute { leave() } }
        ClientLifecycleEvents.CLIENT_STOPPING.register { leave(wait = true) }
    }

    private fun tick(client: Minecraft) {
        ticks++
        // A disconnect may drop what was queued for it, this mod's own clean-up included.
        if (DungeonSession.floor != null && client.connection == null) return leave()
        RunSummary.tick()
        PartyNote.tick(client)
        if (DungeonSession.floor == null) {
            if (ticks % 20 != 0 || !DungeonSession.findFloor(client)) return
        }
        if (DungeonSession.calibrated && !ended) DungeonSession.tickClock()
        client.level?.let(RoomTracker::nameNext)
        if (ended || ticks % SAMPLE_TICKS != 0) return
        // Through the boss as well: teammates may still be collecting secrets.
        if (DungeonSession.calibrated && ticks % 20 == 0) PartyTracker.readTab(client)
        if (DungeonSession.atBoss(client)) return

        // Hypixel takes the map away for the boss. Without it there is nothing to observe.
        val map = DungeonMapReader.mapState(client) ?: return
        val first = !DungeonSession.calibrated
        if (!DungeonSession.calibrate(client, map)) return
        if (first) {
            RunLog.event("run", "floor" to DungeonSession.floor, "mod" to version(), "otherMods" to OtherMods.installed.joinToString())
            PartyTracker.readTab(client)
        }
        judgeStart()
        val placed = PartyTracker.locate(client, map, DungeonSession.runTicks)
        RoomTracker.sample(map, placed, SAMPLE_TICKS)
        RoomTracker.onCrypts(PartyTracker.crypts, placed)
        if (ticks % 20 == 0 && Config.otherMods) RoomTracker.onSynced(NoammMap.roomSecrets())
    }

    /** Whether the run was already going, by the first totals the tab list shows. */
    private fun judgeStart() {
        if (judged) return
        val secrets = PartyTracker.floorSecrets
        val crypts = PartyTracker.crypts
        if (secrets == null && crypts == null && DungeonSession.runTicks < START_TICKS) return
        judged = true
        DungeonSession.late = (secrets ?: 0) > START_SECRETS || (crypts ?: 0) > START_CRYPTS
        if (DungeonSession.late) RoomTracker.skipCrypts(crypts)
        RunLog.event("start", "late" to DungeonSession.late, "secrets" to secrets, "crypts" to crypts)
    }

    private fun onActionBar(text: String) {
        if (!DungeonSession.calibrated || ended) return
        val player = Minecraft.getInstance().player ?: return
        RoomTracker.onActionBar(text, DungeonGrid.physicalRoomPos(player.x, player.z))
    }

    private fun onChat(text: String) {
        RunSummary.onOtherMod(text)
        if (DungeonSession.floor == null) return
        hear(text, ScoreTime.Source.PARTY)
        fun name(player: String) = if (player == ChatEvents.SELF) PartyTracker.self.orEmpty() else player
        if (!ended) BonusKills.onChat(text, PartyTracker.self, PartyTracker.members().mapTo(HashSet()) { it.name }, DungeonSession.runTicks)
        if (ChatEvents.isWatcher(text)) BloodCamp.said(text.trim(), ServerTicks.count)
        when (val event = ChatEvents.parse(text)) {
            null -> Unit
            is ChatEvents.Event.Death -> PartyTracker.onDeath(name(event.player), DungeonSession.runTicks)
            is ChatEvents.Event.Revived -> PartyTracker.onRevive(name(event.player), DungeonSession.runTicks)
            is ChatEvents.Event.BloodOpen -> BloodCamp.open(ServerTicks.count, System.currentTimeMillis(), event.greeting)
            ChatEvents.Event.BloodDone -> {
                BloodCamp.done(ServerTicks.count, System.currentTimeMillis())
                RoomTracker.onBloodDone()
            }
            is ChatEvents.Event.Solved -> if (!ended) RoomTracker.onSolved(event.puzzle, name(event.player), event.done)
            ChatEvents.Event.RunEnd -> if (!ended && DungeonSession.calibrated) {
                ended = true
                ScoreTime.close()
                RunSummary.begin()
            }
        }
    }

    /** The run is over for this client, finished or not. */
    private fun leave(wait: Boolean = false) {
        if (ended) RunSummary.finish() else if (DungeonSession.calibrated) RunSummary.abandon()
        RunLog.finish(DungeonSession.floor, DungeonSession.calibrated, wait)
        if (wait) RunStore.flush()
        ended = false
        judged = false
        DungeonSession.reset()
        PartyTracker.reset()
        RoomTracker.reset()
        BloodCamp.reset()
        ScoreTime.reset()
        BonusKills.reset()
        RunSummary.left()
    }

    /** `/sa score`: the standings as they are right now. */
    private fun scoreNow(): Int {
        when {
            DungeonSession.calibrated && !ended -> RunSummary.print(RunSummary.score())
            else -> RunStore.latest?.let { RunSummary.print(it) } ?: RunSummary.say("no run to score yet")
        }
        return 1
    }

    /** On the next tick: the chat screen closes after the command returns and would take ours with it. */
    private fun open(tab: SighteScreen.Tab?): Int {
        val client = Minecraft.getInstance()
        client.schedule { client.gui.setScreen(SighteScreen(tab ?: SighteScreen.Tab.RUN)) }
        return 1
    }

    companion object {
        const val ID = "sighteaddons"
        val LOGGER = LoggerFactory.getLogger(ID)!!

        /** A fifth of a second: far below the shortest stay that counts. */
        private const val SAMPLE_TICKS = 4

        /** What a party can have by the time the first totals show, and how long those may take. */
        private const val START_SECRETS = 4
        private const val START_CRYPTS = 2
        private const val START_TICKS = 100

        internal fun plain(text: String): String = ChatFormatting.stripFormatting(text).orEmpty()

        fun version(): String = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(ID)
            .map { it.metadata.version.friendlyString }.orElse("?")

        /** Chat that never came from the server, from `ChatComponentMixin`. */
        @JvmStatic
        fun onLocalChat(text: String) {
            RunSummary.onOtherMod(text, local = true)
            hear(text, ScoreTime.Source.CHAT)
        }

        /** From `LivingEntityMixin`. Only these two floors have a Mimic, and it is never outside the rooms. */
        @JvmStatic
        fun onBabyZombieDeath(x: Double, z: Double) {
            if (!DungeonSession.calibrated || DungeonSession.floor?.takeLast(1) !in MIMIC_FLOORS) return
            val near = RoomTracker.inRoom(DungeonGrid.physicalRoomPos(x, z), PartyTracker.members().filter { it.alive })
            BonusKills.onMimicSeen(near.map { it.name }, DungeonSession.runTicks)
        }

        private val MIMIC_FLOORS = setOf("6", "7")

        /** Any title, from `HudMixin`. */
        @JvmStatic
        fun onTitle(text: String) = hear(text, ScoreTime.Source.TITLE)

        private fun hear(text: String, from: ScoreTime.Source) {
            if (DungeonSession.calibrated) ScoreTime.hear(text, from, DungeonSession.runTicks)
        }
    }
}

package sighteaddons

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import sighteaddons.ChatEvents.Event

/** Line shapes as published mods match them on the live server; codes are stripped as the listener does. */
class ChatEventsTest {
    private fun parse(raw: String) = ChatEvents.parse(SighteAddons.plain(raw))

    @Test
    fun `reads every death shape`() {
        assertEquals(Event.Death("Sighte"), parse("§c ☠ §r§7Sighte was killed by §r§cSkeleton Grunt§r§7 and became a ghost.§r"))
        assertEquals(Event.Death("Sighte"), parse(" ☠ Sighte died and became a ghost."))
        assertEquals(Event.Death("Sighte"), parse(" ☠ Sighte disconnected from the Dungeon and became a ghost."))
        assertEquals(Event.Death("You"), parse(" ☠ You were killed by Watcher and became a ghost."))
    }

    @Test
    fun `nobody dies because somebody typed it`() {
        assertNull(parse("Party > [MVP+] Troll: ☠ Sighte was killed by Bonzo and became a ghost."))
        assertNull(parse("[MVP+] Troll: ☠ Sighte was killed by Bonzo and became a ghost."))
    }

    @Test
    fun `reads a revive`() {
        assertEquals(Event.Revived("Sighte"), parse(" ❣ Sighte was revived by Healer!"))
        assertEquals(Event.Revived("Sighte"), parse(" ❣ Sighte was revived!"))
    }

    @Test
    fun `reads both ends of the blood camp`() {
        assertEquals(Event.BloodOpen(false), parse("§cThe BLOOD DOOR has been opened!§r"))
        assertEquals(Event.BloodOpen(true), parse("[BOSS] The Watcher: Ah, we meet again..."))
        assertEquals(Event.BloodOpen(true), parse("[BOSS] The Watcher: Some greeting nobody has seen yet."))
        assertEquals(Event.BloodDone, parse("§c[BOSS] The Watcher§f: You have proven yourself. You may pass.§r"))
        assertNull(parse("Sighte: [BOSS] The Watcher: You have proven yourself. You may pass."))
        assertNull(parse("Sighte: The BLOOD DOOR has been opened!"))
    }

    @Test
    fun `reads the headline of the results`() {
        for (line in listOf(
            "                      The Catacombs - Floor VII", "   Master Mode The Catacombs - Floor III",
            "Master Mode Catacombs - Floor VII", "The Catacombs - Entrance",
        )) assertEquals(Event.RunEnd, parse(line), line)
        assertNull(parse("Party > Sighte: The Catacombs - Floor VII"))
        assertNull(parse("The Catacombs (F7)"))
    }

    @Test
    fun `ignores ordinary chat`() {
        assertNull(parse(""))
        assertNull(parse("§9Party §8> §b[MVP§d+§b] Sighte§f: gg"))
        assertNull(parse("§e[NPC] §bMort§f: §rHere, I found this map when I first entered the dungeon."))
    }
}

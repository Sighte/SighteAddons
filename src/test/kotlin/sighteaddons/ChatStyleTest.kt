package sighteaddons

import com.google.gson.JsonParser
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FontDescription
import net.minecraft.network.chat.HoverEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sighteaddons.chat.ChatDesigns
import sighteaddons.chat.ChatMap
import sighteaddons.chat.ChatStyle

class ChatStyleTest {
    private val long = listOf("MasterOfDungeons", "WWilliamHawkMWMW", "xX_Healbot_99_Xx", "ArcherQueen_2016", "Bloodcamper_Mage")
    private val classes = listOf("Berserk", "Healer", "Archer", "Tank", "Mage")

    private fun run(blood: Double? = 47.5, players: Int = 5, mage: Boolean = true, self: String? = null, score: Boolean = true, late: Boolean = false, clear: Int? = null): RunRecord {
        val names = long.take(players - 1) + long.last()
        val party = names.mapIndexed { i, name -> ClearScore.Player(name, if (i == names.lastIndex) (if (mage) "Mage" else "Tank") else classes[i], 2) }
        val rooms = (0 until 6).flatMap { z -> (0 until 6).map { x -> Pos(-200 + x * 32, -200 + z * 32) } }.mapIndexed { i, cell ->
            val last = i == 35
            val who = names[i % (names.size - 1).coerceAtLeast(1)]
            RunRecord.Room(
                if (last) "BLOOD" else "NORMAL", listOf(cell), 100 + i,
                ClearScore.Room(if (last) "Blood" else "Room $i", if (last) 0.0 else 0.75, score, mapOf((if (last) long.last() else who) to 900), secrets = 1, maxSecrets = 3, blood = last),
            )
        }
        return RunRecord(0, "M7", true, late, 5000, self, party, rooms, blood, 10, 1000, 60, emptyMap(), emptyMap(), emptyList(), doors, listOf(Pos(-8, -200)), clear?.let { ScoreTime.Reached(it * 20, it) })
    }

    /** One in every wall, the outer ones too. */
    private val doors = (0 until 6).flatMap { z -> (0 until 6).map { x -> Pos(-200 + x * 32, -200 + z * 32) } }
        .flatMap { cell -> listOf(true, false).map { Door(cell, it, Door.Kind.entries[(cell.x and 63) / 32], if (it) 40 else null) } }

    /** What our own fonts really measure. Minecraft's is taken as six pixels a letter, which is its widest. */
    private val glyphs = HashMap<Int, Float>().also { out ->
        val font = JsonParser.parseString(resource("font/chat/glyphs.json").decodeToString()).asJsonObject
        for (provider in font.getAsJsonArray("providers").map { it.asJsonObject }) {
            provider.getAsJsonObject("advances")?.entrySet()?.forEach { out[it.key.codePointAt(0)] = it.value.asFloat }
            val chars = provider.getAsJsonArray("chars")?.single()?.asString ?: continue
            val image = javax.imageio.ImageIO.read(resource("textures/" + provider["file"].asString.removePrefix("sighteaddons:")).inputStream())
            val cell = image.width / chars.length
            chars.forEachIndexed { i, char ->
                val drawn = (0 until cell).lastOrNull { x -> (0 until image.height).any { image.getRGB(i * cell + x, it) ushr 24 != 0 } }
                out[char.code] = (drawn ?: -1) + 2f
            }
        }
    }

    private val letters = HashMap<String, java.awt.Font>()
    private val exact = java.awt.font.FontRenderContext(null, true, true)

    private fun letter(font: String, char: Char): Float {
        val type = letters.getOrPut(font) {
            val ttf = JsonParser.parseString(resource("font/$font.json").decodeToString()).asJsonObject.getAsJsonArray("providers")[1].asJsonObject
            java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, resource("font/" + ttf["file"].asString.removePrefix("sighteaddons:")).inputStream())
                .deriveFont(ttf["size"].asFloat)
        }
        assertTrue(type.canDisplay(char), "$font has no $char")
        return type.getStringBounds(char.toString(), exact).width.toFloat()
    }

    private fun resource(path: String) = javaClass.getResourceAsStream("/assets/sighteaddons/$path")!!.readAllBytes()

    private fun pieces(line: Component) = line.toFlatList()

    private fun steps(line: Component) = pieces(line).flatMap { piece ->
        val font = (piece.style.font as? FontDescription.Resource)?.id?.path?.takeIf { it.startsWith("chat/") }
        piece.string.map { if (font == "chat/glyphs") glyphs.getValue(it.code) else if (font != null) letter(font, it) else 6f }
    }

    private fun measure(line: Component): Float = steps(line).sum()

    /** The furthest a line ever gets, steps back included: that is where chat would break it. */
    private fun reach(line: Component): Float = steps(line).runningFold(0f, Float::plus).max()

    private fun lines(style: ChatStyle, run: RunRecord, width: Int = 320) = style.lines(run, width, ::measure)

    @Test
    fun `no line is wider than the chat, which would tear the picture apart`() = (ChatStyle.entries - ChatStyle.TEXT).forEach { style ->
        for (width in 230..330) for (run in listOf(run(), run(61.0), run(null), run(mage = false), run(players = 2), run(late = true), run(score = false), run(clear = 754), run(late = true, clear = 754), run(players = 1, clear = 754), run(players = 1, mage = false, clear = 754))) {
            val lines = lines(style, run, width)
            if (lines.map { it.string } == RunSummary.lines(run).map { it.string }) continue
            assertTrue(lines.size <= 10, "$style has ${lines.size} lines")
            lines.forEachIndexed { i, line -> assertTrue(reach(line) <= width, "$style $width line $i is ${reach(line)}") }
        }
    }

    @Test
    fun `a full party fits a chat of the default width`() = (ChatStyle.entries - ChatStyle.TEXT).forEach { style ->
        assertFalse(lines(style, run()).first().string.startsWith("Clear Score"))
    }

    @Test
    fun `the map's score is in every design at the default width, the longest too`() = ChatStyle.entries.forEach { style ->
        assertTrue(lines(style, run()).any { "Super Hard" in it.string }, "$style")
        val cleared = lines(style, run(clear = 194))
        assertTrue(cleared.any { "Super Hard" in it.string }, "$style")
        assertTrue(cleared.any { "3:14" in it.string }, "$style")
    }

    @Test
    fun `a chat too narrow, an empty run and a Mage alone still print something`() = ChatStyle.entries.forEach { style ->
        assertTrue(lines(style, run(), 60).first().string.startsWith("Clear Score"))
        val empty = RunRecord(0, "E", true, false, 10, null, emptyList(), emptyList(), null, null, null, null, emptyMap(), emptyMap(), emptyList())
        assertTrue(lines(style, empty).isNotEmpty())
        assertTrue(lines(style, run(players = 1)).isNotEmpty())
    }

    @Test
    fun `somebody who left before their class was known does not break it`() = ChatStyle.entries.forEach { style ->
        val run = run()
        val fewer = RunRecord(0, "M7", true, false, 5000, null, run.players.drop(1), run.rooms, 47.5, 10, 1000, 60, emptyMap(), emptyMap(), emptyList())
        assertTrue(lines(style, fewer).size > 3)
    }

    private fun clicks(lines: List<Component>) = lines.flatMap(::pieces).mapNotNull { it.style.clickEvent }.toSet()

    @Test
    fun `the kick is typed, never sent, and only offered past a minute and against somebody else`() = ChatStyle.entries.forEach { style ->
        val kick = ClickEvent.SuggestCommand("/p kick ${long.last()}")
        assertTrue(kick in clicks(lines(style, run(61.0))))
        assertFalse(kick in clicks(lines(style, run(59.0))))
        assertFalse(kick in clicks(lines(style, run(61.0, self = long.last()))))
        assertEquals(setOf(ClickEvent.RunCommand("/sa")), clicks(lines(style, run())))
    }

    @Test
    fun `everybody can be pointed at`() = ChatStyle.entries.forEach { style ->
        val shown = lines(style, run()).flatMap(::pieces).mapNotNull { (it.style.hoverEvent as? HoverEvent.ShowText)?.value?.string }.toSet()
        for (name in long) assertTrue(shown.any { it.startsWith(name) }, name)
    }

    @Test
    fun `a saved design is found again, and an unknown one is the map`() {
        for (style in ChatStyle.entries) assertEquals(style, ChatStyle.of(style.name))
        for (name in listOf(null, "", "map", "PIE")) assertEquals(ChatStyle.MAP, ChatStyle.of(name))
    }

    @Test
    fun `the cells of a shared room are split by the shares`() {
        val cells = List(4) { Pos(-200 + it * 32, -200) }
        val room = ClearScore.Room("Hall", 1.5, true, mapOf("A" to 300, "B" to 100))
        val run = RunRecord(
            0, "F7", true, false, 100, null, listOf(ClearScore.Player("A", "Archer"), ClearScore.Player("B", "Tank")),
            listOf(RunRecord.Room("NORMAL", cells, 50, room)), null, null, null, null, emptyMap(), emptyMap(), emptyList(),
        )
        assertEquals(listOf("Archer", "Archer", "Archer", "Tank"), cells.map { ChatMap.owners(run)[it] })
    }

    @Test
    fun `the bar is as wide as it should be and leaves everybody room for a name`() {
        for (values in listOf(listOf(20.0, 1.0, 1.0, 1.0, 0.0), listOf(0.0, 0.0), listOf(5.0), listOf(9.0, 8.0, 3.0))) {
            val widths = ChatDesigns.shares(values, 312)
            assertEquals(312, widths.sum())
            assertTrue(widths.all { it >= 42 })
        }
    }
}

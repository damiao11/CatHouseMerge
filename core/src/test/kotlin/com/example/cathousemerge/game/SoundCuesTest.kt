package com.example.cathousemerge.game

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundCuesTest {
    private val content = ContentParser.parse { File("docs/data", it).readText() }
    private val engine = GameEngine(content)
    private val now = 1_000_000L

    private fun cues(state: GameState, action: GameAction, random: Double = 0.0): Pair<GameState, AudioCues> {
        val result = engine.reduce(state, action, now, random)
        return result.state to SoundCues.forAction(engine, action, state, result)
    }

    private fun board(day: Int = 1, vararg entries: Pair<Int, Piece>): GameState {
        val cells = MutableList<Piece?>(BOARD_SIZE) { null }
        entries.forEach { (index, piece) -> cells[index] = piece }
        val base = if (day == 1) engine.newGame(now) else engine.reduce(engine.newGame(now), GameAction.DebugJump(day), now).state
        return base.copy(board = cells, bubble = emptyList(), nextUid = 500, energyAt = now)
    }

    private fun item(uid: Long, chain: String = "wood", level: Int = 1) = Piece(uid, chain, level, PieceKind.ITEM)
    private fun generator(uid: Long, chain: String = "wood", level: Int = 1) = Piece(uid, chain, level, PieceKind.GENERATOR)

    @Test
    fun everyCueFileIsShippedInTheAudioFolder() {
        val root = File("android-assets/audio")
        val files = Sfx.entries.map { it.file } + MusicTrack.entries.map { it.file } +
            Ambience.entries.map { it.file } + Sting.entries.map { it.file }
        files.forEach { assertTrue("缺少音频 $it", File(root, it).isFile) }
        // Every sfx file on disk is reachable from code, so nothing silently goes unused.
        val onDisk = File(root, "sfx").list().orEmpty().map { "sfx/$it" }.toSet()
        assertEquals(onDisk, Sfx.entries.map { it.file }.toSet())
    }

    @Test
    fun generatorTapsUseTheirMaterialAndEmptyEnergyIsAudible() {
        val (_, light) = cues(board(10, 0 to generator(1, "light")), GameAction.Spawn(0))
        assertEquals(listOf(Sfx.GEN_TAP_GLASS), light.sfx)
        val lastPoint = board(1, 0 to generator(1)).copy(energy = 1)
        val (spent, last) = cues(lastPoint, GameAction.Spawn(0))
        assertEquals(listOf(Sfx.GEN_TAP_WOOD, Sfx.ENERGY_EMPTY), last.sfx)
        assertEquals(listOf(Sfx.ENERGY_EMPTY), cues(spent, GameAction.Spawn(0)).second.sfx)
        val full = board(1, *Array(BOARD_SIZE) { it to (if (it == 0) generator(1) else item(10L + it, "wood", 6)) })
        assertEquals(listOf(Sfx.GEN_BLOCKED), cues(full, GameAction.Spawn(0)).second.sfx)
    }

    @Test
    fun mergesScaleWithTheResultingLevelAndRejectionsThud() {
        assertEquals(listOf(Sfx.MERGE_LOW), cues(board(1, 0 to item(1), 1 to item(2)), GameAction.Move(0, 1)).second.sfx)
        assertEquals(listOf(Sfx.MERGE_MID), cues(board(1, 0 to item(1, level = 3), 1 to item(2, level = 3)), GameAction.Move(0, 1)).second.sfx)
        assertEquals(listOf(Sfx.MERGE_HIGH), cues(board(1, 0 to item(1, level = 5), 1 to item(2, level = 5)), GameAction.Move(0, 1)).second.sfx)
        assertEquals(listOf(Sfx.GEN_UPGRADE), cues(board(4, 0 to generator(1), 1 to generator(2)), GameAction.Move(0, 1)).second.sfx)
        assertEquals(listOf(Sfx.MERGE_INVALID), cues(board(1, 0 to item(1), 1 to item(2, level = 2)), GameAction.Move(0, 1)).second.sfx)
        assertEquals(listOf(Sfx.ITEM_DROP), cues(board(1, 0 to item(1)), GameAction.Move(0, 5)).second.sfx)
    }

    @Test
    fun aMergeThatCompletesAnOrderChimesOnce() {
        // o1_1 needs six wood_2: five on the board plus one merged now.
        val pieces = (0 until 5).map { (10 + it) to item(20L + it, level = 2) } + listOf(0 to item(1), 1 to item(2))
        val (ready, merged) = cues(board(1, *pieces.toTypedArray()), GameAction.Move(0, 1))
        assertEquals(listOf(Sfx.MERGE_LOW, Sfx.ORDER_READY), merged.sfx)
        val (_, delivered) = cues(ready, GameAction.Deliver("o1_1"))
        assertEquals(listOf(Sfx.ORDER_COMPLETE), delivered.sfx)
        assertEquals(listOf(Sfx.UI_ERROR), cues(board(1), GameAction.Deliver("o1_1")).second.sfx)
    }

    @Test
    fun warehouseAndBubbleSoundsFollowTheOutcome() {
        val day4 = board(4, 0 to item(1))
        val (stored, store) = cues(day4, GameAction.Store(0))
        assertEquals(listOf(Sfx.STORE_ITEM), store.sfx)
        assertEquals(listOf(Sfx.RETRIEVE_ITEM), cues(stored, GameAction.Retrieve(1)).second.sfx)
        val full = day4.copy(warehouse = List(6) { item(100L + it) })
        assertEquals(listOf(Sfx.WAREHOUSE_FULL), cues(full, GameAction.Store(0)).second.sfx)
        assertEquals(listOf(Sfx.UI_ERROR), cues(board(1, 0 to item(1)), GameAction.Store(0)).second.sfx)
        val bubble = engine.newGame(now)
        assertEquals(listOf(Sfx.BUBBLE_PLACE), cues(bubble, GameAction.TakeBubble(bubble.bubble.first().uid)).second.sfx)
    }

    @Test
    fun chapterRepairsAndTheFinaleCarryStings() {
        val (_, step) = cues(board(4), GameAction.Build)
        assertEquals(listOf(Sfx.BUILD_STEP), step.sfx)
        assertNull(step.sting)
        val (_, chapter) = cues(board(6), GameAction.Build)
        assertEquals(listOf(Sfx.BUILD_REVEAL, Sfx.BUBBLE_APPEAR), chapter.sfx)
        assertEquals(Sting.CHAPTER, chapter.sting)
        val (_, room) = cues(board(9), GameAction.Build)
        assertNull(room.sting)

        var last = board(24)
        content.ordersForDay(24).forEach { order ->
            last = engine.reduce(last, GameAction.DebugFillOrder(order.id), now).state
            last = engine.reduce(last, GameAction.Deliver(order.id), now).state
        }
        last = engine.reduce(last, GameAction.Build, now).state
        val (finished, ending) = cues(last, GameAction.NextDay)
        assertTrue(finished.completed)
        assertEquals(Sting.ENDING, ending.sting)
        assertEquals(listOf(Sfx.UI_ERROR), cues(board(2), GameAction.NextDay).second.sfx)
    }

    @Test
    fun musicAndAmbienceFollowTheDayAndTitle() {
        assertEquals(MusicTrack.TITLE, SoundCues.music(20, onTitle = true))
        assertEquals(MusicTrack.DAY, SoundCues.music(18, onTitle = false))
        assertEquals(MusicTrack.NIGHT, SoundCues.music(19, onTitle = false))
        assertEquals(MusicTrack.NIGHT, SoundCues.music(21, onTitle = false))
        assertEquals(MusicTrack.DAY, SoundCues.music(22, onTitle = false))
        assertEquals(Ambience.RAIN, SoundCues.ambience(1, onTitle = false))
        assertNull(SoundCues.ambience(1, onTitle = true))
        assertEquals(Ambience.BIRDS, SoundCues.ambience(17, onTitle = false))
        assertNull(SoundCues.ambience(5, onTitle = false))
        listOf("daju", "huahua", "tuanzi", "meiqiu", "ali", "huzi").forEach { assertTrue(SoundCues.cat(it) != null) }
        assertNull(SoundCues.cat("narrator"))
    }
}

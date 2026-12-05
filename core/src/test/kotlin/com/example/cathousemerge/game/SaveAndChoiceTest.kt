package com.example.cathousemerge.game

import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SaveAndChoiceTest {
    private val content = ContentParser.parse { File("docs/data", it).readText() }
    private val engine = GameEngine(content)
    private val now = 1_000_000L

    @Test
    fun choicePersistsAndOnlyTheSelectedBranchRemainsPlayable() {
        val state = engine.reduce(engine.newGame(now), GameAction.DebugJump(14), now).state
        val built = engine.reduce(state, GameAction.Build, now).state
        val selected = engine.reduce(built, GameAction.Choose("d14_choice_green"), now).state
        assertEquals("d14_choice_green", selected.choices[14])
        assertTrue("d14_choice_warm" in selected.seenDialogue)
        assertFalse("d14_choice_green" in selected.seenDialogue)
        assertEquals(selected, engine.reduce(selected, GameAction.Choose("d14_choice_warm"), now).state)
        val restored = Json.decodeFromString<GameState>(Json.encodeToString(selected))
        assertEquals(selected, restored)
        assertEquals(selected.board, restored.board)
        assertEquals(selected.bubble, restored.bubble)
    }

    @Test
    fun choicesMustBelongToTodayAndFollowTheBuildStep() {
        val state = engine.newGame(now)
        assertEquals(state, engine.reduce(state, GameAction.Choose("d14_choice_green"), now).state)
        val fourteenth = engine.reduce(state, GameAction.DebugJump(14), now).state
        assertEquals(fourteenth, engine.reduce(fourteenth, GameAction.Choose("d14_choice_green"), now).state)
    }

    @Test
    fun existingVersionOneSavesDefaultToNoChoices() {
        val original = engine.newGame(now)
        val encoded = Json.encodeToString(original)
        assertFalse(encoded.contains("choices"))
        assertEquals(emptyMap<Int, String>(), Json.decodeFromString<GameState>(encoded).choices)
    }

    @Test
    fun t6_discovery() {
        // Legacy save JSON without "discovered" decodes cleanly.
        val legacyJson = """{"version":1,"day":2,"coins":50,"energy":100,"energyAt":$now}"""
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString<GameState>(legacyJson)
        assertEquals(emptySet<String>(), decoded.discovered)

        // Backfill covers: (1) board/warehouse/bubble items & lower levels, (2) delivered orders & lower levels, (3) unlocked level 1s.
        val board = MutableList<Piece?>(BOARD_SIZE) { null }
        board[0] = Piece(1, "wood", 3, PieceKind.ITEM)
        val stateForBackfill = decoded.copy(
            day = 4,
            board = board,
            warehouse = listOf(Piece(2, "fabric", 2, PieceKind.ITEM)),
            bubble = listOf(Piece(3, "metal", 2, PieceKind.ITEM)),
            delivered = setOf("o1_1"),
        )
        val backfilled = engine.withDiscoveryBackfill(stateForBackfill)
        assertTrue(setOf("wood_1", "wood_2", "wood_3", "fabric_1", "fabric_2", "metal_1", "metal_2").all { it in backfilled.discovered })
        // Idempotent when called twice.
        assertEquals(backfilled, engine.withDiscoveryBackfill(backfilled))

        // First merge to wood_2 reports discovered = "wood_2"; second merge reports null.
        val mergeBoard = MutableList<Piece?>(BOARD_SIZE) { null }
        mergeBoard[0] = Piece(10, "wood", 1, PieceKind.GENERATOR)
        mergeBoard[1] = Piece(11, "wood", 1, PieceKind.ITEM)
        mergeBoard[2] = Piece(12, "wood", 1, PieceKind.ITEM)
        mergeBoard[3] = Piece(13, "wood", 1, PieceKind.ITEM)
        mergeBoard[4] = Piece(14, "wood", 1, PieceKind.ITEM)
        val start = engine.newGame(now).copy(board = mergeBoard, nextUid = 15)
        val firstMerge = engine.reduce(start, GameAction.Move(1, 2), now)
        assertEquals("wood_2", firstMerge.discovered)
        assertTrue("wood_2" in firstMerge.state.discovered)
        val secondMerge = engine.reduce(firstMerge.state, GameAction.Move(3, 4), now)
        assertNull(secondMerge.discovered)

        // Spawning level 1 returns discovered = null.
        val spawnRes = engine.reduce(start, GameAction.Spawn(0), now, random = 0.0)
        assertEquals(GameEffect.SPAWN, spawnRes.effect)
        assertNull(spawnRes.discovered)
    }
}

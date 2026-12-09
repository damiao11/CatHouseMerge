package com.example.cathousemerge.game

import java.io.File
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class IterationFeedbackTest {
    private val content = ContentParser.parse { File("docs/data", it).readText() }
    private val now = 1_000_000L
    private fun item(uid: Long, chain: String = "wood") = Piece(uid, chain, 1, PieceKind.ITEM)
    private fun generator(uid: Long, chain: String = "wood", level: Int = 1) = Piece(uid, chain, level, PieceKind.GENERATOR)
    private fun state(vararg entries: Pair<Int, Piece>): GameState {
        val board = MutableList<Piece?>(BOARD_SIZE) { null }
        entries.forEach { (index, piece) -> board[index] = piece }
        return GameState(board = board, energyAt = now, nextUid = 100)
    }
    private fun order(id: String, vararg requirements: Requirement) = OrderDef(id, 1, "normal", requirements.toList(), 10, 10)
    private fun engine(vararg orders: OrderDef): GameEngine = GameEngine(content.copy(
        orders = orders.toList(), days = listOf(content.day(1).copy(orderIds = orders.map(OrderDef::id))),
    ))

    @Test fun surroundedGeneratorUsesNearestEmptyThenTopThenLeft() {
        val game = GameEngine(content)
        val board = MutableList<Piece?>(BOARD_SIZE) { item(it.toLong() + 1) }
        board[24] = generator(80)
        listOf(10, 22, 26, 38, 62).forEach { board[it] = null }
        val initial = state().copy(board = board)
        val result = game.reduce(initial, GameAction.Spawn(24), now, 0.0)
        assertEquals(GameEffect.SPAWN, result.effect)
        assertEquals(149, result.state.energy)
        assertEquals(100L, result.state.board[10]?.uid)
        assertNull(result.state.board[22])
        val tie = board.toMutableList()
        listOf(10, 22, 26, 38).forEach { tie[it] = item(it.toLong() + 1) }
        tie[8] = null
        tie[12] = null
        assertEquals(100L, game.reduce(initial.copy(board = tie), GameAction.Spawn(24), now, 0.0).state.board[8]?.uid)
    }

    @Test fun anySingleEmptyCellCanReceiveAnItemFromAnyGeneratorPosition() {
        val game = GameEngine(content)
        for (generatorIndex in 0 until BOARD_SIZE) {
            for (empty in 0 until BOARD_SIZE) {
                if (empty == generatorIndex) continue
                val board = MutableList<Piece?>(BOARD_SIZE) { item(it.toLong() + 1) }
                board[generatorIndex] = generator(90)
                board[empty] = null
                val result = game.reduce(state().copy(board = board), GameAction.Spawn(generatorIndex), now, 0.0)
                assertEquals("generator=$generatorIndex empty=$empty", 100L, result.state.board[empty]?.uid)
                assertEquals(149, result.state.energy)
            }
        }
    }

    @Test fun nearestOrderCanMarkAnItemSatisfiedBeforeTheWholeCardIsReady() {
        val far = order("far", Requirement("wood", 1, 3), Requirement("metal", 1, 1))
        val near = order("near", Requirement("wood", 1, 1), Requirement("fabric", 1, 1))
        val game = engine(far, near)
        val board = state(0 to item(1))
        val feedback = game.itemDemandFeedback(board).getValue("wood_1")
        assertEquals("near", feedback.orderId)
        assertTrue(feedback.satisfied)
        assertEquals(1, feedback.orderRemaining)
        assertFalse(game.isOrderReady(board, near))
    }

    @Test fun tiedOrdersFollowDisplayOrderAndDeliveredOrdersAreIgnored() {
        val first = order("first", Requirement("wood", 1, 2))
        val second = order("second", Requirement("wood", 1, 1), Requirement("metal", 1, 1))
        val game = engine(first, second)
        val board = state(0 to item(1))
        assertEquals("first", game.itemDemandFeedback(board).getValue("wood_1").orderId)
        assertFalse(game.itemDemandFeedback(board).getValue("wood_1").satisfied)
        val after = board.copy(delivered = setOf("first"))
        assertEquals("second", game.itemDemandFeedback(after).getValue("wood_1").orderId)
        assertTrue(game.itemDemandFeedback(after).getValue("wood_1").satisfied)
        assertTrue(game.itemDemandFeedback(after.copy(delivered = setOf("first", "second"))).isEmpty())
    }

    @Test fun warehouseAndToolsNeverCountTowardDemandAndDuplicateRequirementsCannotReuseItems() {
        val request = order("duplicate", Requirement("wood", 1, 1), Requirement("wood", 1, 1))
        val game = engine(request)
        val board = state(0 to item(1), 1 to generator(2)).copy(warehouse = listOf(item(3)))
        assertEquals(listOf(1, 0), game.orderProgress(board, request))
        assertEquals(1, game.itemDemandFeedback(board).getValue("wood_1").available)
        assertEquals(2, game.itemDemandFeedback(board).getValue("wood_1").required)
        assertFalse(game.itemDemandFeedback(board).getValue("wood_1").satisfied)
        val full = state(0 to item(1), 1 to item(2))
        assertTrue(game.isOrderReady(full, request))
        assertTrue(game.itemDemandFeedback(full).getValue("wood_1").satisfied)
    }

    @Test fun hintsPreferCurrentRoomThenHighestLevelThenBoardOrder() {
        val board = state(0 to generator(1, "wood", 5), 1 to generator(2, "fabric", 1), 2 to generator(3, "fabric", 2), 3 to generator(4, "fabric", 2)).board
        assertEquals("fabric", GeneratorHints.mainChain(content, 8))
        assertEquals(3L, GeneratorHints.at(board, "fabric", 10, 3_000, 0, emptyMap())?.uid)
        assertEquals(1L, GeneratorHints.at(board, "metal", 10, 3_000, 0, emptyMap())?.uid)
    }

    @Test fun hintsWaitThreeSecondsPulseWithCenteredBadgeAndPauseForTenSeconds() {
        val board = state(0 to generator(1)).board
        fun hint(time: Long) = GeneratorHints.at(board, "wood", 1, time, 0, emptyMap())!!
        assertEquals(GeneratorHintPhase.WAITING, hint(2_999).phase)
        assertEquals(0f, hint(2_999).badgeAlpha, 0.0001f)
        assertEquals(1f, hint(2_999).scale, 0.0001f)

        assertEquals(GeneratorHintPhase.BADGE, hint(3_000).phase)
        assertEquals(0f, hint(3_000).badgeAlpha, 0.0001f)
        assertEquals(1f, hint(3_000).scale, 0.0001f)

        assertEquals(GeneratorHintPhase.BADGE, hint(3_400).phase)
        assertEquals(1f, hint(3_400).badgeAlpha, 0.0001f)
        assertTrue(hint(3_400).scale > 1f)

        assertEquals(GeneratorHintPhase.BADGE, hint(4_200).phase)
        assertEquals(1.07f, hint(4_200).scale, 0.0001f)
        assertEquals(1f, hint(4_200).badgeAlpha, 0.0001f)

        assertEquals(GeneratorHintPhase.BADGE, hint(5_200).phase)
        assertEquals(0.5f, hint(5_200).badgeAlpha, 0.0001f)

        assertEquals(GeneratorHintPhase.WAITING, hint(5_400).phase)
        assertEquals(1f, hint(5_400).scale, 0.0001f)
        assertEquals(0f, hint(5_400).badgeAlpha, 0.0001f)

        assertEquals(GeneratorHintPhase.BADGE, hint(7_000).phase)
        assertNull(GeneratorHints.at(board, "wood", 1, 9_999, 0, mapOf(1L to 0L)))
        assertNotNull(GeneratorHints.at(board, "wood", 1, 10_000, 0, mapOf(1L to 0L)))
    }

    @Test fun generatorSelectionMatchesStablePriorityAcrossMixedBoardsAndCooldowns() {
        val random = Random(42)
        repeat(200) {
            val board = List<Piece?>(BOARD_SIZE) { index ->
                when (random.nextInt(4)) {
                    0 -> null
                    1 -> item(index.toLong() + 1)
                    else -> generator(index.toLong() + 1, if (random.nextBoolean()) "wood" else "fabric", random.nextInt(1, 6))
                }
            }
            val taps = board.filterNotNull().filter { random.nextBoolean() }.associate { it.uid to 1L }
            val expected = board.filterNotNull().filter {
                it.kind == PieceKind.GENERATOR && it.uid !in taps
            }.sortedWith(compareByDescending<Piece> { it.chain == "fabric" }.thenByDescending { it.level }).firstOrNull()
            assertEquals(expected?.uid, GeneratorHints.at(board, "fabric", 10, 10_000, 0, taps)?.uid)
        }
    }

    @Test fun orderProgressDoesNotConsumeTheSharedInventory() {
        val available = mapOf("wood_1" to 2, "metal_1" to 1)
        val duplicate = order("duplicate", Requirement("wood", 1, 2), Requirement("wood", 1, 1))
        val other = order("other", Requirement("wood", 1, 1), Requirement("metal", 1, 1))
        assertEquals(listOf(2, 0), duplicate.progress(available))
        assertEquals(listOf(1, 1), other.progress(available))
        assertEquals(mapOf("wood_1" to 2, "metal_1" to 1), available)
    }

    @Test fun activeGesturesAndScrollingSuspendEveryGeneratorHint() {
        val board = state(0 to generator(1)).board
        for (energy in listOf(0, 10)) {
            for (reducedMotion in listOf(false, true)) {
                assertNull(GeneratorHints.at(board, "wood", energy, 5_300, 0, emptyMap(), reducedMotion, interactionInProgress = true))
            }
        }
        // The UI restarts idle timing when the last touch or inertial scroll ends.
        assertEquals(GeneratorHintPhase.WAITING, GeneratorHints.at(board, "wood", 10, 7_999, 5_000, emptyMap())?.phase)
        assertEquals(GeneratorHintPhase.BADGE, GeneratorHints.at(board, "wood", 10, 8_000, 5_000, emptyMap())?.phase)
    }

    @Test fun gesturePausePreservesGlowTimingAndGeneratorCooldown() {
        val board = state(0 to generator(1, level = 2), 1 to generator(2)).board
        val taps = mapOf(1L to 4_000L)
        assertNull(GeneratorHints.at(board, "wood", 10, 11_200, 7_000, taps, interactionInProgress = true))
        val resumed = GeneratorHints.at(board, "wood", 10, 11_200, 7_000, taps)!!
        assertEquals(2L, resumed.uid)
        assertEquals(GeneratorHintPhase.BADGE, resumed.phase)
        assertEquals(1.07f, resumed.scale, 0.0001f)
        assertEquals(1f, resumed.badgeAlpha, 0f)
        assertEquals(1L, GeneratorHints.at(board, "wood", 10, 14_000, 7_000, taps)?.uid)
    }

    @Test fun lowEnergyAndReducedMotionNeverPulse() {
        val board = state(0 to generator(1)).board
        val noEnergy = GeneratorHints.at(board, "wood", 0, 4_200, 0, emptyMap())!!
        assertEquals(GeneratorHintPhase.NO_ENERGY, noEnergy.phase)
        assertEquals(1f, noEnergy.scale, 0f)
        val reduced = GeneratorHints.at(board, "wood", 10, 4_200, 0, emptyMap(), reducedMotion = true)!!
        assertEquals(GeneratorHintPhase.BADGE, reduced.phase)
        assertEquals(1f, reduced.scale, 0f)
    }

    @Test fun t1_mergePairPriority() {
        // Empty board -> null.
        assertNull(MergeHints.find(content, List(BOARD_SIZE) { null }, emptySet(), "wood"))

        // Generators never pair, and max-level items never pair.
        val nonMergeBoard = state(
            0 to generator(1, "wood", 1),
            1 to generator(2, "wood", 1),
            2 to Piece(3, "wood", 6, PieceKind.ITEM),
            3 to Piece(4, "wood", 6, PieceKind.ITEM),
        ).board
        assertNull(MergeHints.find(content, nonMergeBoard, emptySet(), "wood"))

        // Priority 1: nextId in demandedItemIds beats mainChain & lower level & closer distance.
        val p1 = state(
            0 to Piece(1, "wood", 1, PieceKind.ITEM),
            1 to Piece(2, "wood", 1, PieceKind.ITEM),
            20 to Piece(3, "fabric", 2, PieceKind.ITEM),
            40 to Piece(4, "fabric", 2, PieceKind.ITEM),
        ).board
        assertEquals(MergePairHint(20, 40), MergeHints.find(content, p1, setOf("fabric_3"), "wood"))

        // Priority 2: mainChain beats lower level & closer distance when neither is demanded.
        val p2 = state(
            0 to Piece(1, "fabric", 1, PieceKind.ITEM),
            1 to Piece(2, "fabric", 1, PieceKind.ITEM),
            10 to Piece(3, "wood", 2, PieceKind.ITEM),
            30 to Piece(4, "wood", 2, PieceKind.ITEM),
        ).board
        assertEquals(MergePairHint(10, 30), MergeHints.find(content, p2, emptySet(), "wood"))

        // Priority 3: lower level beats closer distance.
        val p3 = state(
            0 to Piece(1, "wood", 2, PieceKind.ITEM),
            1 to Piece(2, "wood", 2, PieceKind.ITEM),
            10 to Piece(3, "wood", 1, PieceKind.ITEM),
            30 to Piece(4, "wood", 1, PieceKind.ITEM),
        ).board
        assertEquals(MergePairHint(10, 30), MergeHints.find(content, p3, emptySet(), "wood"))

        // Priority 4: closer Manhattan distance beats smaller indices.
        val p4 = state(
            0 to Piece(1, "wood", 1, PieceKind.ITEM),
            20 to Piece(2, "wood", 1, PieceKind.ITEM),
            30 to Piece(3, "fabric", 1, PieceKind.ITEM),
            31 to Piece(4, "fabric", 1, PieceKind.ITEM),
        ).board
        assertEquals(MergePairHint(30, 31), MergeHints.find(content, p4, emptySet(), null))

        // Priority 5: smaller index breaks equal-distance ties deterministically.
        val p5 = state(
            5 to Piece(1, "fabric", 1, PieceKind.ITEM),
            6 to Piece(2, "fabric", 1, PieceKind.ITEM),
            2 to Piece(3, "wood", 1, PieceKind.ITEM),
            3 to Piece(4, "wood", 1, PieceKind.ITEM),
        ).board
        assertEquals(MergePairHint(2, 3), MergeHints.find(content, p5, emptySet(), null))
    }

    @Test fun t5_awayMessage() {
        assertNull(awayMessage(0, 600_000L, false))
        assertNull(awayMessage(4, 480_000L, false))
        assertEquals("你离开了 10 分钟，体力恢复了 5 点", awayMessage(5, 600_000L, false))
        assertEquals("你离开了 2 小时 5 分钟，体力恢复了 62 点", awayMessage(62, (2 * 60 + 5) * 60_000L, false))
        assertEquals("你离开了 3 小时 0 分钟，体力已回满", awayMessage(90, 3 * 3_600_000L, true))
    }

    @Test fun advice_generatorHintsAndBoardAdvice() {
        val game = GameEngine(content)
        val genBoard = state(0 to generator(1, "wood", 1), 1 to generator(2, "wood", 1)).board
        assertNull(MergeHints.find(content, genBoard, emptySet(), "wood", generatorCap = 1))
        assertEquals(MergePairHint(0, 1), MergeHints.find(content, genBoard, emptySet(), "wood", generatorCap = 2))

        val day2Order = content.ordersForDay(2).first()
        val demandedReq = day2Order.req.first()
        val nearFullBoard = MutableList<Piece?>(BOARD_SIZE) { idx ->
            when (idx) {
                0 -> generator(1, "wood", 1)
                1 -> Piece(2, demandedReq.chain, demandedReq.level, PieceKind.ITEM)
                2 -> Piece(3, "wood", 3, PieceKind.ITEM)
                3 -> Piece(4, "wood", 1, PieceKind.ITEM)
                61, 62 -> null
                else -> Piece(100L + idx, "wood", 4, PieceKind.ITEM)
            }
        }
        val day1NearFull = GameState(day = 1, board = nearFullBoard, energyAt = now, nextUid = 300)
        assertNull(BoardAdvice.cheapestSellableIndex(game, day1NearFull))

        val day2PlentifulSpace = day1NearFull.copy(
            day = 2,
            board = nearFullBoard.toMutableList().apply { this[60] = null },
        )
        assertNull(BoardAdvice.cheapestSellableIndex(game, day2PlentifulSpace))

        val day2NearFull = day1NearFull.copy(day = 2)
        assertEquals(3, BoardAdvice.cheapestSellableIndex(game, day2NearFull))

        assertTrue(BoardAdvice.isLowEnergy(day2NearFull.copy(energy = 0)))
        assertTrue(BoardAdvice.isLowEnergy(day2NearFull.copy(energy = 9)))
        assertFalse(BoardAdvice.isLowEnergy(day2NearFull.copy(energy = 10)))
    }
}

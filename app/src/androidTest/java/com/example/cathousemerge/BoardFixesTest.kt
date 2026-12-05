package com.example.cathousemerge

import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cathousemerge.game.*
import com.example.cathousemerge.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Board fixes from the 2026-12-01 batch: narrow order rows (F1) and the day-one guide (F2). */
@RunWith(AndroidJUnit4::class)
class BoardFixesTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun content() = ContentParser.parse { name -> context.assets.open("content/$name").bufferedReader().use { it.readText() } }

    private fun dayOneState() = GameState(
        day = 1, coins = 0, energy = 60, energyAt = System.currentTimeMillis(),
        bubble = listOf(Piece(900, "wood", 1, PieceKind.GENERATOR), Piece(901, "wood", 1, PieceKind.GENERATOR)),
        tutorialDone = true, nextUid = 902,
    )

    private fun boardWith(vararg entries: Pair<Int, Piece>) = MutableList<Piece?>(BOARD_SIZE) { null }
        .also { board -> entries.forEach { (index, piece) -> board[index] = piece } }

    /**
     * The unclaimed tools take 48dp plus the gap, so the card shrinks on narrow screens and keeps a 24dp peek.
     * The deliver button must still end inside the fixed 120dp order slot, and the scroll hint must not cover it.
     */
    private fun assertFirstDeliveryStaysInsideTheOrderSlot(width: Int, height: Int, fontScale: Float) {
        val content = content()
        val first = content.ordersForDay(1).first()
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                CatTheme {
                    Box(Modifier.width(width.dp).height(height.dp)) {
                        BoardScreen(content, dayOneState(), GameSettings(reducedMotion = true), {}, {}, {})
                    }
                }
            }
        }
        compose.onNodeWithTag("new_tools").assertIsDisplayed()
        val deliver = compose.onNodeWithTag("deliver_${first.id}").fetchSemanticsNode().boundsInRoot
        val slot = compose.onNodeWithTag("order_slot").fetchSemanticsNode().boundsInRoot
        val where = "${width}x$height@$fontScale"
        assertTrue("$where deliver left ${deliver.left} >= slot left ${slot.left}", deliver.left >= slot.left - 0.5f)
        assertTrue("$where deliver right ${deliver.right} <= slot right ${slot.right}", deliver.right <= slot.right + 0.5f)
        assertTrue("$where deliver top ${deliver.top} >= slot top ${slot.top}", deliver.top >= slot.top - 0.5f)
        assertTrue("$where deliver bottom ${deliver.bottom} <= slot bottom ${slot.bottom}", deliver.bottom <= slot.bottom + 0.5f)
        // Day one has three orders, so the row can always scroll here and the hint is on screen.
        val hint = compose.onNodeWithTag("orders_scroll_hint").fetchSemanticsNode().boundsInRoot
        assertFalse("$where scroll hint $hint overlaps deliver $deliver", hint.overlaps(deliver))
    }

    @Test fun firstDeliveryStaysInsideTheOrderSlotOnA360WideBoard() = assertFirstDeliveryStaysInsideTheOrderSlot(360, 780, 1f)

    @Test fun firstDeliveryStaysInsideTheOrderSlotOnA360WideBoardWithLargeFont() = assertFirstDeliveryStaysInsideTheOrderSlot(360, 780, 1.4f)

    @Test fun firstDeliveryStaysInsideTheOrderSlotOnA320WideBoard() = assertFirstDeliveryStaysInsideTheOrderSlot(320, 640, 1f)

    @Test fun firstDeliveryStaysInsideTheOrderSlotOnA320WideBoardWithLargeFont() = assertFirstDeliveryStaysInsideTheOrderSlot(320, 640, 1.4f)

    @Test fun dayOneGuidanceWalksThroughClaimWorkbenchAndMergeThenStops() {
        val content = content()
        var state by mutableStateOf(
            GameState(day = 1, energyAt = System.currentTimeMillis(),
                bubble = listOf(Piece(1, "wood", 1, PieceKind.GENERATOR), Piece(2, "wood", 1, PieceKind.GENERATOR)), nextUid = 3),
        )
        compose.setContent {
            CatTheme {
                Box(Modifier.width(360.dp).height(780.dp)) {
                    BoardScreen(content, state, GameSettings(reducedMotion = true), {}, {}, {})
                }
            }
        }
        // Step 1: unclaimed tools are the only target.
        compose.onNodeWithTag("tutorial_overlay").assertExists()
        compose.onNodeWithTag("tutorial_tip").assertIsDisplayed()
        compose.onNodeWithText("点一下，领取工具").assertIsDisplayed()
        // The first tip sits under the tools, clear of the first order card.
        val tip = compose.onNodeWithTag("tutorial_tip").fetchSemanticsNode().boundsInRoot
        val firstOrder = compose.onNodeWithTag("order_${content.ordersForDay(1).first().id}").fetchSemanticsNode().boundsInRoot
        assertFalse("tip $tip overlaps first order $firstOrder", tip.overlaps(firstOrder))

        // Step 2: a workbench on the board and no material yet.
        compose.runOnIdle {
            state = state.copy(bubble = emptyList(), board = boardWith(0 to Piece(10, "wood", 1, PieceKind.GENERATOR)), nextUid = 11)
        }
        compose.onNodeWithText("点工具台，产出材料").assertIsDisplayed()

        // Step 3: two identical level-1 pieces invite a merge.
        compose.runOnIdle {
            state = state.copy(board = boardWith(
                0 to Piece(10, "wood", 1, PieceKind.GENERATOR),
                1 to Piece(11, "wood", 1, PieceKind.ITEM),
                8 to Piece(12, "wood", 1, PieceKind.ITEM),
            ), nextUid = 13)
        }
        compose.onNodeWithText("把一样的拖到一起，合成升级").assertIsDisplayed()

        // Finishing the tutorial removes the guide without touching the board.
        compose.runOnIdle { state = state.copy(tutorialDone = true) }
        compose.onAllNodesWithTag("tutorial_tip").assertCountEquals(0)
        compose.onAllNodesWithTag("tutorial_overlay").assertCountEquals(0)
        assertEquals(3, state.board.count { it != null })
    }

    @Test fun guidanceStaysHiddenOnceTheTutorialIsDoneOrTheDayHasAdvanced() {
        val content = content()
        var state by mutableStateOf(
            GameState(day = 1, energyAt = System.currentTimeMillis(), tutorialDone = true, nextUid = 3,
                bubble = listOf(Piece(1, "wood", 1, PieceKind.GENERATOR), Piece(2, "wood", 1, PieceKind.GENERATOR))),
        )
        compose.setContent {
            CatTheme {
                Box(Modifier.width(360.dp).height(780.dp)) {
                    BoardScreen(content, state, GameSettings(reducedMotion = true), {}, {}, {})
                }
            }
        }
        compose.onAllNodesWithTag("tutorial_tip").assertCountEquals(0)
        compose.runOnIdle { state = state.copy(tutorialDone = false, day = 2) }
        compose.onAllNodesWithTag("tutorial_tip").assertCountEquals(0)
    }

    @Test fun t1_mergePairHintReplacesGeneratorHint() {
        val content = content()
        val state = dayOneState().copy(
            bubble = emptyList(),
            board = boardWith(
                0 to Piece(1, "wood", 1, PieceKind.GENERATOR),
                1 to Piece(2, "wood", 1, PieceKind.ITEM),
                2 to Piece(3, "wood", 1, PieceKind.ITEM),
            ),
            nextUid = 4,
        )
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalHintClockMs provides { compose.mainClock.currentTime }) {
                CatTheme {
                    Box(Modifier.width(360.dp).height(780.dp)) {
                        BoardScreen(content, state, GameSettings(reducedMotion = false), {}, {}, {})
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(GeneratorHints.IDLE_MS + 500L)
        compose.onNodeWithTag("merge_hint_1").assertExists()
        compose.onNodeWithTag("merge_hint_2").assertExists()
        compose.onAllNodesWithTag("generator_energy_badge").assertCountEquals(0)

        compose.onNodeWithTag("cell_1").performTouchInput { down(center) }
        compose.mainClock.advanceTimeByFrame()
        compose.onAllNodesWithTag("merge_hint_1").assertCountEquals(0)
        compose.onAllNodesWithTag("merge_hint_2").assertCountEquals(0)
        compose.onNodeWithTag("cell_1").performTouchInput { cancel() }
    }

    @Test fun t9_crownShowsOnlyOnMaxLevel() {
        val base = content()
        val testOrder = OrderDef("t9_ord", 1, "normal", listOf(Requirement("wood", 6, 1)), 100, 10)
        val customContent = base.copy(
            orders = base.orders + testOrder,
            days = base.days.map { if (it.day == 1) it.copy(orderIds = listOf("t9_ord") + it.orderIds) else it },
        )
        val state = dayOneState().copy(
            bubble = emptyList(),
            board = boardWith(
                0 to Piece(1, "wood", 6, PieceKind.ITEM),
                1 to Piece(2, "wood", 5, PieceKind.ITEM),
            ),
            nextUid = 3,
        )
        compose.setContent {
            CatTheme {
                Box(Modifier.width(360.dp).height(780.dp)) {
                    BoardScreen(customContent, state, GameSettings(reducedMotion = true), {}, {}, {})
                }
            }
        }
        compose.onNodeWithTag("max_crown_0").assertExists()
        compose.onAllNodesWithTag("max_crown_1").assertCountEquals(0)
        compose.onNodeWithTag("demand_badge_0").assertExists()
        val crownBounds = compose.onNodeWithTag("max_crown_0").fetchSemanticsNode().boundsInRoot
        val demandBounds = compose.onNodeWithTag("demand_badge_0").fetchSemanticsNode().boundsInRoot
        assertFalse("crown $crownBounds overlaps demand $demandBounds", crownBounds.overlaps(demandBounds))
    }

    @Test fun t2_infoShowsNextLevel() {
        val content = content()
        val state = dayOneState().copy(
            bubble = emptyList(),
            board = boardWith(
                0 to Piece(1, "wood", 1, PieceKind.ITEM),
                1 to Piece(2, "wood", 6, PieceKind.ITEM),
            ),
            nextUid = 3,
        )
        compose.setContent {
            CatTheme {
                Box(Modifier.width(360.dp).height(780.dp)) {
                    BoardScreen(content, state, GameSettings(reducedMotion = true), {}, {}, {})
                }
            }
        }
        val unselectedBounds = compose.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("cell_0").performClick()
        compose.onNodeWithTag("item_next_level").assertTextContains("木片", substring = true)
        assertEquals(unselectedBounds, compose.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot)

        compose.onNodeWithTag("cell_1").performClick()
        compose.onNodeWithTag("item_next_level").assertTextContains("最高级", substring = true)
        assertEquals(unselectedBounds, compose.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun t5_energyPopover() {
        val content = content()
        val state = dayOneState().copy(bubble = emptyList(), energy = 62)
        compose.setContent {
            CatTheme {
                Box(Modifier.width(360.dp).height(780.dp)) {
                    BoardScreen(content, state, GameSettings(reducedMotion = true), {}, {}, {})
                }
            }
        }
        compose.onNodeWithContentDescription("体力", substring = true).performClick()
        compose.onNodeWithTag("energy_popover").assertIsDisplayed()
        compose.onNodeWithTag("energy_popover").assertTextContains("回满", substring = true)
    }

    @Test fun t8_undoSellChip() {
        val content = content()
        val engine = GameEngine(content)
        var state by mutableStateOf(
            dayOneState().copy(
                day = 2,
                coins = 20,
                bubble = emptyList(),
                board = boardWith(0 to Piece(1, "wood", 1, PieceKind.ITEM)),
                nextUid = 2,
            ),
        )
        compose.setContent {
            CatTheme {
                Box(Modifier.width(360.dp).height(780.dp)) {
                    BoardScreen(content, state, GameSettings(reducedMotion = true), { action ->
                        state = engine.reduce(state, action).state
                    }, {}, {})
                }
            }
        }
        compose.onNodeWithTag("cell_0").performClick()
        compose.onNodeWithTag("sell_selected").performClick()
        compose.onNodeWithTag("sell_undo").assertIsDisplayed()
        compose.onNodeWithTag("sell_undo").performClick()
        compose.runOnIdle {
            assertEquals("wood_1", state.board[0]?.itemId)
            assertEquals(20, state.coins)
        }
        compose.onAllNodesWithTag("sell_undo").assertCountEquals(0)

        compose.onNodeWithTag("cell_0").performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithTag("sell_selected").performClick()
            compose.mainClock.advanceTimeBy(50L)
            compose.onNodeWithTag("sell_undo").assertIsDisplayed()
            compose.mainClock.advanceTimeBy(4_050L)
            compose.onAllNodesWithTag("sell_undo").assertCountEquals(0)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}

package com.example.cathousemerge

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cathousemerge.game.*
import com.example.cathousemerge.ui.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Motion verification tests and 7 real-device screenshots for the jelly-motion milestone. */
@RunWith(AndroidJUnit4::class)
class JellyMotionTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun content() = ContentParser.parse { name -> context.assets.open("content/$name").bufferedReader().use { it.readText() } }
    private fun now() = System.currentTimeMillis()
    private fun board(vararg entries: Pair<Int, Piece>) =
        MutableList<Piece?>(BOARD_SIZE) { null }.also { board -> entries.forEach { (index, piece) -> board[index] = piece } }

    private fun save(name: String, bitmap: Bitmap) {
        val output = File(context.getExternalFilesDir("jelly-motion-screenshots"), "$name.png")
        output.parentFile?.mkdirs()
        output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        save(name, compose.onNodeWithTag("shot").captureToImage().asAndroidBitmap())
    }

    private fun shot(content: @Composable () -> Unit) {
        compose.setContent {
            CatTheme { Box(Modifier.width(360.dp).height(780.dp).testTag("shot")) { content() } }
        }
    }

    @Test
    fun dayOneStartShowsHandDrawnTutorialRing() {
        val content = content()
        val state = GameState(
            day = 1,
            coins = 0,
            energy = 120,
            energyAt = now(),
            bubble = listOf(Piece(1, "wood", 1, PieceKind.GENERATOR), Piece(2, "wood", 1, PieceKind.GENERATOR)),
            nextUid = 3,
        )
        shot { BoardScreen(content, state, GameSettings(reducedMotion = false), {}, {}, {}) }
        compose.waitForIdle()
        compose.onNodeWithTag("tutorial_overlay").assertExists()
        compose.onNodeWithTag("tutorial_tip").assertIsDisplayed()
        save("01-day1-start", compose.onNodeWithTag("shot").captureToImage().asAndroidBitmap())
    }

    @Test
    fun mergeInProgressAndReducedMotionDoNotDeadlockIdle() {
        val content = content()
        val engine = GameEngine(content)
        var state by mutableStateOf(
            GameState(
                day = 2,
                coins = 120,
                energy = 100,
                energyAt = now(),
                board = board(
                    0 to Piece(1, "wood", 1, PieceKind.ITEM),
                    1 to Piece(2, "wood", 1, PieceKind.ITEM),
                    14 to Piece(3, "wood", 1, PieceKind.GENERATOR),
                ),
                builtDays = setOf(1),
                tutorialDone = true,
                nextUid = 4,
            ),
        )
        var settings by mutableStateOf(GameSettings(reducedMotion = false))
        shot {
            BoardScreen(
                content = content,
                state = state,
                settings = settings,
                onAction = { action -> state = engine.reduce(state, action).state },
                onNavigate = {},
                onDebug = {},
            )
        }
        compose.waitForIdle()

        val start = compose.onNodeWithTag("cell_0").fetchSemanticsNode().boundsInRoot.center
        val end = compose.onNodeWithTag("cell_1").fetchSemanticsNode().boundsInRoot.center
        val origin = compose.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot.topLeft

        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("board").performTouchInput {
            swipe(start - origin, end - origin, durationMillis = 120)
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(2, state.board[1]?.level)
        assertNull(state.board[0])

        // Advance into the ~160ms merge peak to capture the ring, particles, and jelly rebound.
        repeat(10) { compose.mainClock.advanceTimeByFrame() }
        save("02-merge-in-progress", compose.onNodeWithTag("shot").captureToImage().asAndroidBitmap())

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        // Verify reducedMotion = true renders cleanly and merges immediately.
        state = state.copy(
            board = board(
                0 to Piece(10, "wood", 1, PieceKind.ITEM),
                1 to Piece(11, "wood", 1, PieceKind.ITEM),
                14 to Piece(3, "wood", 1, PieceKind.GENERATOR),
            ),
            nextUid = 12,
        )
        settings = GameSettings(reducedMotion = true)
        capture("07-board-reduced-motion")

        val rStart = compose.onNodeWithTag("cell_0").fetchSemanticsNode().boundsInRoot.center
        val rEnd = compose.onNodeWithTag("cell_1").fetchSemanticsNode().boundsInRoot.center
        val rOrigin = compose.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot.topLeft
        compose.onNodeWithTag("board").performTouchInput {
            swipe(rStart - rOrigin, rEnd - rOrigin, durationMillis = 120)
        }
        compose.waitForIdle()
        assertEquals(2, state.board[1]?.level)
        assertNull(state.board[0])
    }

    @Test
    fun orderDeliveryUpdatesBoardAndCapturesPostDelivery() {
        val content = content()
        val engine = GameEngine(content)
        val firstOrder = content.ordersForDay(1).first()
        val reqPieces = firstOrder.req.flatMapIndexed { idx, req ->
            List(req.count) { copy ->
                val uid = 10L + idx * 10 + copy
                Piece(uid, req.chain, req.level, PieceKind.ITEM)
            }
        }
        val entries = reqPieces.mapIndexed { idx, piece -> idx to piece }.toMutableList()
        entries += 14 to Piece(1, "wood", 1, PieceKind.GENERATOR)
        var state by mutableStateOf(
            GameState(
                day = 1,
                coins = 0,
                energy = 120,
                energyAt = now(),
                board = board(*entries.toTypedArray()),
                tutorialDone = true,
                nextUid = 100,
            ),
        )
        shot {
            BoardScreen(
                content = content,
                state = state,
                settings = GameSettings(reducedMotion = false),
                onAction = { action -> state = engine.reduce(state, action).state },
                onNavigate = {},
                onDebug = {},
            )
        }
        compose.waitForIdle()
        compose.onNodeWithTag("deliver_${firstOrder.id}").performClick()
        compose.waitForIdle()
        assertTrue(firstOrder.id in state.delivered)
        assertTrue(state.coins > 0)
        capture("03-after-order-deliver")
    }

    @Test
    fun gameDialogExitKeepsMountedUntilAnimationEndsAndCapturesDialog() {
        var visible by mutableStateOf(true)
        var reduced by mutableStateOf(false)
        shot {
            ProvideMotion(reducedMotion = reduced) {
                GameDialog(
                    visible = visible,
                    onDismissRequest = { visible = false },
                    title = "木板说明",
                    content = { Text("两份碎木可以合成结实的木板，用于修补猫咪小屋。") },
                    confirm = { GamePrimaryButton("知道了", { visible = false }) },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("木板说明").assertExists()
        save("04-dialog", compose.onNode(isDialog()).captureToImage().asAndroidBitmap())

        // Closing while motion is enabled keeps Dialog mounted during its 180ms exit animation.
        compose.mainClock.autoAdvance = false
        visible = false
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithText("木板说明").assertExists()

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("木板说明").assertDoesNotExist()

        // Re-open with reducedMotion = true and verify immediate dismissal.
        reduced = true
        visible = true
        compose.waitForIdle()
        compose.onNodeWithText("木板说明").assertExists()

        compose.mainClock.autoAdvance = false
        visible = false
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("木板说明").assertDoesNotExist()
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun dialogueOverlayCapturesActiveScene() {
        val content = content()
        val (id, scene) = content.dialogue.scenes.entries.first { it.value.lines.isNotEmpty() }
        val room = content.day(scene.day).room
        shot { DialogueOverlay(id, scene, room, roomRepaired = false, reducedMotion = false, onFinish = {}) }
        compose.waitForIdle()
        compose.onNodeWithTag("dialogue_advance", true).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("dialogue_card", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("dialogue_name", useUnmergedTree = true).assertExists()
        capture("05-dialogue")
    }

    @Test
    fun dayTransitionStampAppearsAndCompletesWithoutBlocking() {
        val content = content()
        var state by mutableStateOf(
            GameState(
                day = 1,
                coins = 200,
                energy = 120,
                energyAt = now(),
                board = board(0 to Piece(1, "wood", 1, PieceKind.GENERATOR)),
                builtDays = setOf(1),
                tutorialDone = true,
                seenDialogue = content.dialogue.scenes.keys,
                nextUid = 2,
            ),
        )
        shot {
            CatHouseApp(
                content = content,
                state = state,
                settings = GameSettings(reducedMotion = false),
                message = null,
                messageId = 0L,
                onAction = {},
                onSettings = {},
                onReset = {},
                onMessageShown = {},
            )
        }
        compose.onNodeWithTag("start_game").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("board", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()

        compose.mainClock.autoAdvance = false
        state = state.copy(day = 2)
        // Pump UI frames and allow the coroutine delay(80) to advance stamp onto screen.
        compose.mainClock.advanceTimeByFrame()
        Thread.sleep(220)
        repeat(10) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithTag("day_transition_stamp", useUnmergedTree = true).assertExists()
        save("06-day-stamp", compose.onNodeWithTag("shot").captureToImage().asAndroidBitmap())

        compose.mainClock.autoAdvance = true
        compose.waitUntil(3_000) {
            compose.onAllNodesWithTag("day_transition_stamp", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun cellBitmap(index: Int): Bitmap {
        val full = compose.onNodeWithTag("shot").captureToImage().asAndroidBitmap()
        val shot = compose.onNodeWithTag("shot").fetchSemanticsNode().boundsInRoot
        val cell = compose.onNodeWithTag("cell_$index").fetchSemanticsNode().boundsInRoot
        return Bitmap.createBitmap(full, (cell.left - shot.left).toInt(), (cell.top - shot.top).toInt(), cell.width.toInt(), cell.height.toInt())
    }

    /**
     * Renders [initial] with motion on, runs [interact] with a manual clock, lets everything settle, then
     * compares each item cell with a fresh composition of the same final state (which has no animation
     * history). A later board change must never freeze an earlier piece mid-animation.
     */
    private fun assertPiecesSettleAfter(initial: GameState, interact: (GameEngine, () -> GameState) -> Unit) {
        val content = content()
        val engine = GameEngine(content)
        var state by mutableStateOf(initial)
        var epoch by mutableIntStateOf(0)
        shot {
            key(epoch) { BoardScreen(content, state, GameSettings(reducedMotion = false), { state = engine.reduce(state, it).state }, {}, {}) }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            interact(engine) { state }
            compose.mainClock.advanceTimeBy(2_000)
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.waitForIdle()
        val items = state.board.withIndex().filter { it.value?.kind == PieceKind.ITEM }.map { it.index }
        val animated = items.associateWith { cellBitmap(it) }
        epoch++
        compose.waitForIdle()
        val stuck = items.filter { !animated.getValue(it).sameAs(cellBitmap(it)) }
        assertTrue("Pieces left mid-animation in cells $stuck (items in $items)", stuck.isEmpty())
    }

    private fun tapGenerator(cell: Int) {
        compose.onNodeWithTag("cell_$cell").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    }

    @Test
    fun rapidGeneratorTapsLandEveryPiece() {
        val initial = GameState(
            day = 2, coins = 50, energy = 100, energyAt = now(),
            board = board(24 to Piece(1, "wood", 1, PieceKind.GENERATOR)),
            builtDays = setOf(1), tutorialDone = true, nextUid = 2,
        )
        assertPiecesSettleAfter(initial) { _, current ->
            repeat(3) {
                tapGenerator(24)
                repeat(4) { compose.mainClock.advanceTimeByFrame() } // ~64ms: the previous piece is mid-flight
            }
            assertEquals(3, current().board.count { it?.kind == PieceKind.ITEM })
        }
    }

    @Test
    fun generatorTapRightAfterMergeKeepsMergedPieceVisible() {
        val initial = GameState(
            day = 2, coins = 50, energy = 100, energyAt = now(),
            board = board(
                0 to Piece(1, "wood", 1, PieceKind.ITEM),
                1 to Piece(2, "wood", 1, PieceKind.ITEM),
                24 to Piece(3, "wood", 1, PieceKind.GENERATOR),
            ),
            builtDays = setOf(1), tutorialDone = true, nextUid = 4,
        )
        assertPiecesSettleAfter(initial) { _, current ->
            val start = compose.onNodeWithTag("cell_0").fetchSemanticsNode().boundsInRoot.center
            val end = compose.onNodeWithTag("cell_1").fetchSemanticsNode().boundsInRoot.center
            val origin = compose.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot.topLeft
            compose.onNodeWithTag("board").performTouchInput { swipe(start - origin, end - origin, durationMillis = 120) }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(2, current().board[1]?.level)
            // Within the 90ms before the merged piece fades in, the next board change arrives.
            tapGenerator(24)
            compose.mainClock.advanceTimeByFrame()
        }
    }
}

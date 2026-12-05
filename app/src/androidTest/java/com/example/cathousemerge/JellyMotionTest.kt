package com.example.cathousemerge

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cathousemerge.game.*
import com.example.cathousemerge.ui.*
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlin.math.abs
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

    private fun save(name: String, bitmapOf: () -> Bitmap) {
        if (!reportScreenshotsEnabled) return
        val bitmap = bitmapOf()
        val output = File(context.getExternalFilesDir("jelly-motion-screenshots"), "$name.png")
        output.parentFile?.mkdirs()
        output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        save(name) { compose.onNodeWithTag("shot").captureToImage().asAndroidBitmap() }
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
        save("01-day1-start") { compose.onNodeWithTag("shot").captureToImage().asAndroidBitmap() }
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
        save("02-merge-in-progress") { compose.onNodeWithTag("shot").captureToImage().asAndroidBitmap() }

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
        save("04-dialog") { compose.onNode(isDialog()).captureToImage().asAndroidBitmap() }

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
        // Step the virtual clock past the stamp's 80ms start delay and into its drop.
        compose.mainClock.advanceTimeBy(220)
        compose.onNodeWithTag("day_transition_stamp", useUnmergedTree = true).assertExists()
        save("06-day-stamp") { compose.onNodeWithTag("shot").captureToImage().asAndroidBitmap() }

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

    @Test
    fun m1_interruptedJellyStaysContinuous() {
        lateinit var scope: CoroutineScope
        lateinit var density: Density
        compose.setContent {
            scope = rememberCoroutineScope()
            density = LocalDensity.current
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false

        val cellPx = 100f
        val motion = BoardMotionState()
        val genUid = 1L
        val board0 = board(
            0 to Piece(genUid, "wood", 1, PieceKind.GENERATOR),
            1 to Piece(2L, "wood", 1, PieceKind.ITEM),
            2 to Piece(3L, "wood", 1, PieceKind.ITEM),
        )
        compose.runOnUiThread {
            motion.syncBoard(board0, day = 2, cellPx = cellPx, Offset.Zero, Offset.Zero, motionEnabled = true)
        }

        // Scenario 1: Rapid generator taps every 4 frames (3 times) must not snap on the first frame.
        val psGen = motion.stateFor(genUid)
        val genSpecX = Motion.jellyX(Motion.NORMAL)
        val genImpulseX = Motion.impulseFor(0.08f, genSpecX.dampingRatio, genSpecX.stiffness)
        repeat(3) { tapIdx ->
            val beforeX = psGen.jelly.x.value
            val velocityBefore = compose.runOnIdle { psGen.jelly.x.velocity }
            compose.runOnUiThread {
                motion.triggerTapRelease(genUid, isGenerator = true, scope = scope, motionEnabled = true)
            }
            // Before any frame: the interrupting kick must start from the interrupted velocity plus its
            // impulse (cancellation zeroes Animatable.velocity, so this fails if the handoff is lost).
            val velocityAfter = compose.runOnIdle { psGen.jelly.x.velocity }
            assertEquals(
                "Tap #$tapIdx did not carry the interrupted velocity ($velocityBefore) into the kick",
                velocityBefore + genImpulseX,
                velocityAfter,
                0.01f,
            )
            if (tapIdx > 0) assertTrue("Tap #$tapIdx expected a non-zero interrupted velocity", abs(velocityBefore) > 0.1f)
            compose.mainClock.advanceTimeByFrame()
            val after1FrameX = psGen.jelly.x.value
            val delta = abs(after1FrameX - beforeX)
            assertTrue(
                "Tap #$tapIdx jumped too far on frame 1: before=$beforeX after=$after1FrameX delta=$delta",
                delta <= 0.06f,
            )
            repeat(3) { compose.mainClock.advanceTimeByFrame() }
        }
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(1f, psGen.jelly.x.value, 0.001f)
        assertEquals(1f, psGen.jelly.y.value, 0.001f)

        // Scenario 2: Merge wood_1 + wood_1 -> wood_2, tap during 90ms merge delay, then settle.
        val mergedUid = 4L
        val board1 = board(
            0 to Piece(genUid, "wood", 1, PieceKind.GENERATOR),
            2 to Piece(mergedUid, "wood", 2, PieceKind.ITEM),
        )
        compose.runOnUiThread {
            val events = motion.syncBoard(board1, day = 2, cellPx = cellPx, Offset.Zero, Offset.Zero, motionEnabled = true)
            motion.startDiffEvents(events, board1, cellPx, density, scope)
        }
        compose.mainClock.advanceTimeByFrame() // within 90ms MERGE_DELAY_MS
        compose.runOnUiThread {
            motion.triggerTapRelease(mergedUid, isGenerator = false, scope = scope, motionEnabled = true)
        }
        compose.mainClock.advanceTimeBy(2_000)
        val psMerged = motion.stateFor(mergedUid)
        assertEquals(1f, psMerged.alpha.value, 0.001f)
        assertEquals(1f, psMerged.jelly.x.value, 0.001f)
        assertEquals(1f, psMerged.jelly.y.value, 0.001f)
        assertEquals(0f, psMerged.offsetX.value, 0.001f)
        assertEquals(0f, psMerged.offsetY.value, 0.001f)

        compose.mainClock.autoAdvance = true
    }

    @Test
    fun m2_releaseVelocityCarriesIntoLanding() {
        lateinit var scope: CoroutineScope
        lateinit var density: Density
        compose.setContent {
            scope = rememberCoroutineScope()
            density = LocalDensity.current
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false

        val cellPx = 100f
        val localCenter = Offset((2.5f - 0.1f) * cellPx, 0.5f * cellPx)

        fun runMoveWithVelocity(uid: Long, velocity: Velocity): Float {
            val motion = BoardMotionState()
            val b0 = board(0 to Piece(uid, "wood", 1, PieceKind.ITEM))
            val b1 = board(2 to Piece(uid, "wood", 1, PieceKind.ITEM))
            compose.runOnUiThread {
                motion.syncBoard(b0, day = 2, cellPx = cellPx, Offset.Zero, Offset.Zero, motionEnabled = true)
                motion.recordLanding(uid, localCenter, fromCell = 0, toCell = 2, velocity = velocity)
                val events = motion.syncBoard(b1, day = 2, cellPx = cellPx, Offset.Zero, Offset.Zero, motionEnabled = true)
                motion.startDiffEvents(events, b1, cellPx, density, scope)
            }
            var maxOvershoot = 0f
            // 63 frames ≈ 1008ms
            repeat(63) {
                compose.mainClock.advanceTimeByFrame()
                val ox = motion.stateFor(uid).offsetX.value
                if (ox > maxOvershoot) maxOvershoot = ox
            }
            assertTrue(
                "offsetX did not settle within 1000ms for vel=$velocity: ${motion.stateFor(uid).offsetX.value}",
                abs(motion.stateFor(uid).offsetX.value) <= 0.5f,
            )
            compose.mainClock.advanceTimeBy(1_000)
            assertEquals(1f, motion.stateFor(uid).jelly.x.value, 0.001f)
            assertEquals(1f, motion.stateFor(uid).jelly.y.value, 0.001f)
            return maxOvershoot
        }

        val overshootZero = runMoveWithVelocity(10L, Velocity.Zero)
        val overshootFast = runMoveWithVelocity(11L, Velocity(8f * cellPx, 0f))
        val overshootClamped = runMoveWithVelocity(12L, Velocity(100f * cellPx, 0f))

        assertTrue(
            "Expected fast overshoot >= 0.08*cellPx (${0.08f * cellPx}), got $overshootFast",
            overshootFast >= 0.08f * cellPx,
        )
        assertTrue(
            "Expected fast overshoot ($overshootFast) >= 3x zero-vel overshoot ($overshootZero)",
            overshootFast >= overshootZero * 3f,
        )
        assertTrue(
            "Expected clamped overshoot <= 0.35*cellPx (${0.35f * cellPx}), got $overshootClamped",
            overshootClamped <= 0.35f * cellPx,
        )

        compose.mainClock.autoAdvance = true
    }

    @Test
    fun m3_spawnFallsWithGravity() {
        lateinit var scope: CoroutineScope
        lateinit var density: Density
        compose.setContent {
            scope = rememberCoroutineScope()
            density = LocalDensity.current
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false

        val cellPx = 100f
        val motion = BoardMotionState()
        val genUid = 1L
        val spawnedUid = 2L
        val b0 = board(24 to Piece(genUid, "wood", 1, PieceKind.GENERATOR))
        val b1 = board(
            24 to Piece(genUid, "wood", 1, PieceKind.GENERATOR),
            21 to Piece(spawnedUid, "wood", 1, PieceKind.ITEM),
        )
        compose.runOnUiThread {
            motion.syncBoard(b0, day = 2, cellPx = cellPx, Offset.Zero, Offset.Zero, motionEnabled = true)
            motion.recordGeneratorTap(24, genUid)
            val events = motion.syncBoard(b1, day = 2, cellPx = cellPx, Offset.Zero, Offset.Zero, motionEnabled = true)
            motion.startDiffEvents(events, b1, cellPx, density, scope)
        }

        val ps = motion.stateFor(spawnedUid)
        val offsetYSeq = mutableListOf<Float>()
        // Flight is 300ms (~19 frames at 16ms). Track frames until offsetX reaches 0 (landing).
        var landedFrame = -1
        for (f in 0 until 25) {
            compose.mainClock.advanceTimeByFrame()
            offsetYSeq += ps.offsetY.value
            if (f > 2 && abs(ps.offsetX.value) < 0.01f && landedFrame == -1) {
                landedFrame = f
                break
            }
        }
        assertTrue("Spawn did not land within 25 frames", landedFrame >= 5)

        // Last 3 full 16ms flight frames before clamping to t=1 must have non-decreasing |ΔoffsetY|.
        val deltas = (landedFrame - 4 until landedFrame - 1).map { i ->
            abs(offsetYSeq[i + 1] - offsetYSeq[i])
        }
        assertTrue(
            "Expected accelerating fall in last 3 frames, got deltas=$deltas",
            deltas[0] <= deltas[1] + 0.01f && deltas[1] <= deltas[2] + 0.01f,
        )

        // Track jelly.x peak in [30ms, 90ms] after landing (frames 2..6 after landing).
        var maxJellyX = 1f
        var maxJellyAtMs = 0L
        for (k in 1..10) {
            compose.mainClock.advanceTimeByFrame()
            val jx = ps.jelly.x.value
            if (jx > maxJellyX) {
                maxJellyX = jx
                maxJellyAtMs = k * 16L
            }
        }
        assertTrue("Expected jelly.x peak in [1.10, 1.22], got $maxJellyX at ${maxJellyAtMs}ms", maxJellyX in 1.10f..1.22f)
        assertTrue("Expected jelly.x peak at 30..90ms, got ${maxJellyAtMs}ms", maxJellyAtMs in 30L..90L)

        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(0f, ps.offsetX.value, 0.001f)
        assertEquals(0f, ps.offsetY.value, 0.001f)
        assertEquals(1f, ps.jelly.x.value, 0.001f)
        assertEquals(1f, ps.jelly.y.value, 0.001f)

        compose.mainClock.autoAdvance = true
    }

    @Test
    fun m6_mergeGhostSquashesBeforePop() {
        val (f0x, f0y) = mergeGhostScale(0f, isTarget = false)
        val (t0x, t0y) = mergeGhostScale(0f, isTarget = true)
        assertEquals(1f, f0x, 0.001f)
        assertEquals(1f, f0y, 0.001f)
        assertEquals(1f, t0x, 0.001f)
        assertEquals(1f, t0y, 0.001f)

        val (t1x, t1y) = mergeGhostScale(1f, isTarget = true)
        assertTrue("Target scaleY at t=1 should be <= 0.76, got $t1y", t1y <= 0.76f)
        assertTrue("Target scaleX at t=1 should be >= 0.98, got $t1x", t1x >= 0.98f)

        val (f1x, f1y) = mergeGhostScale(1f, isTarget = false)
        assertEquals(0.85f, f1x, 0.01f)
        assertEquals(0.85f, f1y, 0.01f)

        var prevTarget = mergeGhostScale(0f, isTarget = true)
        var prevFlying = mergeGhostScale(0f, isTarget = false)
        for (step in 1..20) {
            val t = step * 0.05f
            val curTarget = mergeGhostScale(t, isTarget = true)
            val curFlying = mergeGhostScale(t, isTarget = false)
            assertTrue(
                "Target ghost scaleX jumped at t=$t: ${prevTarget.first} -> ${curTarget.first}",
                abs(curTarget.first - prevTarget.first) <= 0.08f,
            )
            assertTrue(
                "Target ghost scaleY jumped at t=$t: ${prevTarget.second} -> ${curTarget.second}",
                abs(curTarget.second - prevTarget.second) <= 0.08f,
            )
            assertTrue(
                "Flying ghost scaleX jumped at t=$t: ${prevFlying.first} -> ${curFlying.first}",
                abs(curFlying.first - prevFlying.first) <= 0.08f,
            )
            assertTrue(
                "Flying ghost scaleY jumped at t=$t: ${prevFlying.second} -> ${curFlying.second}",
                abs(curFlying.second - prevFlying.second) <= 0.08f,
            )
            prevTarget = curTarget
            prevFlying = curFlying
        }
    }

    @Test
    fun m4_dragDeformFollowsVelocity() {
        val (t0, sx0, sy0) = dragDeform(0f, 0f)
        assertEquals(0f, t0, 0.001f)
        assertEquals(1f, sx0, 0.001f)
        assertEquals(1f, sy0, 0.001f)

        val (t1, sx1, sy1) = dragDeform(3000f, 0f)
        assertEquals(10f, t1, 0.001f)
        assertEquals(1.12f, sx1, 0.005f)
        assertEquals(1f, sx1 * sy1, 0.001f)

        val (t2, sx2, sy2) = dragDeform(0f, -3000f)
        assertEquals(0f, t2, 0.001f)
        assertEquals(1.12f, sy2, 0.005f)
        assertEquals(1f, sx2 * sy2, 0.001f)

        val (t3, sx3, sy3) = dragDeform(100_000f, 0f)
        assertEquals(10f, t3, 0.001f)
        assertEquals(1.12f, sx3, 0.005f)
        assertEquals(1f, sx3 * sy3, 0.001f)
    }
}

package com.example.cathousemerge

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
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

@RunWith(AndroidJUnit4::class)
class UiV1MigrationTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun content() = ContentParser.parse { file -> context.assets.open("content/$file").bufferedReader().use { it.readText() } }
    private fun minimal(content: GameContent, day: Int = 3) = GameState(day = day, coins = 440, energy = 62, energyAt = System.currentTimeMillis(),
        board = List(BOARD_SIZE) { when(it) { 0 -> Piece(1, "wood", 1, PieceKind.GENERATOR); 2 -> Piece(2, "wood", 3, PieceKind.ITEM); else -> null } },
        builtDays = (1 until day).toSet(), seenDialogue = content.dialogue.scenes.keys, tutorialDone = true, nextUid = 3)
    private fun capture(name: String) {
        compose.waitForIdle()
        if (!reportScreenshotsEnabled) return
        val bitmap = compose.onNodeWithTag("migration_preview").captureToImage().asAndroidBitmap()
        val output = File(context.getExternalFilesDir("ui-v1-screenshots"), "$name.png")
        output.parentFile!!.mkdirs()
        output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    private fun dragToWarehouse(index: Int) {
        val start = compose.onNodeWithTag("cell_$index").fetchSemanticsNode().boundsInRoot.center
        val end = compose.onNodeWithTag("warehouse_open").fetchSemanticsNode().boundsInRoot.center
        val origin = compose.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot.topLeft
        compose.onNodeWithTag("board").performTouchInput { swipe(start - origin, end - origin, durationMillis = 400) }
        compose.waitForIdle()
    }

    @Test fun approvedBoardUsesRealContentAndBlankSelectionAndEngineSalePrice() {
        val content = content(); val engine = GameEngine(content)
        var state by mutableStateOf(minimal(content))
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp).testTag("migration_preview")) { BoardScreen(content, state, GameSettings(reducedMotion = true), { state = engine.reduce(state, it).state }, {}, {}) } } }
        compose.onNodeWithText("体力").assertDoesNotExist()
        compose.onNodeWithText("金币").assertDoesNotExist()
        compose.onNodeWithText("材料已备齐").assertDoesNotExist()
        compose.onNodeWithText("收进仓库").assertDoesNotExist()
        compose.onNodeWithTag("cell_2").performClick()
        compose.onNodeWithText("木板 3级").assertIsDisplayed()
        compose.onNodeWithText("平整结实，适合修补旧屋。").assertIsDisplayed()
        capture("board-selected")
        val before = compose.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("cell_62").performClick()
        compose.onNodeWithText("空格子").assertDoesNotExist()
        compose.onNodeWithText("木板 3级").assertDoesNotExist()
        compose.onNodeWithTag("sell_selected").assertDoesNotExist()
        assertEquals(before, compose.onNodeWithTag("board").fetchSemanticsNode().boundsInRoot)
        capture("board-empty-selection")
        compose.onNodeWithTag("cell_2").performClick()
        compose.onNodeWithTag("sell_selected").performClick()
        // wood_3 is wanted by the day-3 orders, so the sale asks once before it leaves the board.
        compose.onNodeWithTag("confirm_sell").performClick()
        compose.runOnIdle { assertEquals(446, state.coins); assertNull(state.board[2]) }
    }

    @Test fun longItemHeadingDoesNotOverlapSellingAtLargeFontOnSmallScreens() {
        val content = content()
        val state = minimal(content, 18).copy(energy = MAX_ENERGY, board = List(BOARD_SIZE) { if(it == 2) Piece(2, "plant", 6, PieceKind.ITEM) else null })
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.4f)) {
                CatTheme { Box(Modifier.width(320.dp).height(640.dp).testTag("migration_preview")) { BoardScreen(content, state, GameSettings(reducedMotion = true), {}, {}, {}) } }
            }
        }
        compose.onNodeWithTag("cell_2").performClick()
        val title = compose.onNodeWithTag("item_info_heading").fetchSemanticsNode().boundsInRoot
        val sale = compose.onNodeWithTag("sell_label").fetchSemanticsNode().boundsInRoot
        assertTrue("Long titles must leave the selling column clear", title.right <= sale.left)
        compose.onNodeWithContentDescription("物品说明").assertIsDisplayed()
        compose.onNodeWithTag("sell_selected").assertIsDisplayed()
        capture("board-long-title-large-font")
        for (text in listOf("18", "150", "满开玫瑰 6级")) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertTrue("Text layout should be available for $text", layouts.isNotEmpty())
            val layout = layouts.first()
            // Text pixels round to integers; allow at most one physical pixel, never a missing glyph or line.
            assertTrue("$text width must fit: intrinsic=${layout.multiParagraph.intrinsics.maxIntrinsicWidth}, size=${layout.size}", layout.multiParagraph.intrinsics.maxIntrinsicWidth <= layout.size.width + 1f)
            assertTrue("$text height must fit: paragraph=${layout.multiParagraph.height}, size=${layout.size}", layout.multiParagraph.height <= layout.size.height + 1f)
            assertFalse("$text must not be ellipsized", layout.multiParagraph.didExceedMaxLines)
        }
        capture("board-long-title-large-font")
    }

    @Test fun warehouseStoresOnlyByDraggingAndRespectsDayFourAndCapacity() {
        val content = content(); val engine = GameEngine(content)
        var state by mutableStateOf(minimal(content))
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp).testTag("migration_preview")) { BoardScreen(content, state, GameSettings(reducedMotion = true), { state = engine.reduce(state, it).state }, {}, {}) } } }
        dragToWarehouse(2)
        compose.runOnIdle { assertNotNull(state.board[2]); assertTrue(state.warehouse.isEmpty()); state = state.copy(day = 4) }
        dragToWarehouse(2)
        compose.runOnIdle { assertNull(state.board[2]); assertEquals("wood_3", state.warehouse.single().itemId) }
        compose.runOnIdle { state = minimal(content, 4).copy(warehouse = List(6) { Piece(20L + it, "wood", 1, PieceKind.ITEM) }) }
        dragToWarehouse(2)
        compose.runOnIdle { assertNotNull(state.board[2]); assertEquals(6, state.warehouse.size) }
    }

    @Test fun onlyTheDeliverButtonSubmitsTheOrderAndPaysTheRealReward() {
        val original = content()
        val order = original.ordersForDay(3).first().copy(id = "ui_delivery", req = listOf(Requirement("wood", 3, 1)))
        val content = original.copy(orders = listOf(order), days = listOf(original.day(3).copy(orderIds = listOf(order.id))))
        val engine = GameEngine(content); var state by mutableStateOf(minimal(content))
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp)) { BoardScreen(content, state, GameSettings(reducedMotion = true), { state = engine.reduce(state, it).state }, {}, {}) } } }
        compose.onNodeWithTag("order_${order.id}").performClick()
        compose.runOnIdle { assertTrue(state.delivered.isEmpty()); assertEquals(440, state.coins) }
        compose.onNodeWithTag("deliver_${order.id}").performClick()
        compose.runOnIdle { assertTrue(order.id in state.delivered); assertEquals(440 + order.reward, state.coins); assertNull(state.board[2]) }
    }

    @Test fun deliveredOrderKeepsItsFulfilledCountsAfterMaterialsAreConsumed() {
        val content = content(); val order = content.ordersForDay(3).first()
        var done by mutableStateOf(false)
        compose.setContent { CatTheme {
            OrderCard(content, minimal(content).copy(delivered = if(done) setOf(order.id) else emptySet()), order, List(order.req.size) { 0 }, false) {}
        } }
        compose.runOnIdle { done = true }
        order.req.forEachIndexed { index, req ->
            compose.onNodeWithTag("requirement_${order.id}_$index", true).assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "已满足 ${req.count}/${req.count}"))
        }
        compose.onNodeWithText("已交付").assertIsDisplayed()
    }

    @Test fun deliveredOrderLeavesTheOrderListWhileRemainingOrdersStay() {
        val original = content()
        val first = original.ordersForDay(3).first().copy(id = "order_first", req = listOf(Requirement("wood", 3, 1)))
        val second = original.ordersForDay(3).last().copy(id = "order_second", req = listOf(Requirement("wood", 4, 1)))
        val content = original.copy(orders = listOf(first, second), days = listOf(original.day(3).copy(orderIds = listOf(first.id, second.id))))
        val engine = GameEngine(content)
        var state by mutableStateOf(minimal(content))
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp)) { BoardScreen(content, state, GameSettings(reducedMotion = true), { state = engine.reduce(state, it).state }, {}, {}) } } }
        compose.onNodeWithTag("order_${first.id}").assertIsDisplayed()
        compose.onNodeWithTag("order_${second.id}").assertIsDisplayed()
        compose.onNodeWithTag("deliver_${first.id}").performClick()
        compose.runOnIdle { assertTrue(first.id in state.delivered) }
        compose.onNodeWithTag("order_${first.id}").assertDoesNotExist()
        compose.onNodeWithTag("order_${second.id}").assertIsDisplayed()
    }

    @Test fun endOfDayRemainsAvailableWithUnclaimedToolsAndAFullBoard() {
        val content = content()
        val state = minimal(content).copy(board = List(BOARD_SIZE) { Piece(30L + it, "wood", 1, PieceKind.ITEM) },
            delivered = content.ordersForDay(3).map { it.id }.toSet(), builtDays = setOf(1,2,3), bubble = listOf(Piece(200, "wood", 1, PieceKind.GENERATOR)))
        var route = ""
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp)) { BoardScreen(content, state, GameSettings(reducedMotion = true), {}, { route = it }, {}) } } }
        compose.onNodeWithTag("new_tools").assertIsDisplayed()
        compose.onNodeWithTag("summary_open").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("summary", route) }
    }

    @Test fun wholeRoomComparisonHasOneFooterActionAndDoesNotSpendAgain() {
        val content = content(); val state = minimal(content).copy(builtDays = setOf(1,2,3))
        var action: GameAction? = null
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp).testTag("migration_preview")) { BuildScreen(content, state, GameSettings(reducedMotion = true), { action = it }, {}) } } }
        compose.onNodeWithTag("repair_progress").assertTextEquals("3/3")
        compose.onNodeWithText("看看修好后").assertDoesNotExist()
        compose.onNodeWithTag("repair_compare").assertTextContains("重新看看修缮前", substring = true)
        compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("门廊修缮后").fetchSemanticsNodes().isNotEmpty() }
        capture("repair-after")
        compose.onNodeWithTag("repair_compare").performClick()
        compose.onNodeWithText("修缮前插画").assertDoesNotExist()
        compose.onNodeWithTag("repair_scene_label").assertTextEquals("修缮前")
        compose.onNodeWithTag("repair_compare").assertTextContains("重新看看修缮后", substring = true)
        compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("门廊修缮前").fetchSemanticsNodes().isNotEmpty() }
        capture("repair-before-comparison")
        compose.onNodeWithTag("repair_compare").performClick()
        compose.runOnIdle { assertNull(action); assertEquals(440, state.coins) }
    }

    @Test fun sceneLabelTogglesBeforeAfterPreviewWhileRoomUnfinished() {
        val content = content(); val state = minimal(content, day = 2)
        var action: GameAction? = null
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp)) { BuildScreen(content, state, GameSettings(reducedMotion = true), { action = it }, {}) } } }
        compose.onNodeWithTag("repair_scene_label").assertTextEquals("修缮前")
        compose.onNodeWithTag("repair_scene_before").assertExists()
        compose.onNodeWithTag("repair_scene_label").assertHasClickAction().performClick()
        compose.onNodeWithTag("repair_scene_label").assertTextEquals("修好后")
        compose.onNodeWithTag("repair_scene_after").assertExists()
        compose.onNodeWithTag("repair_scene_before").assertDoesNotExist()
        compose.onNodeWithTag("repair_compare").assertDoesNotExist()
        compose.onNodeWithTag("repair_scene_label").performClick()
        compose.onNodeWithTag("repair_scene_label").assertTextEquals("修缮前")
        compose.onNodeWithTag("repair_scene_before").assertExists()
        compose.runOnIdle { assertNull(action) }
    }

    @Test fun repairCompletionPlaysOneShotTransition() {
        val content = content(); val engine = GameEngine(content)
        var state by mutableStateOf(minimal(content, day = 2))
        val cost = content.day(2).build.cost
        compose.mainClock.autoAdvance = false
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp)) { BuildScreen(content, state, GameSettings(reducedMotion = false), { state = engine.reduce(state, it).state }, {}) } } }
        compose.mainClock.advanceTimeByFrame()
        // Opening an unfinished day shows no flourish.
        compose.onNodeWithTag("repair_celebration").assertDoesNotExist()
        compose.onNodeWithTag("build_pay").performClick()
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithTag("repair_celebration").assertExists()
        compose.onNodeWithTag("repair_finished_task").assertExists()
        compose.mainClock.advanceTimeBy(REPAIR_CELEBRATION_MS + 300L)
        compose.onNodeWithTag("repair_celebration").assertDoesNotExist()
        compose.onNodeWithTag("repair_progress").assertTextEquals("2/3")
        compose.onNodeWithTag("build_pay").assertTextContains("返回合成", substring = true)
        compose.mainClock.autoAdvance = true
        compose.runOnIdle { assertEquals(440 - cost, state.coins); assertTrue(2 in state.builtDays) }
    }

    @Test fun repairCgFollowsDaysThatHaveArtAndCanBeReopened() {
        val content = content(); val engine = GameEngine(content)
        // Resolver: a shipped cg_day_N wins, then chapter art, then the finished room; steps 1–2 show a close-up of it.
        assertEquals("scenes/cg_day_2.webp", repairCgFor(content.day(2), setOf("cg_day_2.webp"))?.path)
        assertEquals("rooms/room_porch_after.webp", repairCgFor(content.day(2), emptySet())?.path)
        assertEquals("scenes/scene_door.webp", repairCgFor(content.day(6), emptySet())?.path)
        assertEquals("rooms/room_porch_after.webp", repairCgFor(content.day(3), emptySet())?.path)
        var state by mutableStateOf(minimal(content, day = 2))
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp)) { BuildScreen(content, state, GameSettings(reducedMotion = true), { state = engine.reduce(state, it).state }, {}) } } }
        compose.onNodeWithTag("build_pay").performClick()
        compose.onNodeWithTag("repair_finished_task").assertExists()
        compose.onNodeWithText("栏杆补好了").assertIsDisplayed()
        compose.onNodeWithTag("repair_cg").performClick()
        compose.onNodeWithTag("repair_cg_open").assertExists()
        compose.runOnIdle { state = minimal(content, day = 3) }
        compose.onNodeWithTag("repair_cg").assertDoesNotExist()
        compose.onNodeWithTag("build_pay").performClick()
        compose.onNodeWithTag("repair_cg").assertIsDisplayed()
        compose.onNodeWithText("门廊修好了").assertIsDisplayed()
        compose.onNodeWithTag("repair_cg").performClick()
        compose.onNodeWithTag("repair_cg").assertDoesNotExist()
        compose.onNodeWithTag("repair_cg_open").performClick()
        compose.onNodeWithTag("repair_cg").assertIsDisplayed()
    }

    @Test fun porchCgPlaysAnimatedAmbientLayer() {
        val content = content(); val engine = GameEngine(content)
        assertEquals("rooms/room_porch_after.webp", repairCgFor(content.day(3), emptySet())?.ambient?.path)
        assertNull(repairCgFor(content.day(3), setOf("cg_day_3.webp"))?.ambient)
        // Decode the art up front (real IO) so the virtual-clock frames below are not blank.
        kotlinx.coroutines.runBlocking { preloadScene(context, "rooms/room_porch_after.webp") }
        var state by mutableStateOf(minimal(content, day = 3))
        compose.mainClock.autoAdvance = false
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp)) { BuildScreen(content, state, GameSettings(reducedMotion = false), { state = engine.reduce(state, it).state }, {}) } } }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("build_pay").performClick()
        compose.mainClock.advanceTimeBy(REPAIR_CELEBRATION_MS + 800L)
        compose.onNodeWithTag("repair_cg_ambient", useUnmergedTree = true).assertExists()
        fun frame() = compose.onRoot().captureToImage().asAndroidBitmap()
        val a = frame()
        compose.mainClock.advanceTimeBy(700)
        val b = frame()
        var changed = 0
        for (x in 0 until a.width step 6) for (y in 0 until a.height step 6) if (a.getPixel(x, y) != b.getPixel(x, y)) changed++
        assertTrue("ambient CG should move between frames, changed=$changed", changed > 200)
        compose.mainClock.autoAdvance = true
    }

    @Test fun everyExistingCgHasAMovingAmbientLayer() {
        val content = content()
        val specs = listOf(3, 6, 9, 12, 15, 18, 21, 24).map { day ->
            val cg = repairCgFor(content.day(day), emptySet())
            assertNotNull("day $day should have a CG", cg)
            assertNotNull("day $day CG should be animated", cg!!.ambient)
            cg.ambient!!
        }
        assertEquals(8, specs.map { it.path }.toSet().size)
        // Decode every picture up front (real IO) so the virtual-clock frames below are not blank.
        kotlinx.coroutines.runBlocking { specs.forEach { preloadScene(context, it.path) } }
        var spec by mutableStateOf(specs.first())
        compose.mainClock.autoAdvance = false
        compose.setContent { CatTheme { ProvideMotion(reducedMotion = false) { Box(Modifier.width(360.dp).height(780.dp).testTag("ambient_preview")) { AmbientCg(spec, Modifier.fillMaxSize()) } } } }
        specs.forEach { s ->
            spec = s
            compose.mainClock.advanceTimeBy(500)
            val a = compose.onNodeWithTag("ambient_preview").captureToImage().asAndroidBitmap()
            compose.mainClock.advanceTimeBy(700)
            val b = compose.onNodeWithTag("ambient_preview").captureToImage().asAndroidBitmap()
            var changed = 0
            for (x in 0 until a.width step 6) for (y in 0 until a.height step 6) if (a.getPixel(x, y) != b.getPixel(x, y)) changed++
            assertTrue("${s.path} should move between frames, changed=$changed", changed > 200)
        }
        compose.mainClock.autoAdvance = true
    }

    @Test fun everyDayNowEndsOnACgWithStepsOneAndTwoAsCloseUps() {
        val content = content()
        val closeUps = content.days.filter { it.build.step < 3 }.map { day ->
            val cg = repairCgFor(day, emptySet())
            assertNotNull("day ${day.day} should have a CG", cg)
            assertEquals("rooms/room_${day.room}_after.webp", cg!!.path)
            assertTrue("day ${day.day} should be a moving close-up", (cg.ambient?.closeUp ?: 1f) > 1f)
            cg.headline
        }
        assertEquals(16, closeUps.size)
        assertEquals(16, closeUps.toSet().size)
        assertTrue((1..24).all { repairCgFor(content.day(it), emptySet()) != null })
        // In place: finishing day 1 opens its close-up straight away with reduced motion.
        val engine = GameEngine(content)
        var state by mutableStateOf(minimal(content, day = 1))
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp)) { BuildScreen(content, state, GameSettings(reducedMotion = true), { state = engine.reduce(state, it).state }, {}) } } }
        compose.onNodeWithTag("build_pay").performClick()
        compose.onNodeWithTag("repair_cg").assertIsDisplayed()
        compose.onNodeWithText("新地板铺好了").assertIsDisplayed()
        compose.onNodeWithTag("repair_cg_ambient", useUnmergedTree = true).assertExists()
    }

    @Test fun activeBoardVisualUsesUnlockedChainsAndActualOrderRequirements() {
        val content = content(); val engine = GameEngine(content)
        val chains = content.chains.filter { it.unlockDay <= 14 }
        val pieces = mutableListOf<Piece>(); var uid = 1L
        chains.forEach { pieces += Piece(uid++, it.id, 1, PieceKind.GENERATOR) }
        for(level in 1..6) chains.forEach { if (content.itemById.containsKey("${it.id}_$level")) pieces += Piece(uid++, it.id, level, PieceKind.ITEM) }
        val positions = (0 until BOARD_SIZE).filter { it % 4 != 1 }
        val board = MutableList<Piece?>(BOARD_SIZE) { null }
        pieces.take(30).forEachIndexed { index, piece -> board[positions[index]] = piece }
        var state = minimal(content, 14).copy(board = board, nextUid = uid)
        state = engine.reduce(state, GameAction.DebugFillOrder(content.ordersForDay(14).first().id)).state
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp).testTag("migration_preview")) { BoardScreen(content, state, GameSettings(reducedMotion = true), {}, {}, {}) } } }
        val selectedIndex = state.board.indexOfFirst { it?.kind == PieceKind.ITEM && it.itemId == "metal_1" }
        compose.onNodeWithTag("cell_$selectedIndex").performClick()
        repeat(BOARD_SIZE) { compose.onNodeWithTag("cell_$it").assertIsDisplayed() }
        capture("board-active")
    }

    @Test fun orderAndBuildSuccessFeedbackAreCenteredAndUseTheShortDuration() {
        val content = content(); val state = minimal(content)
        var message by mutableStateOf<String?>(null); var id by mutableLongStateOf(0)
        var effect by mutableStateOf<GameEffect?>(null)
        compose.setContent { CatTheme { Box(Modifier.width(360.dp).height(780.dp).testTag("migration_preview")) {
            CatHouseApp(content, state, GameSettings(reducedMotion = true), message, id, {}, {}, {}, { message = null }, messageEffect = effect)
        } } }
        compose.onNodeWithTag("start_game").performClick()
        for (kind in listOf(GameEffect.DELIVER, GameEffect.BUILD)) {
            assertEquals(1200L, gameMessageHoldMillis(kind))
            compose.runOnIdle { effect = kind; message = if(kind == GameEffect.DELIVER) "订单完成，获得 120 金币" else "挂迎客灯，完成了"; id++ }
            compose.onNodeWithTag("game_toast").assertIsDisplayed()
            val toast = compose.onNodeWithTag("game_toast").fetchSemanticsNode().boundsInRoot
            val root = compose.onNodeWithTag("migration_preview").fetchSemanticsNode().boundsInRoot
            assertTrue((toast.center.y-root.top)/root.height in .35f..55f/100)
            assertToastDismissedAfter(gameMessageHoldMillis(kind))
            compose.runOnIdle { assertNull(message) }
        }
        compose.runOnIdle { effect = null; message = "仓库第4天开放"; id++ }
        compose.onNodeWithTag("game_toast").assertIsDisplayed()
        assertEquals(2400L, gameMessageHoldMillis(null))
        assertToastDismissedAfter(gameMessageHoldMillis(null))
        compose.runOnIdle { assertNull(message) }
    }

    /**
     * The hold runs on Compose's virtual clock, so step that clock instead of waiting on wall time
     * (which under emulator load advanced it far too slowly): the toast must still be up shortly
     * before the hold ends and gone shortly after.
     */
    private fun assertToastDismissedAfter(holdMillis: Long) {
        compose.mainClock.autoAdvance = false
        try {
            compose.mainClock.advanceTimeBy(holdMillis - 300)
            compose.onNodeWithTag("game_toast").assertIsDisplayed()
            compose.mainClock.advanceTimeBy(600)
            compose.onAllNodesWithTag("game_toast").assertCountEquals(0)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}

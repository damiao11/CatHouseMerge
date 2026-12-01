package com.example.cathousemerge

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Captures the key screens touched by the 2026-12-01 batch into external files for the report. */
@RunWith(AndroidJUnit4::class)
class FixScreenshotsTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun content() = ContentParser.parse { name -> context.assets.open("content/$name").bufferedReader().use { it.readText() } }
    private fun now() = System.currentTimeMillis()
    private fun board(vararg entries: Pair<Int, Piece>) =
        MutableList<Piece?>(BOARD_SIZE) { null }.also { board -> entries.forEach { (index, piece) -> board[index] = piece } }

    private fun save(name: String, bitmap: Bitmap) {
        val output = File(context.getExternalFilesDir("fix-screenshots"), "$name.png")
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

    @Test fun boardDayOneShowsTutorial() {
        val content = content()
        val state = GameState(day = 1, coins = 0, energy = 120, energyAt = now(),
            bubble = listOf(Piece(1, "wood", 1, PieceKind.GENERATOR), Piece(2, "wood", 1, PieceKind.GENERATOR)), nextUid = 3)
        shot { BoardScreen(content, state, GameSettings(reducedMotion = true), {}, {}, {}) }
        capture("board-day1-tutorial")
    }

    @Test fun boardOrdersDoneOffersRepair() {
        val content = content()
        val state = GameState(day = 3, coins = 440, energy = 150, energyAt = now(),
            board = board(0 to Piece(1, "wood", 1, PieceKind.GENERATOR), 2 to Piece(2, "wood", 3, PieceKind.ITEM)),
            delivered = content.ordersForDay(3).map { it.id }.toSet(), builtDays = setOf(1, 2), tutorialDone = true, nextUid = 3)
        shot { BoardScreen(content, state, GameSettings(reducedMotion = true), {}, {}, {}) }
        capture("board-orders-done-go-build")
    }

    @Test fun repairScreen() {
        val content = content()
        val state = GameState(day = 3, coins = 440, energy = 150, energyAt = now(),
            board = board(0 to Piece(1, "wood", 1, PieceKind.GENERATOR)), builtDays = setOf(1, 2), tutorialDone = true, nextUid = 2)
        shot { BuildScreen(content, state, GameSettings(reducedMotion = true), {}, {}) }
        Thread.sleep(800)
        capture("repair-screen")
    }

    @Test fun warehouseCards() {
        val content = content()
        val state = GameState(day = 4, coins = 2500, energy = 150, energyAt = now(), tutorialDone = true,
            warehouse = listOf(Piece(20, "wood", 1, PieceKind.ITEM), Piece(21, "metal", 2, PieceKind.ITEM), Piece(22, "fabric", 1, PieceKind.ITEM)),
            builtDays = setOf(1, 2, 3), nextUid = 30)
        shot { WarehouseScreen(content, state, {}, {}) }
        capture("warehouse")
    }

    @Test fun settingsPage() {
        shot { SettingsScreen(GameSettings(soundVolume = 0.7f), {}, {}, {}) }
        capture("settings")
    }

    @Test fun summaryPage() {
        val content = content()
        val state = GameState(day = 3, coins = 440, energy = 150, energyAt = now(), tutorialDone = true,
            delivered = content.ordersForDay(3).map { it.id }.toSet(), builtDays = setOf(1, 2, 3))
        shot { SummaryScreen(content, state, {}, {}) }
        Thread.sleep(1200)
        capture("summary")
    }

    @Test fun dialogueOverlay() {
        val content = content()
        val (id, scene) = content.dialogue.scenes.entries.first { it.value.lines.isNotEmpty() }
        val room = content.day(scene.day).room
        shot { DialogueOverlay(id, scene, room, false, reducedMotion = true, onFinish = {}) }
        Thread.sleep(800)
        capture("dialogue")
    }

    @Test fun itemInfoDialog() {
        val content = content()
        val state = GameState(day = 3, coins = 440, energy = 150, energyAt = now(), tutorialDone = true,
            board = board(2 to Piece(2, "wood", 3, PieceKind.ITEM)), nextUid = 3)
        shot { BoardScreen(content, state, GameSettings(reducedMotion = true), {}, {}, {}) }
        compose.onNodeWithTag("cell_2").performClick()
        compose.onNodeWithContentDescription("物品说明").performClick()
        compose.waitForIdle()
        save("game-dialog", compose.onNode(isDialog()).captureToImage().asAndroidBitmap())
    }
}

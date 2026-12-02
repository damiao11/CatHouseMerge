package com.example.cathousemerge.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.cathousemerge.BuildConfig
import com.example.cathousemerge.game.*
import kotlinx.coroutines.delay

// Success feedback is deliberately brief; informational/error messages remain longer.
internal fun gameMessageHoldMillis(effect: GameEffect?): Long =
    if (effect == GameEffect.DELIVER || effect == GameEffect.BUILD) 1200L else 2400L

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun CatHouseApp(
    content: GameContent,
    state: GameState,
    settings: GameSettings,
    message: String?,
    messageId: Long,
    onAction: (GameAction) -> Unit,
    onSettings: (GameSettings) -> Unit,
    onReset: () -> Unit,
    onMessageShown: () -> Unit,
    messageEffect: GameEffect? = null,
) {
    CatTheme {
        ProvideMotion(settings) {
        val motionEnabled = LocalMotionEnabled.current
        var screen by rememberSaveable { mutableStateOf("welcome") }
        var started by rememberSaveable { mutableStateOf(false) }
        var showDebug by remember { mutableStateOf(false) }
        var dialogueId by remember { mutableStateOf<String?>(null) }
        var choicePending by remember { mutableStateOf(false) }
        var toastVisible by remember { mutableStateOf(false) }
        var toastText by remember { mutableStateOf("") }
        val latestOnAction by rememberUpdatedState(onAction)
        val latestMessageShown by rememberUpdatedState(onMessageShown)
        // Dialogue and summary paint a dark scrim under the status bar, so their icons must turn white.
        val view = LocalView.current
        val lightStatusBarContent = dialogueId == null && screen != "summary"
        LaunchedEffect(lightStatusBarContent) {
            val window = view.context.findActivity()?.window ?: return@LaunchedEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = lightStatusBarContent
        }
        DisposableEffect(Unit) {
            onDispose {
                view.context.findActivity()?.window?.let { window ->
                    WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = true
                }
            }
        }
        LaunchedEffect(messageId) {
            if (!message.isNullOrBlank()) {
                toastText = message
                toastVisible = true
                delay(gameMessageHoldMillis(messageEffect))
                toastVisible = false
                delay(if (!motionEnabled) 0 else 220)
                latestMessageShown()
            } else toastVisible = false
        }
        LaunchedEffect(started, screen, state.day, state.delivered, state.builtDays, state.seenDialogue, state.choices) {
            if (!started) { dialogueId = null; choicePending = false; return@LaunchedEffect }
            // Repairing in place must keep the finished result on screen: the day's choice and
            // outro wait until the player is back on the board, while intro / cat scenes still play.
            val onBuild = screen == "build"
            val today = content.day(state.day)
            val intro = today.dialogue["intro"]?.takeIf { it !in state.seenDialogue }
            val catRequestDone = content.ordersForDay(state.day).any { it.type == "cat" && it.id in state.delivered }
            val catScene = content.dialogue.scenes.entries.firstOrNull {
                it.value.day == state.day && it.value.kind == "cat" && it.key !in state.seenDialogue && catRequestDone
            }?.key
            val built = state.day in state.builtDays
            val options = content.dialogue.scenes.filterValues { it.day == state.day && it.kind == "choice" }
            val needsChoice = built && options.isNotEmpty() && state.day !in state.choices && !onBuild
            val choice = state.choices[state.day]?.takeIf { built && it !in state.seenDialogue }
            val allDone = content.ordersForDay(state.day).all { it.id in state.delivered } && built
            val outro = today.dialogue["outro"]?.takeIf { allDone && !needsChoice && it !in state.seenDialogue }
            val next = intro ?: catScene ?: (if (onBuild) null else choice ?: outro)
            if (next != null && built && intro == null && catScene == null) delay(if (!motionEnabled) 0 else 950)
            dialogueId = next
            choicePending = needsChoice && intro == null && catScene == null
        }
        BackHandler(enabled = started && (screen != "board" || dialogueId != null || showDebug)) {
            when {
                showDebug -> showDebug = false
                dialogueId != null -> { dialogueId?.let { onAction(GameAction.SeenDialogue(it)) }; dialogueId = null }
                else -> screen = "board"
            }
        }
        Surface(Modifier.fillMaxSize(), color = Paper) {
            // The root fills the whole window; full-bleed layers (welcome, dialogue, summary) paint under
            // the status bar while every ordinary page keeps its own safe-area padding.
            Box(Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = screen,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = { fadeIn(tween(if (!motionEnabled) 0 else 180)) togetherWith fadeOut(tween(if (!motionEnabled) 0 else 120)) },
                    label = "screen",
                ) { route ->
                    // Welcome pads its own bottom actions and summary pads its own card.
                    val fullBleed = route == "welcome" || route == "summary"
                    Box(Modifier.fillMaxSize().then(if (fullBleed) Modifier else Modifier.safeDrawingPadding())) {
                        when (route) {
                            "welcome" -> WelcomeScreen(state, settings.reducedMotion) { started = true; screen = if (state.completed) "summary" else "board" }
                            "build" -> BuildScreen(content, state, settings, onAction) { screen = it }
                            "warehouse" -> WarehouseScreen(content, state, onAction) { screen = "board" }
                            "almanac" -> AlmanacScreen(content, state) { screen = "board" }
                            "settings" -> SettingsScreen(settings, onSettings, {
                                dialogueId = null
                                started = false
                                screen = "welcome"
                                onReset()
                            }) { screen = "board" }
                            "summary" -> SummaryScreen(content, state, onAction) { screen = it }
                            else -> BoardScreen(content, state, settings, onAction, { screen = it }, { if (BuildConfig.DEBUG) showDebug = true })
                        }
                    }
                }
                dialogueId?.let { id ->
                    content.dialogue.scenes[id]?.let { scene ->
                        val room = content.day(state.day).room
                        val roomRepaired = content.days.filter { it.room == room }.all { it.day in state.builtDays }
                        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                            DialogueOverlay(id, scene, room, roomRepaired, settings.reducedMotion) {
                                latestOnAction(GameAction.SeenDialogue(id))
                                dialogueId = null
                            }
                        }
                    }
                }
                if (choicePending && dialogueId == null) {
                    val options = content.dialogue.scenes.filterValues { it.day == state.day && it.kind == "choice" }
                    GameDialog(
                        onDismissRequest = {},
                        title = if (state.day == 14) "厨房，刷成什么颜色？" else "你要走了吗？",
                        content = { Text(if (state.day == 14) "煤球把刷子推到你面前，等你拿主意。" else "虎子抬起头，望着门口的你。", style = MaterialTheme.typography.bodyMedium, color = Ink) },
                        confirm = {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                options.forEach { (id, _) ->
                                    GamePrimaryButton(
                                        when {
                                            id.endsWith("warm") -> "米白"
                                            id.endsWith("green") -> "豆绿"
                                            id.endsWith("stay") -> "留下来"
                                            else -> "再想想"
                                        },
                                        onClick = { onAction(GameAction.Choose(id)) },
                                        modifier = Modifier.weight(1f).testTag("choice_$id"),
                                    )
                                }
                            }
                        },
                    )
                }
                val toastDensity = LocalDensity.current
                AnimatedVisibility(toastVisible && dialogueId == null && !choicePending,
                    Modifier.align(Alignment.Center).offset(y = (-32).dp).widthIn(max = 300.dp).fillMaxWidth().padding(horizontal = 16.dp),
                    enter = if (!motionEnabled) fadeIn(tween(0)) else fadeIn(tween(100)) +
                        scaleIn(Motion.settle(Motion.PANEL), initialScale = 0.9f) +
                        slideInVertically(Motion.settle(Motion.PANEL)) { with(toastDensity) { 8.dp.roundToPx() } },
                    exit = fadeOut(tween(if (!motionEnabled) 0 else 220))) {
                    // Passive feedback deliberately has no click/pointer handler, so it never blocks the game.
                    GamePanel(Modifier.testTag("game_toast").semantics { liveRegion = LiveRegionMode.Polite }) {
                        Text(toastText, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), color = Ink,
                            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    }
                }
                if (showDebug) DebugPanel(content, state, onAction) { showDebug = false }
            }
        }
        }
    }
}

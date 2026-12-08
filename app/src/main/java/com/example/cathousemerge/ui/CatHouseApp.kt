package com.example.cathousemerge.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.example.cathousemerge.BuildConfig
import com.example.cathousemerge.audio.LocalGameAudio
import com.example.cathousemerge.game.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
    discovery: String? = null,
    discoveryId: Long = 0,
    onDiscoveryShown: () -> Unit = {},
    onScreenView: (String) -> Unit = {},
    onDialogueFinish: (sceneId: String, skipped: Boolean, durationMs: Long) -> Unit = { _, _, _ -> },
    telemetrySummaryProvider: (() -> TelemetrySummary)? = null,
    telemetryFilePath: String? = null,
    onExportTelemetry: (() -> String)? = null,
    onClearTelemetry: (() -> Unit)? = null,
) {
    CatTheme {
        ProvideMotion(settings) {
        val motionEnabled = LocalMotionEnabled.current
        var screen by rememberSaveable { mutableStateOf("welcome") }
        var started by rememberSaveable { mutableStateOf(false) }
        var showDebug by remember { mutableStateOf(false) }
        var dialogueId by remember { mutableStateOf<String?>(null) }
        var dialogueOpenedAt by remember { mutableLongStateOf(0L) }
        LaunchedEffect(screen) { onScreenView(screen) }
        LaunchedEffect(dialogueId) {
            if (dialogueId != null) dialogueOpenedAt = SystemClock.uptimeMillis()
        }
        var choicePending by remember { mutableStateOf(false) }
        var toastVisible by remember { mutableStateOf(false) }
        var toastText by remember { mutableStateOf("") }
        var discoveryVisible by remember { mutableStateOf(false) }
        var discoveryItem by remember { mutableStateOf<ItemDef?>(null) }
        var prevDay by remember { mutableIntStateOf(state.day) }
        var stampDay by remember { mutableStateOf<Int?>(null) }
        LaunchedEffect(state.day, started, motionEnabled) {
            if (started && motionEnabled && state.day == prevDay + 1) {
                stampDay = state.day
            }
            prevDay = state.day
        }
        val audio = LocalGameAudio.current
        val onTitle = !started || screen == "welcome"
        LaunchedEffect(audio, onTitle, state.day, dialogueId != null) {
            audio.setScene(SoundCues.music(state.day, onTitle), SoundCues.ambience(state.day, onTitle), ducked = dialogueId != null)
        }
        val latestOnAction by rememberUpdatedState(onAction)
        val latestMessageShown by rememberUpdatedState(onMessageShown)
        val latestDiscoveryShown by rememberUpdatedState(onDiscoveryShown)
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
        LaunchedEffect(discoveryId) {
            val item = discovery?.let(content.itemById::get)
            if (item != null) {
                discoveryItem = item
                discoveryVisible = true
                delay(1600L)
                discoveryVisible = false
                delay(if (!motionEnabled) 0 else 220)
                latestDiscoveryShown()
            } else discoveryVisible = false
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
            audio.play(Sfx.UI_BACK)
            when {
                showDebug -> showDebug = false
                dialogueId != null -> {
                    dialogueId?.let { id ->
                        val elapsed = (SystemClock.uptimeMillis() - dialogueOpenedAt).coerceAtLeast(0L)
                        onDialogueFinish(id, true, elapsed)
                        onAction(GameAction.SeenDialogue(id))
                    }
                    dialogueId = null
                }
                else -> screen = "board"
            }
        }
        Surface(Modifier.fillMaxSize(), color = Paper) {
            // The root fills the whole window; full-bleed layers (welcome, dialogue, summary) paint under
            // the status bar while every ordinary page keeps its own safe-area padding.
            Box(Modifier.fillMaxSize()) {
                val appDensity = LocalDensity.current
                val subPages = remember { setOf("build", "warehouse", "almanac", "almanac_rooms", "settings") }
                AnimatedContent(
                    targetState = screen,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        val slidePx = with(appDensity) { 24.dp.toPx() }.roundToInt()
                        if (!motionEnabled) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else if (targetState in subPages) {
                            ContentTransform(
                                targetContentEnter = slideInVertically(Motion.settle<IntOffset>(Motion.SCENE)) { slidePx } + fadeIn(Motion.glide(Motion.NORMAL)),
                                initialContentExit = fadeOut(tween(durationMillis = 1, delayMillis = Motion.SCENE)),
                                targetContentZIndex = 1f,
                                sizeTransform = SizeTransform(clip = false),
                            )
                        } else if (initialState in subPages && targetState == "board") {
                            ContentTransform(
                                targetContentEnter = fadeIn(tween(1)),
                                initialContentExit = slideOutVertically(Motion.settle<IntOffset>(Motion.SCENE)) { slidePx } + fadeOut(Motion.glide(Motion.NORMAL)),
                                targetContentZIndex = 0f,
                                sizeTransform = SizeTransform(clip = false),
                            )
                        } else {
                            fadeIn(Motion.glide(Motion.NORMAL)) togetherWith fadeOut(Motion.glide(Motion.QUICK))
                        }
                    },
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
                            "almanac_rooms" -> AlmanacScreen(content, state, initialTab = "rooms") { screen = if (state.completed) "summary" else "board" }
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
                            DialogueOverlay(
                                id = id,
                                scene = scene,
                                room = room,
                                roomRepaired = roomRepaired,
                                reducedMotion = settings.reducedMotion,
                                onSkip = {
                                    val elapsed = (SystemClock.uptimeMillis() - dialogueOpenedAt).coerceAtLeast(0L)
                                    onDialogueFinish(id, true, elapsed)
                                    latestOnAction(GameAction.SeenDialogue(id))
                                    dialogueId = null
                                },
                            ) {
                                val elapsed = (SystemClock.uptimeMillis() - dialogueOpenedAt).coerceAtLeast(0L)
                                onDialogueFinish(id, false, elapsed)
                                latestOnAction(GameAction.SeenDialogue(id))
                                dialogueId = null
                            }
                        }
                    }
                }
                val choiceOptions = remember(state.day, content) {
                    content.dialogue.scenes.filterValues { it.day == state.day && it.kind == "choice" }
                }
                GameDialog(
                    visible = choicePending && dialogueId == null && choiceOptions.isNotEmpty(),
                    onDismissRequest = {},
                    title = if (state.day == 14) "厨房，刷成什么颜色？" else "你要走了吗？",
                    content = { Text(if (state.day == 14) "煤球把刷子推到你面前，等你拿主意。" else "虎子抬起头，望着门口的你。", style = MaterialTheme.typography.bodyMedium, color = Ink) },
                    confirm = {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            choiceOptions.forEach { (id, _) ->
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
                AnimatedVisibility(
                    discoveryVisible && dialogueId == null && !choicePending && discoveryItem != null,
                    // Over the top HUD (day/energy/coins), not the orders or board, so it never hides a piece the player is about to tap.
                    Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 8.dp, start = 16.dp, end = 16.dp),
                    enter = if (!motionEnabled) fadeIn(tween(0)) else fadeIn(tween(100)) +
                        slideInVertically(Motion.settle(Motion.PANEL)) { -with(toastDensity) { 12.dp.roundToPx() } },
                    exit = fadeOut(tween(if (!motionEnabled) 0 else 220)),
                ) {
                    discoveryItem?.let { item ->
                        GamePanel(Modifier.testTag("discovery_banner").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                GameImage(item.asset, null, Modifier.size(40.dp))
                                Text("新发现 · ${item.name} ${item.level}级", style = MaterialTheme.typography.titleSmall, color = Ink)
                            }
                        }
                    }
                }
                stampDay?.let { dayNumber ->
                    DayTransitionOverlay(day = dayNumber) { stampDay = null }
                }
                DebugPanel(
                    visible = showDebug,
                    content = content,
                    state = state,
                    onAction = onAction,
                    telemetrySummaryProvider = telemetrySummaryProvider,
                    telemetryFilePath = telemetryFilePath,
                    onExportTelemetry = onExportTelemetry,
                    onClearTelemetry = onClearTelemetry,
                ) { showDebug = false }
            }
        }
        }
    }
}

@Composable
private fun DayTransitionOverlay(day: Int, onFinish: () -> Unit) {
    val density = LocalDensity.current
    val scrimAlpha = remember(day) { Animatable(0f) }
    val stampScale = remember(day) { Animatable(1.6f) }
    val stampAlpha = remember(day) { Animatable(0f) }
    val shakeY = remember(day) { Animatable(0f) }
    val shakePx = with(density) { 2.dp.toPx() }

    LaunchedEffect(day) {
        launch { scrimAlpha.animateTo(0.72f, Motion.glide(160)) }
        delay(80)
        launch { stampAlpha.animateTo(1f, Motion.glide(90)) }
        launch { stampScale.animateTo(1f, Motion.jellyX(Motion.SCENE)) }
        delay(110)
        shakeY.snapTo(shakePx)
        launch { shakeY.animateTo(0f, Motion.shake()) }
        delay(660)
        val scrimOut = launch { scrimAlpha.animateTo(0f, Motion.glide(220)) }
        stampAlpha.animateTo(0f, Motion.glide(220))
        scrimOut.join()
        onFinish()
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = shakeY.value },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = scrimAlpha.value }
                .background(Color.Black)
                .clearAndSetSemantics { },
        )
        Surface(
            Modifier
                .testTag("day_transition_stamp")
                .graphicsLayer {
                    scaleX = stampScale.value
                    scaleY = stampScale.value
                    alpha = stampAlpha.value
                },
            shape = RoundedCornerShape(18.dp),
            color = CardPaper,
            border = BorderStroke(3.dp, DarkWood),
            shadowElevation = 8.dp,
        ) {
            Column(
                Modifier.padding(horizontal = 28.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("DAY $day", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DarkWood)
                Text("第 $day 天", fontSize = 28.sp, fontWeight = FontWeight.Black, color = Ink)
            }
        }
    }
}

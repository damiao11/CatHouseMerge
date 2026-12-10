package com.example.cathousemerge.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import com.example.cathousemerge.R
import com.example.cathousemerge.audio.LocalGameAudio
import com.example.cathousemerge.game.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal val LocalHintClockMs = staticCompositionLocalOf<() -> Long> { { SystemClock.uptimeMillis() } }

@Composable
internal fun BoardScreen(
    content: GameContent, state: GameState, settings: GameSettings,
    onAction: (GameAction) -> Unit, onNavigate: (String) -> Unit, onDebug: () -> Unit,
) {
    ProvideMotion(settings) {
    val motionEnabled = LocalMotionEnabled.current
    val engine = remember(content) { GameEngine(content) }
    var selected by remember(state.day) { mutableStateOf<Int?>(null) }
    var warehouseRect by remember { mutableStateOf(Rect.Zero) }
    var coinsRect by remember { mutableStateOf(Rect.Zero) }
    var boardRect by remember { mutableStateOf(Rect.Zero) }
    var screenOrigin by remember { mutableStateOf(Offset.Zero) }
    var hoveringWarehouse by remember { mutableStateOf(false) }
    val dragPreview = remember { mutableStateOf<DragPreview?>(null) }
    val boardMotion = remember { BoardMotionState() }
    val motionScope = rememberCoroutineScope()
    val coinsJelly = remember { JellyScale(1f) }
    val orderCenters = remember { mutableStateMapOf<String, Offset>() }
    val flyingCoins = remember { mutableStateListOf<FlyingCoin>() }
    var coinFrameTimeMs by remember { mutableLongStateOf(0L) }
    var nextCoinId by remember { mutableLongStateOf(1L) }
    val density = LocalDensity.current
    val demands = remember(state.board, state.delivered, state.day, content) { engine.itemDemandFeedback(state) }
    val hintClockMs = LocalHintClockMs.current
    var lastInteractionAt by remember { mutableLongStateOf(hintClockMs()) }
    var generatorTaps by remember { mutableStateOf(emptyMap<Long, Long>()) }
    var touching by remember { mutableStateOf(false) }
    val activeOrders = remember(content, state.day, state.delivered, state.board) {
        content.ordersForDay(state.day)
            .filter { it.id !in state.delivered }
            .sortedByDescending { engine.isOrderReady(state, it) }
    }
    val ordersCollapsed = activeOrders.isEmpty() && state.bubble.isEmpty()
    // A newly reopened strip must not inherit a disposed list's scroll/layout state.
    val ordersScroll = key(ordersCollapsed) { rememberLazyListState() }
    val hintsPaused = touching || ordersScroll.isScrollInProgress
    LaunchedEffect(ordersScroll.isScrollInProgress) {
        lastInteractionAt = hintClockMs()
    }
    var showInfo by remember { mutableStateOf(false) }
    var newToolRect by remember { mutableStateOf(Rect.Zero) }
    var sellConfirm by remember(state.day) { mutableStateOf(false) }
    var sellUndo by remember(state.day) { mutableStateOf<SellUndoRecord?>(null) }
    LaunchedEffect(sellUndo) {
        if (sellUndo != null) {
            delay(4000L)
            sellUndo = null
        }
    }
    LaunchedEffect(state.board, state.tutorialDone) {
        if (!state.tutorialDone && state.board.any { it?.kind == PieceKind.ITEM && it.level > 1 }) onAction(GameAction.TutorialComplete)
    }
    LaunchedEffect(flyingCoins.isNotEmpty(), motionEnabled) {
        if (!motionEnabled || flyingCoins.isEmpty()) {
            flyingCoins.clear()
            return@LaunchedEffect
        }
        while (flyingCoins.isNotEmpty()) {
            withFrameMillis {
                val nowMs = SystemClock.uptimeMillis()
                coinFrameTimeMs = nowMs
                flyingCoins.removeAll { nowMs >= it.startTimeMs + it.durationMs }
            }
        }
    }
    val piece = selected?.let { state.board.getOrNull(it) }
    val warehouseReachPx = with(LocalDensity.current) { 16.dp.toPx() }
    val expandedWarehouseRect = remember(warehouseRect, warehouseReachPx) {
        if (warehouseRect.width > 0f) warehouseRect.inflate(warehouseReachPx) else Rect.Zero
    }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { screenOrigin = it.boundsInRoot().topLeft }
        .pointerInput(Unit) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val pressed = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                        if (touching != pressed) {
                            touching = pressed
                            lastInteractionAt = hintClockMs()
                        }
                    }
                }
            } finally {
                touching = false
                lastInteractionAt = hintClockMs()
            }
        }) {
        GameBackground(Modifier.matchParentSize())
        val fontScale = LocalDensity.current.fontScale
        val headerHeight = 60.dp * (fontScale * .9f).coerceAtLeast(1f)
        val dayStampHeight = (38.dp * fontScale + 12.dp).coerceAtLeast(54.dp)
        val footerHeight = (if (maxHeight < 660.dp && fontScale <= 1.15f) 80.dp else 94.dp) * (fontScale * .88f).coerceAtLeast(1f)
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().height(headerHeight), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GamePanel(Modifier.width(50.dp).height(dayStampHeight).testTag("day_stamp")
                    .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); val released = withTimeoutOrNull(3000) { waitForUpOrCancellation(); true }; if (released == null) onDebug() } }
                    .semantics { contentDescription = "第${state.day}天" }, color = Wood, radius = 12.dp) {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("天", fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = Ink)
                        Box(Modifier.fillMaxWidth().padding(horizontal = 3.dp).background(CardPaper, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                            Text(state.day.toString(), fontSize = minOf(23f, 28f / fontScale).sp, lineHeight = 26.sp, fontWeight = FontWeight.Black, color = Ink, maxLines = 1)
                        }
                    }
                }
                BoardEnergy(state.energy, state.energyAt, Modifier.weight(1.15f))
                BoardCoins(state.coins, coinsJelly, Modifier.weight(1f).onGloballyPositioned { coinsRect = it.boundsInRoot() })
                GameSquareButton(Icons.Outlined.Pets, "图鉴", Modifier.width(40.dp).fillMaxHeight().testTag("almanac_open")) { onNavigate("almanac") }
                GameSquareButton(Icons.Outlined.Settings, "设置", Modifier.width(40.dp).fillMaxHeight().testTag("settings_open")) { onNavigate("settings") }
            }
            // These slots stay fixed when a selection, reward, or end-of-day action appears.
            Box(Modifier.fillMaxWidth().height(120.dp).testTag("order_slot"), contentAlignment = Alignment.Center) {
                if (ordersCollapsed) {
                    GamePanel(Modifier.fillMaxWidth().testTag("orders_completed"), color = DemandSatisfied) {
                        Row(Modifier.heightIn(min = 54.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.CheckCircle, null, Modifier.size(20.dp), tint = Leaf)
                            Text("今日订单已完成", Modifier.weight(1f), fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, color = Leaf, maxLines = 2)
                            // One slot, two mutually exclusive next steps: repair first, otherwise end the day.
                            if (state.day !in state.builtDays) {
                                GamePrimaryButton("去修缮", { onNavigate("build") }, Modifier.testTag("go_build"), done = true)
                            } else if (engine.canAdvance(state)) {
                                GamePrimaryButton(if (state.day == 24) "看看新家" else "结束这一天", { onNavigate("summary") }, Modifier.testTag("summary_open"), done = true)
                            } else Text("${content.ordersForDay(state.day).size}/${content.ordersForDay(state.day).size}", fontSize = 12.sp, color = Leaf)
                        }
                    }
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        // The card keeps the 06 widths as a ceiling and shrinks so a 24dp peek always stays free.
                        // The scroll hint lives in that peek, so it can never sit on the deliver button.
                        val spec = orderCardSpecWidth(fontScale)
                        val toolW = if (state.bubble.isNotEmpty()) 48.dp else 0.dp
                        val gap = 10.dp
                        val peek = 24.dp
                        val avail = (maxWidth - (if (toolW > 0.dp) toolW + gap else 0.dp) - peek).coerceAtLeast(0.dp)
                        val cardW = minOf(spec, avail).coerceAtLeast(ORDER_CARD_MIN_WIDTH)
                        val scope = rememberCoroutineScope()
                        val canScrollForward by remember(ordersScroll) { derivedStateOf { ordersScroll.canScrollForward } }
                        val lastIndex = ((if (state.bubble.isNotEmpty()) 1 else 0) + (if (engine.canAdvance(state)) 1 else 0) + activeOrders.size - 1).coerceAtLeast(0)
                        val orderFadeIn = if (motionEnabled) Motion.glide<Float>(Motion.NORMAL) else null
                        val orderPlacement = if (motionEnabled) Motion.settle<IntOffset>(Motion.PANEL) else null
                        val orderFadeOut = if (motionEnabled) Motion.glide<Float>(Motion.QUICK) else null
                        LazyRow(Modifier.fillMaxSize().testTag("orders"), state = ordersScroll, contentPadding = PaddingValues(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                            if (state.bubble.isNotEmpty()) item(key = "tools") {
                                Box(Modifier.animateItem(orderFadeIn, orderPlacement, orderFadeOut)) {
                                    NewToolCard(state.bubble, boardRect, { newToolRect = it }, onAction) { dragPreview.value = it }
                                }
                            }
                            if (engine.canAdvance(state)) item(key = "advance") {
                                val summaryInteraction = remember { MutableInteractionSource() }
                                GamePanel(Modifier.animateItem(orderFadeIn, orderPlacement, orderFadeOut).width(156.dp).height(104.dp).testTag("summary_open").clickable(interactionSource = summaryInteraction, indication = null) { onNavigate("summary") }, color = DemandSatisfied, interactionSource = summaryInteraction) {
                                    Column(Modifier.align(Alignment.Center).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(24.dp), tint = Leaf)
                                        Text(if (state.day == 24) "看看新家" else "结束这一天", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Leaf)
                                        Text("工具可以稍后再领", fontSize = 10.sp, color = Muted)
                                    }
                                }
                            }
                            items(activeOrders, key = OrderDef::id) { order ->
                                Box(Modifier.animateItem(orderFadeIn, orderPlacement, orderFadeOut).onGloballyPositioned { orderCenters[order.id] = it.boundsInRoot().center }) {
                                    OrderCard(content, state, order, engine.orderProgress(state, order), engine.isOrderReady(state, order), cardW) {
                                        if (motionEnabled && engine.isOrderReady(state, order) && coinsRect.width > 0f) {
                                            val startLocal = (orderCenters[order.id] ?: coinsRect.center) - screenOrigin
                                            val endLocal = coinsRect.center - screenOrigin
                                            val count = (order.reward / 25).coerceIn(3, 5)
                                            val nowMs = SystemClock.uptimeMillis()
                                            coinFrameTimeMs = nowMs
                                            repeat(count) { i ->
                                                flyingCoins += FlyingCoin(
                                                    id = nextCoinId++,
                                                    start = startLocal,
                                                    end = endLocal,
                                                    startTimeMs = nowMs + i * 40L,
                                                )
                                            }
                                            motionScope.launch {
                                                delay(500L + (count - 1) * 40L)
                                                coinsJelly.pop(1.12f, 0.90f, Motion.NORMAL)
                                            }
                                        }
                                        onAction(GameAction.Deliver(order.id))
                                    }
                                }
                            }
                        }
                        // The hint sits in the vertical middle so it never covers the deliver button or the reward.
                        if (canScrollForward) {
                            val hasReadyOffscreen by remember(ordersScroll, activeOrders, state.board) {
                                derivedStateOf {
                                    val visible = ordersScroll.layoutInfo.visibleItemsInfo
                                    if (visible.isEmpty()) false
                                    else {
                                        val lastVisibleKey = visible.lastOrNull()?.key
                                        val lastVisibleOrderIdx = activeOrders.indexOfFirst { it.id == lastVisibleKey }
                                        if (lastVisibleOrderIdx < 0) activeOrders.any { engine.isOrderReady(state, it) }
                                        else activeOrders.drop(lastVisibleOrderIdx + 1).any { engine.isOrderReady(state, it) }
                                    }
                                }
                            }
                            val hintInteraction = remember { MutableInteractionSource() }
                            GamePanel(Modifier.align(Alignment.CenterEnd).size(28.dp).testTag("orders_scroll_hint")
                                .clickable(interactionSource = hintInteraction, indication = null) { scope.launch { ordersScroll.animateScrollToItem((ordersScroll.firstVisibleItemIndex + 1).coerceAtMost(lastIndex)) } }, radius = 14.dp, interactionSource = hintInteraction) {
                                Icon(Icons.Outlined.ChevronRight, "更多订单", Modifier.align(Alignment.Center).size(18.dp), tint = DarkWood)
                                if (hasReadyOffscreen) {
                                    Box(
                                        Modifier.align(Alignment.TopEnd)
                                            .padding(2.dp)
                                            .size(8.dp)
                                            .background(ReadyGreen, CircleShape)
                                            .border(1.dp, Leaf, CircleShape)
                                            .testTag("orders_ready_dot"),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            MergeBoard(
                content = content,
                board = state.board,
                day = state.day,
                selected = selected,
                generatorCap = engine.generatorCap(state.day),
                reducedMotion = !motionEnabled,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                demands = demands,
                mainChain = GeneratorHints.mainChain(content, state.day),
                energy = state.energy,
                lastInteractionAt = lastInteractionAt,
                generatorTaps = generatorTaps,
                hintsPaused = hintsPaused,
                motion = boardMotion,
                warehouseRect = warehouseRect,
                expandedWarehouseRect = expandedWarehouseRect,
                coinsRect = coinsRect,
                onHoverWarehouse = { hoveringWarehouse = it },
                onBounds = { boardRect = it },
                onAccessibleStore = { index ->
                    sellUndo = null
                    state.board.getOrNull(index)?.let { if (state.day >= 4 && state.warehouse.size < state.warehouseCapacity) boardMotion.recordLeaveTarget(it.uid, toCoins = false) }
                    onAction(GameAction.Store(index))
                    if (state.day >= 4 && state.warehouse.size < state.warehouseCapacity) selected = null
                },
                onDragPreview = { dragPreview.value = it },
                onTap = { index ->
                    sellUndo = null
                    selected = if (selected == index && state.board[index]?.kind == PieceKind.ITEM) null else index
                    lastInteractionAt = hintClockMs()
                    val tapped = state.board[index]
                    if (tapped?.kind == PieceKind.GENERATOR) {
                        boardMotion.recordGeneratorTap(index, tapped.uid)
                        if (state.energy > 0 && state.board.none { it == null }) {
                            boardMotion.triggerShake(tapped.uid, density, motionScope, motionEnabled)
                        } else {
                            boardMotion.triggerTapRelease(tapped.uid, isGenerator = true, motionScope, motionEnabled)
                        }
                        generatorTaps = generatorTaps + (tapped.uid to lastInteractionAt)
                        onAction(GameAction.Spawn(index))
                    } else if (tapped != null) {
                        boardMotion.triggerTapRelease(tapped.uid, isGenerator = false, motionScope, motionEnabled)
                    }
                },
                onDrop = { from, to, rootPosition, releaseVelocity ->
                    sellUndo = null
                    hoveringWarehouse = false
                    val inWarehouse = warehouseRect.contains(rootPosition) ||
                        (to == null && expandedWarehouseRect.contains(rootPosition))
                    val dragged = state.board.getOrNull(from)
                    val cellPx = if (boardRect.width > 0f) boardRect.width / BOARD_COLS else 0f
                    if (inWarehouse) {
                        if (dragged != null && state.day >= 4 && state.warehouse.size < state.warehouseCapacity) {
                            boardMotion.recordLeaveTarget(dragged.uid, toCoins = false)
                        } else if (dragged != null) {
                            boardMotion.triggerInvalidDrop(dragged.uid, from, rootPosition - boardRect.topLeft, cellPx, motionScope, motionEnabled, releaseVelocity)
                        }
                        onAction(GameAction.Store(from))
                        selected = if (state.day >= 4 && state.warehouse.size < state.warehouseCapacity) null else from
                    } else if (to != null && from != to) {
                        if (dragged != null) {
                            if (engine.canMove(state, from, to)) {
                                boardMotion.recordLanding(dragged.uid, rootPosition - boardRect.topLeft, from, to, releaseVelocity)
                            } else {
                                boardMotion.triggerInvalidDrop(dragged.uid, from, rootPosition - boardRect.topLeft, cellPx, motionScope, motionEnabled, releaseVelocity)
                            }
                        }
                        onAction(GameAction.Move(from, to))
                        // Keep the frame on the source when the engine is going to reject the drop.
                        selected = if (engine.canMove(state, from, to)) to else from
                    } else if (dragged != null) {
                        boardMotion.triggerInvalidDrop(dragged.uid, from, rootPosition - boardRect.topLeft, cellPx, motionScope, motionEnabled, releaseVelocity)
                    }
                },
            )
            Row(Modifier.fillMaxWidth().height(footerHeight).testTag("board_footer"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val canBuild = !state.completed && state.day !in state.builtDays && state.coins >= content.day(state.day).build.cost
                FooterEntrance(Icons.Outlined.Home, "修缮", Modifier.width(48.dp).fillMaxHeight().testTag("build_open"),
                    badge = canBuild, reducedMotion = !motionEnabled, stateDescription = if (canBuild) "可以修缮" else null) { onNavigate(if (state.completed) "summary" else "build") }
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().testTag("board_action_slot")) {
                    // Selling unlocks on day 2; only then does the column reserve its 54dp.
                    val sellVisible = state.day >= 2 && piece?.kind == PieceKind.ITEM
                    val infoTitleWidth = (maxWidth - if (sellVisible) 54.dp else 0.dp).coerceAtLeast(0.dp)
                    GamePanel(Modifier.fillMaxSize().testTag("item_info")) {
                        if (piece != null) {
                            BoxWithConstraints(
                                Modifier.fillMaxSize().padding(start = 9.dp, end = if (sellVisible) 55.dp else 9.dp, top = 29.dp, bottom = 5.dp),
                            ) {
                                val lineHeightSp = 15.sp
                                val showDesc = maxHeight >= (38.dp * (fontScale * 0.85f).coerceAtLeast(1f))
                                Column(
                                    Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                                ) {
                                    if (showDesc) {
                                        Text(
                                            // Line 2 already says "点击产出材料" for generators; keep line 1 from repeating it.
                                            if (piece.kind == PieceKind.GENERATOR) "拖动可调整位置。" else itemDescription(piece, content),
                                            fontSize = 11.sp,
                                            lineHeight = lineHeightSp,
                                            color = Muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(
                                        Modifier.testTag("item_next_level").semantics(mergeDescendants = true) {},
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        if (piece.kind == PieceKind.ITEM) {
                                            val nextItem = content.itemById["${piece.chain}_${piece.level + 1}"]
                                            if (nextItem != null) {
                                                Text("两个合成 →", fontSize = 12.sp, lineHeight = lineHeightSp, color = Ink, fontWeight = FontWeight.Medium, maxLines = 1)
                                                GameImage(nextItem.asset, null, Modifier.size(20.dp))
                                                Text("${nextItem.name} ${nextItem.level}级", fontSize = 12.sp, lineHeight = lineHeightSp, color = Ink, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            } else {
                                                MaxLevelCrown(size = 14.dp)
                                                Text("已是最高级，无法再合成", fontSize = 12.sp, lineHeight = lineHeightSp, color = Ink, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        } else {
                                            val genText = if (state.day >= 4) "点击产出材料 · 两个同级可升级" else "点击产出材料"
                                            Text(genText, fontSize = 12.sp, lineHeight = lineHeightSp, color = Ink, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        } else if (sellUndo != null) {
                            val undo = sellUndo!!
                            Row(
                                Modifier.fillMaxSize().padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    "已卖出 ${undo.name} ${undo.level}级",
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                GameSecondaryButton(
                                    "撤销",
                                    {
                                        onAction(GameAction.UndoSell(undo.index, undo.chain, undo.level, undo.price))
                                        sellUndo = null
                                    },
                                    Modifier.testTag("sell_undo"),
                                )
                            }
                        } else {
                            val cheapestSellable = remember(state.board, state.day, state.delivered, content) {
                                BoardAdvice.cheapestSellableIndex(engine, state)
                            }
                            val sellCandidate = cheapestSellable?.let { state.board.getOrNull(it) }
                            if (cheapestSellable != null && sellCandidate != null) {
                                Row(
                                    Modifier.fillMaxSize().padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        "棋盘快满了 · 可卖出「${pieceName(sellCandidate, content)}」或入仓",
                                        Modifier.weight(1f).testTag("board_full_tip"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Ink,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    GameSecondaryButton("选中", { selected = cheapestSellable }, Modifier.testTag("board_full_select"))
                                }
                            } else if (BoardAdvice.isLowEnergy(state)) {
                                Box(Modifier.fillMaxSize().padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        if (state.energy <= 0) "体力已用完 · 每 2 分钟恢复 1 点，稍后再来吧"
                                        else "体力不多了（剩 ${state.energy} 点）· 慢点合成，明天再来也可以",
                                        Modifier.testTag("low_energy_tip"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Muted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    if (piece != null) {
                        val headingText = "${pieceName(piece, content)} ${piece.level}级"
                        val headingEm = headingText.fold(0f) { sum, ch -> sum + when { ch.isWhitespace() -> .35f; ch.code < 128 -> .62f; else -> 1f } }
                        val headingSize = minOf(13f, (infoTitleWidth.value - 38f) / (headingEm * fontScale)).coerceAtLeast(9f)
                        Box(
                            Modifier.align(Alignment.TopStart).widthIn(min = 48.dp, max = infoTitleWidth).heightIn(min = 48.dp)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showInfo = true },
                            contentAlignment = Alignment.TopStart,
                        ) {
                            Row(Modifier.testTag("item_info_heading")
                                .background(DarkWood, RoundedCornerShape(topStart = 12.dp, bottomEnd = 8.dp)).padding(start = 2.dp, top = 2.dp, end = 2.dp, bottom = 3.dp)
                                .background(Wood, RoundedCornerShape(topStart = 10.dp, bottomEnd = 6.dp)).padding(start = 6.dp, end = 3.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(headingText, Modifier.weight(1f, fill = false), fontSize = headingSize.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Icon(Icons.Outlined.Info, "物品说明", Modifier.padding(start = 3.dp).size(20.dp).background(DarkWood, RoundedCornerShape(4.dp)), tint = CardPaper)
                            }
                        }
                        if (sellVisible) {
                            val price = (content.itemById[piece.itemId]?.value?.div(2) ?: 1).coerceAtLeast(1)
                            val sellInteraction = remember { MutableInteractionSource() }
                            Column(Modifier.align(Alignment.CenterEnd).padding(end = 5.dp).width(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("出售", Modifier.testTag("sell_label"), fontSize = 10.sp, lineHeight = 14.sp, color = Muted, fontWeight = FontWeight.Bold)
                                Box(Modifier.size(48.dp).testTag("sell_selected").clickable(interactionSource = sellInteraction, indication = null) {
                                    // Order materials ask once before they leave the board; everything else sells straight away.
                                    if (piece.itemId in demands) sellConfirm = true
                                    else {
                                        boardMotion.recordLeaveTarget(piece.uid, toCoins = true)
                                        selected?.let { idx ->
                                            sellUndo = SellUndoRecord(idx, piece.chain, piece.level, price, pieceName(piece, content))
                                            onAction(GameAction.Sell(idx))
                                        }
                                        selected = null
                                    }
                                }, contentAlignment = Alignment.Center) {
                                    GamePanel(Modifier.size(42.dp), ReadyGreen, 11.dp, interactionSource = sellInteraction) {
                                        GameCoinIcon(Modifier.align(Alignment.TopStart).padding(2.dp), size = 24.dp)
                                        Text(price.toString(), Modifier.align(Alignment.BottomEnd).padding(end = 3.dp), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = Ink)
                                    }
                                }
                            }
                        }
                    }
                }
                val warehouseHoverScale by animateFloatAsState(
                    targetValue = if (hoveringWarehouse && motionEnabled) 1.1f else 1f,
                    animationSpec = if (motionEnabled) Motion.jellyX(Motion.NORMAL) else tween(0),
                    label = "warehouseHover",
                )
                FooterEntrance(
                    if (hoveringWarehouse) Icons.Filled.Inventory2 else Icons.Outlined.Inventory2,
                    "仓库",
                    Modifier.width(48.dp).fillMaxHeight().testTag("warehouse_open")
                        .onGloballyPositioned { warehouseRect = it.boundsInRoot() }
                        .graphicsLayer { scaleX = warehouseHoverScale; scaleY = warehouseHoverScale },
                    subtitle = if (state.day < 4) "第4天开放" else "${state.warehouse.size}/${state.warehouseCapacity}",
                    locked = state.day < 4,
                ) { onNavigate("warehouse") }
            }
        }
        if (!state.tutorialDone && state.day == 1) {
            tutorialGuide(state)?.let { guide -> TutorialOverlay(guide, boardRect, newToolRect, screenOrigin, !motionEnabled) }
        }
        DragPreviewOverlay(dragPreview, screenOrigin)
        if (flyingCoins.isNotEmpty()) {
            Canvas(Modifier.fillMaxSize()) {
                val nowMs = coinFrameTimeMs
                val arcMax = 42.dp.toPx()
                val r = 8.dp.toPx()
                val strokeW = 1.5.dp.toPx()
                for (coin in flyingCoins) {
                    if (nowMs < coin.startTimeMs) continue
                    val t = ((nowMs - coin.startTimeMs).toFloat() / coin.durationMs).coerceIn(0f, 1f)
                    val eased = Motion.glideEase(t)
                    val lift = arcMax * 4f * eased * (1f - eased)
                    val cx = coin.start.x + (coin.end.x - coin.start.x) * eased
                    val cy = coin.start.y + (coin.end.y - coin.start.y) * eased - lift
                    val pos = Offset(cx, cy)
                    drawCircle(Wood, r, pos)
                    drawCircle(DarkWood, r, pos, style = androidx.compose.ui.graphics.drawscope.Stroke(strokeW))
                    drawCircle(CardPaper.copy(alpha = 0.7f), r * 0.35f, pos)
                }
            }
        }
        val sellTarget = piece?.takeIf { it.kind == PieceKind.ITEM }
        var lastSellPiece by remember { mutableStateOf<Piece?>(null) }
        if (sellConfirm && sellTarget != null) lastSellPiece = sellTarget
        val activeSellPiece = sellTarget ?: lastSellPiece
        GameDialog(
            visible = sellConfirm && sellTarget != null,
            onDismissRequest = { sellConfirm = false },
            title = "正被订单需要",
            content = {
                activeSellPiece?.let { p ->
                    Text("${pieceName(p, content)} ${p.level}级正被订单需要，确定卖出吗？", style = MaterialTheme.typography.bodyMedium, color = Ink)
                }
            },
            confirm = {
                val price = activeSellPiece?.let { (content.itemById[it.itemId]?.value?.div(2) ?: 1).coerceAtLeast(1) } ?: 1
                GamePrimaryButton("卖出 · ${price}金币", {
                    activeSellPiece?.let { boardMotion.recordLeaveTarget(it.uid, toCoins = true) }
                    val idx = selected
                    if (idx != null && activeSellPiece != null) {
                        sellUndo = SellUndoRecord(idx, activeSellPiece.chain, activeSellPiece.level, price, pieceName(activeSellPiece, content))
                        onAction(GameAction.Sell(idx))
                    }
                    selected = null
                    sellConfirm = false
                }, Modifier.fillMaxWidth().testTag("confirm_sell"))
            },
            dismiss = { GameSecondaryButton("留着", { sellConfirm = false }, Modifier.fillMaxWidth()) },
        )
        var lastInfoPiece by remember { mutableStateOf<Piece?>(null) }
        if (showInfo && piece != null) lastInfoPiece = piece
        val activeInfoPiece = piece ?: lastInfoPiece
        GameDialog(
            visible = showInfo && piece != null,
            onDismissRequest = { showInfo = false },
            title = activeInfoPiece?.let { "${pieceName(it, content)} ${it.level}级" }.orEmpty(),
            content = {
                activeInfoPiece?.let { p ->
                    if (p.kind == PieceKind.ITEM) {
                        val chainItems = content.chainById[p.chain]?.itemIds?.mapNotNull { content.itemById[it] }.orEmpty()
                        if (chainItems.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("info_chain_row"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                chainItems.forEachIndexed { idx, item ->
                                    if (idx > 0) {
                                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(12.dp), tint = Muted)
                                    }
                                    val isCurrent = item.level == p.level
                                    val isDiscovered = item.id in state.discovered
                                    Box(
                                        Modifier.size(36.dp)
                                            .then(if (isCurrent) Modifier.border(2.dp, SelectionYellow, RoundedCornerShape(8.dp)) else Modifier)
                                            .padding(2.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        GameImage(
                                            item.asset,
                                            null,
                                            Modifier.size(32.dp),
                                            colorFilter = if (isDiscovered) null else ColorFilter.tint(Ink.copy(alpha = 0.35f), BlendMode.SrcIn),
                                        )
                                        if (idx == chainItems.lastIndex) {
                                            MaxLevelCrown(Modifier.align(Alignment.BottomEnd), 12.dp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Text(itemDescription(p, content), style = MaterialTheme.typography.bodyMedium, color = Ink)
                    Text("同种同级物品可合成。仓库开放后，将物品拖到右下角仓库入口存放；订单只认棋盘上的物品。",
                        style = MaterialTheme.typography.bodySmall, color = Muted)
                }
            },
            confirm = { GamePrimaryButton("知道了", { showInfo = false }, Modifier.fillMaxWidth()) },
        )
    }
    }
}

@Composable
private fun FooterEntrance(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, subtitle: String? = null, locked: Boolean = false,
                           badge: Boolean = false, reducedMotion: Boolean = false, stateDescription: String? = null, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val motionEnabled = LocalMotionEnabled.current
    GamePanel(modifier.clickable(interactionSource = interactionSource, indication = null, onClick = onClick).semantics { if (stateDescription != null) this.stateDescription = stateDescription }, interactionSource = interactionSource) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(horizontal = 1.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Box { Icon(icon, null, Modifier.size(23.dp), tint = Ink); if (locked) Icon(Icons.Outlined.Lock, null, Modifier.align(Alignment.TopEnd).size(11.dp).background(Wood, CircleShape), tint = DarkWood) }
                Text(label, fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = Ink)
                subtitle?.let { Text(it, fontSize = 8.sp, lineHeight = 11.sp, color = Muted, maxLines = 2) }
            }
            if (badge) {
                val badgeScale = remember { Animatable(if (reducedMotion || !motionEnabled) 1f else 0f) }
                LaunchedEffect(badge, reducedMotion, motionEnabled) {
                    if (reducedMotion || !motionEnabled) {
                        badgeScale.snapTo(1f)
                    } else {
                        badgeScale.snapTo(0f)
                        badgeScale.animateTo(1f, Motion.jellyX(Motion.NORMAL))
                        while (true) {
                            delay(2400L)
                            badgeScale.snapTo(1.22f)
                            badgeScale.animateTo(1f, Motion.jellyX(Motion.NORMAL))
                        }
                    }
                }
                Box(Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 3.dp).size(10.dp).graphicsLayer {
                    scaleX = badgeScale.value
                    scaleY = badgeScale.value
                }.background(SelectionYellow, CircleShape).border(1.dp, DarkWood, CircleShape).testTag("build_badge"))
            }
        }
    }
}

@Composable
private fun BoardEnergy(energy: Int, energyAt: Long, modifier: Modifier) {
    val motionEnabled = LocalMotionEnabled.current
    val density = LocalDensity.current
    var expanded by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var prevEnergy by remember { mutableIntStateOf(energy) }
    var showPlusOne by remember { mutableStateOf(false) }
    val plusProgress = remember { Animatable(0f) }

    LaunchedEffect(energy, motionEnabled) {
        if (energy == prevEnergy + 1 && motionEnabled) {
            prevEnergy = energy
            showPlusOne = true
            plusProgress.snapTo(0f)
            plusProgress.animateTo(1f, Motion.glide(600))
            showPlusOne = false
        } else {
            prevEnergy = energy
            showPlusOne = false
        }
    }

    LaunchedEffect(energy, energyAt) {
        if (energy >= MAX_ENERGY) return@LaunchedEffect
        // A one-second text tick, not an animation: wake exactly when the displayed second changes
        // (aligned to energyAt) so the countdown neither drifts nor skips a second.
        while (true) {
            now = System.currentTimeMillis()
            delay(1000L - (now - energyAt).coerceAtLeast(0) % 1000L)
        }
    }
    val countdown = if (energy >= MAX_ENERGY) 0 else ((ENERGY_INTERVAL_MS - (now - energyAt).coerceAtLeast(0) % ENERGY_INTERVAL_MS) / 1000).toInt()
    val isUrgent = energy < MAX_ENERGY && countdown <= 10
    Box(modifier) {
        GamePanel(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { expanded = true }.semantics { contentDescription = "体力 $energy，下一点恢复倒计时 $countdown 秒" }, radius = 24.dp) {
            Row(Modifier.fillMaxWidth().padding(start = 3.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(23.dp).background(Color(0xFFEAF4FA), CircleShape).border(1.dp, DarkWood, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Bolt, null, Modifier.size(18.dp), tint = Color(0xFF2F7BAE)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    RollingNumber(energy, fontSize = minOf(16f, 20f / LocalDensity.current.fontScale).sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
                    Text(if (energy >= MAX_ENERGY) "已满" else "%02d:%02d".format(countdown / 60, countdown % 60), fontSize = 9.sp, lineHeight = 11.sp, color = if (isUrgent) Amber else Muted, maxLines = 1)
                }
            }
        }
        if (showPlusOne) {
            Text(
                "+1",
                Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        val t = plusProgress.value
                        translationY = with(density) { (-16).dp.toPx() } * t
                        alpha = (1f - t).coerceIn(0f, 1f)
                    }
                    .clearAndSetSemantics { },
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                color = Leaf,
            )
        }
        if (expanded) {
            Popup(alignment = Alignment.TopStart, onDismissRequest = { expanded = false }) {
                GamePanel(Modifier.padding(top = 48.dp).widthIn(min = 164.dp).testTag("energy_popover").semantics(mergeDescendants = true) {}) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("体力 $energy / $MAX_ENERGY", style = MaterialTheme.typography.titleSmall, color = Ink)
                        if (energy >= MAX_ENERGY) {
                            Text("已回满", style = MaterialTheme.typography.bodySmall, color = Leaf)
                        } else {
                            Text("下一点 %02d:%02d".format(countdown / 60, countdown % 60), style = MaterialTheme.typography.bodySmall, color = Muted)
                            val totalSeconds = (MAX_ENERGY - energy - 1) * (ENERGY_INTERVAL_MS / 1000).toInt() + countdown
                            val totalMinutes = (totalSeconds + 59) / 60
                            val hours = totalMinutes / 60
                            val minutes = totalMinutes % 60
                            val fullText = if (hours > 0) "约 $hours 小时 $minutes 分回满" else "约 $minutes 分回满"
                            Text(fullText, style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoardCoins(coins: Int, jelly: JellyScale, modifier: Modifier) {
    GamePanel(
        modifier.heightIn(min = 44.dp)
            .graphicsLayer {
                scaleX = jelly.x.value
                scaleY = jelly.y.value
            }
            .semantics { contentDescription = "金币 $coins" },
        radius = 24.dp,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            GameCoinIcon(size = 20.dp)
            BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val font = minOf(18f, maxWidth.value / (coins.toString().length.coerceAtLeast(1) * .62f * LocalDensity.current.fontScale)).coerceAtLeast(8f)
                RollingNumber(coins, fontSize = font.sp, lineHeight = (font + 3).sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private data class FlyingCoin(val id: Long, val start: Offset, val end: Offset, val startTimeMs: Long, val durationMs: Long = 500L)

@Composable
private fun NewToolCard(bubble: List<Piece>, boardRect: Rect, onBounds: (Rect) -> Unit, onAction: (GameAction) -> Unit, onDragPreview: (DragPreview?) -> Unit) {
    val tool = bubble.firstOrNull() ?: return
    val latestBoardRect by rememberUpdatedState(boardRect)
    val latestAction by rememberUpdatedState(onAction)
    val latestPreview by rememberUpdatedState(onDragPreview)
    var origin by remember(tool.uid) { mutableStateOf(Offset.Zero) }
    var pickedUp by remember(tool.uid) { mutableStateOf(false) }
    // A narrow bubble keeps the first order card on screen; the count badge carries the rest.
    GamePanel(Modifier.width(48.dp).height(104.dp).testTag("new_tools").onGloballyPositioned { onBounds(it.boundsInRoot()) }, color = CardPaper) {
        Box(Modifier.fillMaxSize().semantics { contentDescription = "新工具 ${bubble.size} 件" }, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(Modifier.size(40.dp).testTag("bubble_${tool.uid}").onGloballyPositioned { origin = it.boundsInRoot().topLeft }.pointerInput(tool.uid) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val start = down.position
                        var moved = false
                        var lastX = start.x
                        var lastTimeMs = down.uptimeMillis
                        var vx = 0f
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                // Canceled gestures arrive consumed and must never become a tap or drop.
                                if (change.isConsumed) break
                                val position = change.position
                                val dt = (change.uptimeMillis - lastTimeMs).coerceAtLeast(8L)
                                val instVx = (position.x - lastX) / (dt / 1000f)
                                vx = if (dt > 60L) 0f else vx * 0.5f + instVx * 0.5f
                                lastX = position.x
                                lastTimeMs = change.uptimeMillis
                                if ((position - start).getDistance() > 12.dp.toPx()) moved = true
                                if (moved) {
                                    pickedUp = true
                                    change.consume()
                                    latestPreview(DragPreview(tool, origin + position, 44.dp, vx))
                                }
                                if (!change.pressed) {
                                    if (!moved) latestAction(GameAction.TakeBubble(tool.uid))
                                    else {
                                        val root = origin + position
                                        val bounds = latestBoardRect
                                        if (bounds.contains(root) && bounds.width > 0) {
                                            val col = ((root.x - bounds.left) / (bounds.width / BOARD_COLS)).toInt()
                                            val row = ((root.y - bounds.top) / (bounds.height / BOARD_ROWS)).toInt()
                                            latestAction(GameAction.TakeBubble(tool.uid, row * BOARD_COLS + col))
                                        }
                                    }
                                    break
                                }
                            }
                        } finally { pickedUp = false; latestPreview(null) }
                    }
                }.semantics { contentDescription = "领取${tool.chain}工具"; onClick { onAction(GameAction.TakeBubble(tool.uid)); true } }, contentAlignment = Alignment.Center) {
                    GameImage(tool.asset, null, Modifier.fillMaxSize().alpha(if (pickedUp) 0.2f else 1f))
                }
                Text("×${bubble.size}", fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Black, color = DarkWood, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MergeBoard(
    content: GameContent,
    board: List<Piece?>,
    day: Int,
    selected: Int?,
    generatorCap: Int,
    reducedMotion: Boolean,
    modifier: Modifier,
    demands: Map<String, ItemDemandFeedback>,
    mainChain: String?,
    energy: Int,
    lastInteractionAt: Long,
    generatorTaps: Map<Long, Long>,
    hintsPaused: Boolean,
    motion: BoardMotionState,
    warehouseRect: Rect,
    expandedWarehouseRect: Rect,
    coinsRect: Rect,
    onHoverWarehouse: (Boolean) -> Unit,
    onBounds: (Rect) -> Unit,
    onAccessibleStore: (Int) -> Unit,
    onDragPreview: (DragPreview?) -> Unit,
    onTap: (Int) -> Unit,
    onDrop: (Int, Int?, Offset, Velocity) -> Unit,
) {
    val motionEnabled = !reducedMotion
    val density = LocalDensity.current
    val audio = LocalGameAudio.current
    val scope = rememberCoroutineScope()
    var dragFrom by remember { mutableStateOf<Int?>(null) }
    var rawHoverCell by remember { mutableStateOf<Int?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val currentBoard by rememberUpdatedState(board)
    val currentTap by rememberUpdatedState(onTap)
    val currentDrop by rememberUpdatedState(onDrop)
    val currentStore by rememberUpdatedState(onAccessibleStore)
    val currentPreview by rememberUpdatedState(onDragPreview)
    val latestInteractionAt by rememberUpdatedState(lastInteractionAt)
    val latestGeneratorTaps by rememberUpdatedState(generatorTaps)
    val latestWarehouseRect by rememberUpdatedState(warehouseRect)
    val latestExpandedWarehouseRect by rememberUpdatedState(expandedWarehouseRect)
    val latestHoverWarehouse by rememberUpdatedState(onHoverWarehouse)
    val latestMotionEnabled by rememberUpdatedState(motionEnabled)

    LaunchedEffect(rawHoverCell, dragFrom, motionEnabled) {
        val target = rawHoverCell
        val from = dragFrom
        if (target == null || from == null) {
            motion.settledHoverCell = null
            motion.setHoverTarget(null, scope, motionEnabled)
        } else {
            if (motionEnabled) delay(120)
            motion.settledHoverCell = target
            val dragged = currentBoard.getOrNull(from)
            val hovered = currentBoard.getOrNull(target)
            val canMergeHover = dragged != null && hovered != null && target != from &&
                hovered.kind == dragged.kind && hovered.chain == dragged.chain && hovered.level == dragged.level &&
                dragged.level < (if (dragged.kind == PieceKind.GENERATOR) generatorCap else content.chainById[dragged.chain]?.itemIds?.size ?: dragged.level)
            motion.setHoverTarget(if (canMergeHover) hovered!!.uid else null, scope, motionEnabled)
        }
    }

    val hintClockMs = LocalHintClockMs.current
    val demandedItemIds = remember(demands) { demands.filterValues { !it.satisfied }.keys }
    // Read in the draw phase below, so the frame-clock glow cadence never recomposes the board.
    val hintState = produceState<BoardHint?>(null, board, demandedItemIds, mainChain, generatorCap, energy, hintsPaused, reducedMotion, content) {
        val mergePair = MergeHints.find(content, board, demandedItemIds, mainChain, generatorCap)
        val hasGenerator = board.any { it?.kind == PieceKind.GENERATOR }
        if (mergePair == null && !hasGenerator) { value = null; return@produceState }
        while (true) {
            val time = hintClockMs()
            val next: BoardHint? = if (hintsPaused) {
                null
            } else if (mergePair != null) {
                val idle = (time - latestInteractionAt).coerceAtLeast(0)
                if (idle < GeneratorHints.IDLE_MS) {
                    BoardHint.MergePair(mergePair, active = false, alpha = 0f, cycleIndex = -1L)
                } else if (reducedMotion) {
                    BoardHint.MergePair(mergePair, active = true, alpha = 1f, cycleIndex = 0L)
                } else {
                    val sinceIdle = idle - GeneratorHints.IDLE_MS
                    val cycleIndex = sinceIdle / GeneratorHints.CYCLE_MS
                    val cycle = sinceIdle % GeneratorHints.CYCLE_MS
                    if (cycle < GeneratorHints.ACTIVE_MS) {
                        val alpha = when {
                            cycle < GeneratorHints.FADE_MS -> (0.5 * (1.0 - cos(PI * cycle / GeneratorHints.FADE_MS))).toFloat()
                            cycle > GeneratorHints.ACTIVE_MS - GeneratorHints.FADE_MS ->
                                (0.5 * (1.0 + cos(PI * (cycle - (GeneratorHints.ACTIVE_MS - GeneratorHints.FADE_MS)) / GeneratorHints.FADE_MS))).toFloat()
                            else -> 1f
                        }
                        BoardHint.MergePair(mergePair, active = true, alpha = alpha, cycleIndex = cycleIndex)
                    } else {
                        BoardHint.MergePair(mergePair, active = false, alpha = 0f, cycleIndex = cycleIndex)
                    }
                }
            } else {
                GeneratorHints.at(board, mainChain, energy, time, latestInteractionAt, latestGeneratorTaps, reducedMotion, hintsPaused)
                    ?.let { BoardHint.Generator(it) }
            }
            value = next
            val animating = !reducedMotion && when (next) {
                is BoardHint.Generator -> next.hint.phase != GeneratorHintPhase.NO_ENERGY &&
                    (next.hint.phase == GeneratorHintPhase.BADGE || next.hint.scale != 1f)
                is BoardHint.MergePair -> next.active
                null -> false
            }
            if (animating) {
                withFrameMillis { }
            } else {
                delay(if (hintsPaused) 250 else 100)
            }
        }
    }
    // Cells observe only the hint identity and phase; the per-frame scale/alpha are read while drawing.
    val genHintKey by remember(hintState, hintsPaused) {
        derivedStateOf {
            (hintState.value as? BoardHint.Generator)?.takeIf { !hintsPaused }?.hint?.let { it.uid to it.phase }
        }
    }
    val mergeHintKey by remember(hintState, hintsPaused) {
        derivedStateOf {
            (hintState.value as? BoardHint.MergePair)?.takeIf { !hintsPaused && it.active }?.let { it.pair to it.cycleIndex }
        }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val rim = 10.dp
        val cell = minOf(56.dp, (maxWidth - rim * 2) / BOARD_COLS, (maxHeight - rim * 2) / BOARD_ROWS).coerceAtLeast(1.dp)
        val cellPx = with(density) { cell.toPx() }
        val dragPiece = dragFrom?.let { board.getOrNull(it) }
        val driftDistPx = with(density) { 12.dp.toPx() }
        val boardCenterRoot = remember(origin, cellPx) {
            Offset(origin.x + cellPx * BOARD_COLS / 2f, origin.y + cellPx * BOARD_ROWS / 2f)
        }
        val warehouseDrift = remember(warehouseRect, boardCenterRoot, driftDistPx) {
            val dir = warehouseRect.center - boardCenterRoot
            val len = hypot(dir.x, dir.y).coerceAtLeast(1f)
            Offset(dir.x / len * driftDistPx, dir.y / len * driftDistPx)
        }
        val coinsDrift = remember(coinsRect, boardCenterRoot, driftDistPx) {
            val dir = coinsRect.center - boardCenterRoot
            val len = hypot(dir.x, dir.y).coerceAtLeast(1f)
            Offset(dir.x / len * driftDistPx, dir.y / len * driftDistPx)
        }

        val diffEvents = remember(board, day, cellPx, motionEnabled) {
            motion.syncBoard(board, day, cellPx, warehouseDrift, coinsDrift, motionEnabled)
        }
        LaunchedEffect(board, day, cellPx, motionEnabled) {
            motion.startDiffEvents(diffEvents, board, cellPx, density, scope)
        }

        val hasActiveFx = motion.fxGroups.isNotEmpty() || motion.mergeGhosts.isNotEmpty() || motion.leavingPieces.isNotEmpty()
        LaunchedEffect(hasActiveFx, motionEnabled) {
            if (!hasActiveFx || !motionEnabled) return@LaunchedEffect
            while (motion.fxGroups.isNotEmpty() || motion.mergeGhosts.isNotEmpty() || motion.leavingPieces.isNotEmpty()) {
                withFrameMillis {
                    motion.pruneExpiredFx(SystemClock.uptimeMillis())
                }
            }
        }

        Box(Modifier.size(cell * BOARD_COLS + rim * 2, cell * BOARD_ROWS + rim * 2)
            .clip(RoundedCornerShape(20.dp)).background(BoardBlue).border(2.dp, DarkWood, RoundedCornerShape(20.dp)).testTag("workshop_tray"), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(cell * BOARD_COLS, cell * BOARD_ROWS)
                    .onGloballyPositioned { val bounds = it.boundsInRoot(); origin = bounds.topLeft; onBounds(bounds) }
                    .testTag("board")
                    .pointerInput(cellPx) {
                        fun hit(position: Offset): Int? {
                            if (position.x < 0 || position.y < 0 || position.x >= cellPx * BOARD_COLS || position.y >= cellPx * BOARD_ROWS) return null
                            return (position.y / cellPx).toInt() * BOARD_COLS + (position.x / cellPx).toInt()
                        }
                        val velocityTracker = VelocityTracker()
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val from = hit(down.position) ?: return@awaitEachGesture
                            val start = down.position
                            var dragging = false
                            var lastDragRootPos = Offset.Zero
                            velocityTracker.resetTracking()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)
                            currentBoard.getOrNull(from)?.let {
                                motion.pressedCell = from
                                motion.setPressed(it.uid, density, scope, latestMotionEnabled)
                            }
                            try {
                                while (true) {
                                    val event = if (dragging) {
                                        withTimeoutOrNull(60) { awaitPointerEvent() }
                                    } else {
                                        awaitPointerEvent()
                                    }
                                    if (event == null) {
                                        if (dragging) {
                                            currentBoard.getOrNull(from)?.let {
                                                currentPreview(DragPreview(it, lastDragRootPos, cell, 0f, 0f, isMaxLevel(it, content)))
                                            }
                                        }
                                        continue
                                    }
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (change.isConsumed) break
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    if (!dragging && currentBoard.getOrNull(from) != null && (change.position - start).getDistance() >= 8.dp.toPx()) {
                                        dragging = true
                                        dragFrom = from
                                        audio.play(Sfx.ITEM_PICK)
                                        motion.pressedCell = null
                                        currentBoard.getOrNull(from)?.let { motion.onDragBeginImmediate(it.uid, scope) }
                                    }
                                    if (dragging) {
                                        change.consume()
                                        val rootPos = origin + change.position
                                        lastDragRootPos = rootPos
                                        val toCell = hit(change.position)
                                        rawHoverCell = toCell
                                        val overWh = latestWarehouseRect.width > 0f &&
                                            (latestWarehouseRect.contains(rootPos) || (toCell == null && latestExpandedWarehouseRect.contains(rootPos)))
                                        latestHoverWarehouse(overWh)
                                        val vel = velocityTracker.calculateVelocity()
                                        currentBoard.getOrNull(from)?.let {
                                            currentPreview(DragPreview(it, rootPos, cell, vel.x, vel.y, isMaxLevel(it, content)))
                                        }
                                    }
                                    if (!change.pressed) {
                                        motion.pressedCell = null
                                        motion.setPressed(null, density, scope, latestMotionEnabled)
                                        rawHoverCell = null
                                        latestHoverWarehouse(false)
                                        if (dragging) {
                                            val releaseVel = if (latestMotionEnabled) velocityTracker.calculateVelocity() else Velocity.Zero
                                            currentDrop(from, hit(change.position), origin + change.position, releaseVel)
                                        } else {
                                            currentTap(from)
                                        }
                                        break
                                    }
                                }
                            } finally {
                                dragFrom = null
                                rawHoverCell = null
                                motion.pressedCell = null
                                motion.setPressed(null, density, scope, latestMotionEnabled)
                                latestHoverWarehouse(false)
                                currentPreview(null)
                            }
                        }
                    },
            ) {
                val canMerge = dragPiece?.let {
                    val maxLevel = if (it.kind == PieceKind.GENERATOR) generatorCap else content.chainById[it.chain]?.itemIds?.size ?: it.level
                    it.level < maxLevel
                } == true

                // Layer 1: CellLayer (clipped cells, semantics, testTag "cell_i")
                board.forEachIndexed { index, piece ->
                    val same = canMerge && piece != null && piece.kind == dragPiece.kind && piece.chain == dragPiece.chain && piece.level == dragPiece.level && index != dragFrom
                    val demand = piece?.takeIf { it.kind == PieceKind.ITEM }?.let { demands[it.itemId] }
                    val greenAlpha by animateFloatAsState(
                        targetValue = if (same) 1f else 0f,
                        animationSpec = if (motionEnabled) Motion.glide(Motion.QUICK) else tween(0),
                        label = "mergeGreen",
                    )

                    val isMergeHintCell = mergeHintKey?.let { (pair, _) -> index == pair.first || index == pair.second } == true
                    Box(
                        Modifier.offset(x = cell * (index % BOARD_COLS), y = cell * (index / BOARD_COLS)).size(cell).padding(1.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .drawBehind {
                                val isHoveredRaw = dragFrom != null && rawHoverCell == index && index != dragFrom
                                val isHoveredSettled = dragFrom != null && motion.settledHoverCell == index && index != dragFrom
                                val isInvalidHover = isHoveredRaw && piece != null && !same
                                val isMergeHover = isHoveredSettled && same
                                val isEmptyHover = isHoveredRaw && piece == null
                                val bgColor = when {
                                    index == selected -> Color(0xFFFFF0BD)
                                    isInvalidHover -> ErrorInk.copy(alpha = 0.30f)
                                    isMergeHover -> SelectionYellow.copy(alpha = 0.25f)
                                    piece?.kind == PieceKind.GENERATOR -> Color(0xFFF3EED2)
                                    else -> BoardCell
                                }
                                val corner = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                                drawRoundRect(color = bgColor, cornerRadius = corner)
                                val borderWidthDp = when {
                                    index == selected -> 2.dp
                                    isMergeHover || isEmptyHover -> 3.dp
                                    greenAlpha > 0.01f -> 2.dp
                                    else -> 0.dp
                                }
                                if (borderWidthDp > 0.dp) {
                                    val bw = borderWidthDp.toPx()
                                    val borderColor = when {
                                        index == selected || isMergeHover || isEmptyHover -> SelectionYellow
                                        else -> Leaf.copy(alpha = greenAlpha)
                                    }
                                    drawRoundRect(
                                        color = borderColor,
                                        topLeft = Offset(bw / 2f, bw / 2f),
                                        size = Size(size.width - bw, size.height - bw),
                                        cornerRadius = corner,
                                        style = Stroke(width = bw),
                                    )
                                }
                            }
                            .testTag("cell_$index")
                            .semantics {
                                contentDescription = piece?.let { "${pieceName(it, content)} ${it.level}级 第${index + 1}格" } ?: "空格 ${index + 1}"
                                val baseState = when {
                                    piece?.kind == PieceKind.GENERATOR -> if (energy <= 0) "发射器，体力不足，暂不能产出" else "发射器，点击消耗 1 点体力"
                                    demand != null -> "${if (demand.satisfied) "需求已满足" else "需求仍欠缺"}，订单 ${demand.orderId}，${demand.available}/${demand.required}"
                                    else -> "没有当前订单需求"
                                }
                                stateDescription = if (piece != null && isMaxLevel(piece, content)) "$baseState，已是最高级" else baseState
                                if (piece != null) customActions = listOf(CustomAccessibilityAction("存入仓库") { currentStore(index); true })
                                onClick { onTap(index); true }
                            },
                    ) {
                        if (isMergeHintCell) {
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .graphicsLayer {
                                        alpha = (hintState.value as? BoardHint.MergePair)?.alpha ?: 0f
                                    }
                                    .border(2.dp, SelectionYellow, RoundedCornerShape(10.dp))
                                    .testTag("merge_hint_$index"),
                            )
                        }
                    }
                }

                // Layer 2: PieceLayer (unclipped, keyed by piece.uid, zero node semantics on piece wrappers)
                motion.mergeGhosts.forEach { ghost ->
                    key("ghost_${ghost.id}") {
                        val col = ghost.targetCell % BOARD_COLS
                        val row = ghost.targetCell / BOARD_COLS
                        GameImage(
                            ghost.asset,
                            null,
                            Modifier
                                .offset {
                                    val t = ((motion.fxFrameTimeMs - ghost.startTimeMs).toFloat() / MERGE_DELAY_MS).coerceIn(0f, 1f)
                                    val eased = Motion.glideEase(t)
                                    val ox = if (ghost.isTarget) 0f else ghost.startOffset.x * (1f - eased)
                                    val oy = if (ghost.isTarget) 0f else ghost.startOffset.y * (1f - eased)
                                    IntOffset((col * cellPx + ox).roundToInt(), (row * cellPx + oy).roundToInt())
                                }
                                .size(cell)
                                .padding(1.dp)
                                .padding(if (ghost.isItem) 2.dp else 0.dp)
                                .graphicsLayer {
                                    val t = ((motion.fxFrameTimeMs - ghost.startTimeMs).toFloat() / MERGE_DELAY_MS).coerceIn(0f, 1f)
                                    val (sx, sy) = mergeGhostScale(t, ghost.isTarget)
                                    scaleX = sx
                                    scaleY = sy
                                    transformOrigin = TransformOrigin(0.5f, 0.9f)
                                }
                                .clearAndSetSemantics { },
                        )
                    }
                }

                motion.leavingPieces.forEach { leave ->
                    key("leave_${leave.id}") {
                        val col = leave.cell % BOARD_COLS
                        val row = leave.cell / BOARD_COLS
                        GameImage(
                            leave.asset,
                            null,
                            Modifier
                                .offset {
                                    val t = ((motion.fxFrameTimeMs - leave.startTimeMs).toFloat() / LEAVE_DURATION_MS).coerceIn(0f, 1f)
                                    val eased = Motion.glideEase(t)
                                    IntOffset((col * cellPx + leave.driftPx.x * eased).roundToInt(), (row * cellPx + leave.driftPx.y * eased).roundToInt())
                                }
                                .size(cell)
                                .padding(1.dp)
                                .padding(if (leave.isItem) 2.dp else 0.dp)
                                .graphicsLayer {
                                    val t = ((motion.fxFrameTimeMs - leave.startTimeMs).toFloat() / LEAVE_DURATION_MS).coerceIn(0f, 1f)
                                    val eased = Motion.glideEase(t)
                                    val s = 1f - 0.4f * eased
                                    scaleX = s
                                    scaleY = s
                                    alpha = (1f - eased).coerceIn(0f, 1f)
                                }
                                .clearAndSetSemantics { },
                        )
                    }
                }

                board.forEachIndexed { index, piece ->
                    if (piece != null) {
                        key(piece.uid) {
                            val ps = motion.stateFor(piece.uid)
                            val same = canMerge && piece.kind == dragPiece.kind && piece.chain == dragPiece.chain && piece.level == dragPiece.level && index != dragFrom
                            val demand = piece.takeIf { it.kind == PieceKind.ITEM }?.let { demands[it.itemId] }
                            val isDraggedSource = dragFrom == index

                            LaunchedEffect(isDraggedSource, motionEnabled) {
                                val target = if (isDraggedSource) 0.2f else 1f
                                if (motionEnabled) ps.dragOrigAlpha.animateTo(target, Motion.glide(Motion.QUICK))
                                else ps.dragOrigAlpha.snapTo(target)
                            }
                            val mergeCueScale by animateFloatAsState(
                                targetValue = if (same && motionEnabled) MERGE_CUE_SCALE else 1f,
                                animationSpec = if (motionEnabled) Motion.glide(Motion.QUICK) else tween(0),
                                label = "mergeCueScale",
                            )

                            val isMergeHintPiece = mergeHintKey?.let { (pair, _) -> index == pair.first || index == pair.second } == true
                            val mergeWobbleCycle = if (isMergeHintPiece) mergeHintKey?.second else null
                            val wobbleAngle = remember { Animatable(0f) }
                            LaunchedEffect(mergeWobbleCycle, motionEnabled) {
                                if (!motionEnabled || mergeWobbleCycle == null) {
                                    wobbleAngle.snapTo(0f)
                                } else {
                                    wobbleAngle.animateTo(4f, Motion.settle(Motion.QUICK))
                                    wobbleAngle.animateTo(-4f, Motion.jellyX(Motion.PANEL))
                                    wobbleAngle.animateTo(0f, Motion.jellyX(Motion.PANEL))
                                }
                            }

                            Box(
                                Modifier
                                    .offset {
                                        IntOffset(
                                            ((index % BOARD_COLS) * cellPx).roundToInt(),
                                            ((index / BOARD_COLS) * cellPx).roundToInt(),
                                        )
                                    }
                                    .size(cell)
                                    .padding(1.dp)
                                    .graphicsLayer {
                                        val ox = (if (ps.hasSyncMove) ps.syncOffsetX else ps.offsetX.value) + ps.neighborOffsetX.value + ps.shakeX.value
                                        val oy = (if (ps.hasSyncMove) ps.syncOffsetY else ps.offsetY.value) + ps.neighborOffsetY.value + ps.pressLiftY.value
                                        val cue = (hintState.value as? BoardHint.Generator)?.hint?.takeIf { !hintsPaused && it.uid == piece.uid }?.scale ?: 1f
                                        val syBase = if (ps.useSyncScaleY) ps.syncScaleY else ps.jelly.y.value
                                        val mult = ps.pressScale.value * ps.hoverScale.value * ps.neighborScale.value * cue * mergeCueScale
                                        translationX = ox
                                        translationY = oy
                                        scaleX = ps.jelly.x.value * mult
                                        scaleY = syBase * mult
                                        rotationZ = wobbleAngle.value
                                        alpha = (if (ps.forceVisible) 1f else ps.alpha.value) * ps.dragOrigAlpha.value
                                        transformOrigin = TransformOrigin(0.5f, 0.9f)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                GameImage(piece.asset, null, Modifier.fillMaxSize().padding(if (piece.kind == PieceKind.ITEM) 2.dp else 0.dp))
                                if (piece.kind == PieceKind.GENERATOR) {
                                    val badgePhase = genHintKey?.takeIf { it.first == piece.uid }?.second
                                    if (badgePhase != null && badgePhase != GeneratorHintPhase.WAITING && dragFrom != index) {
                                        val noEnergy = badgePhase == GeneratorHintPhase.NO_ENERGY
                                        GeneratorEnergyBadge(
                                            noEnergy,
                                            Modifier.align(Alignment.Center)
                                                .size(cell * if (noEnergy) 0.46f else 0.64f)
                                                .graphicsLayer {
                                                    val active = (hintState.value as? BoardHint.Generator)?.hint?.takeIf { !hintsPaused && it.uid == piece.uid }
                                                    val cue = active?.scale ?: 1f
                                                    val badgeScale = if (noEnergy) 1f else (0.9f + 0.1f * (active?.badgeAlpha ?: 0f)) * cue
                                                    scaleX = badgeScale
                                                    scaleY = badgeScale
                                                    alpha = active?.badgeAlpha ?: 0f
                                                },
                                        )
                                    }
                                }
                                val maxLevel = isMaxLevel(piece, content)
                                if (demand != null) {
                                    // A pending need is a plain dot; only a satisfied one becomes a check mark.
                                    val demandAlign = if (maxLevel) Alignment.BottomStart else Alignment.BottomEnd
                                    Box(Modifier.align(demandAlign).padding(1.dp).size(11.dp).background(CardPaper, CircleShape).testTag("demand_badge_$index"), contentAlignment = Alignment.Center) {
                                        if (demand.satisfied) Icon(Icons.Outlined.CheckCircle, null, Modifier.size(11.dp), tint = Leaf)
                                        else Box(Modifier.size(8.dp).background(DemandPendingInk, CircleShape))
                                    }
                                }
                                if (maxLevel) {
                                    MaxLevelCrown(Modifier.align(Alignment.BottomEnd).padding(1.dp).testTag("max_crown_$index"), 13.dp)
                                }
                            }
                        }
                    }
                }

                // Layer 3: FxLayer (single Canvas, zero semantics, zero pointer input)
                Canvas(Modifier.matchParentSize()) {
                    val nowMs = motion.fxFrameTimeMs
                    for (group in motion.fxGroups) {
                        drawMergeFx(group, nowMs)
                    }
                }
            }
        }
    }
}

private data class SellUndoRecord(val index: Int, val chain: String, val level: Int, val price: Int, val name: String)

private sealed interface BoardHint {
    data class Generator(val hint: GeneratorHint) : BoardHint
    data class MergePair(val pair: MergePairHint, val active: Boolean, val alpha: Float, val cycleIndex: Long) : BoardHint
}

private data class DragPreview(
    val piece: Piece,
    val position: Offset,
    val size: Dp,
    val velocityX: Float = 0f,
    val velocityY: Float = 0f,
    val maxLevel: Boolean = false,
)

/**
 * Day-one guidance is derived from the current state, so nothing new is persisted. The order of the
 * checks is the order the player has to act in: claim a tool, press the workbench, merge two pieces.
 */
private data class TutorialGuide(val cells: List<Int>, val highlightBubble: Boolean, val text: String)

private fun tutorialGuide(state: GameState): TutorialGuide? {
    val generatorIndex = state.board.indexOfFirst { it?.kind == PieceKind.GENERATOR }
    val hasItem = state.board.any { it?.kind == PieceKind.ITEM }
    return when {
        state.bubble.isNotEmpty() -> TutorialGuide(emptyList(), true, "点一下，领取工具")
        generatorIndex >= 0 && !hasItem -> TutorialGuide(listOf(generatorIndex), false, "点工具台，产出材料")
        else -> firstMergePair(state.board)?.let { (first, second) -> TutorialGuide(listOf(first, second), false, "把一样的拖到一起，合成升级") }
    }
}

private fun firstMergePair(board: List<Piece?>): Pair<Int, Int>? {
    val levelOne = board.mapIndexedNotNull { index, piece ->
        piece?.takeIf { it.kind == PieceKind.ITEM && it.level == 1 }?.let { index to it.chain }
    }
    for (chain in levelOne.map { it.second }.distinct()) {
        val indices = levelOne.filter { it.second == chain }.map { it.first }
        if (indices.size >= 2) return indices[0] to indices[1]
    }
    return null
}

/** Purely decorative layer: no pointer input, so the player can tap and drag straight through it. */
@Composable
private fun TutorialOverlay(guide: TutorialGuide, boardRect: Rect, bubbleRect: Rect, origin: Offset, reducedMotion: Boolean) {
    if (boardRect.width <= 0f && bubbleRect.width <= 0f) return
    val motionEnabled = LocalMotionEnabled.current && !reducedMotion
    BoxWithConstraints(Modifier.fillMaxSize().testTag("tutorial_overlay")) {
        val density = LocalDensity.current
        val drawn = remember(guide, motionEnabled) { Animatable(if (motionEnabled) 0f else 1f) }
        LaunchedEffect(guide, motionEnabled) {
            if (!motionEnabled) {
                drawn.snapTo(1f)
            } else {
                drawn.snapTo(0f)
                val startMs = withFrameMillis { it }
                while (true) {
                    val raw = ((withFrameMillis { it } - startMs).toFloat() / Motion.PANEL).coerceIn(0f, 1f)
                    drawn.snapTo(Motion.smoothstep(raw))
                    if (raw >= 1f) break
                }
            }
        }
        val breathScale = if (motionEnabled) {
            rememberInfiniteTransition(label = "tutorialBreath").animateFloat(
                initialValue = 1f,
                targetValue = 1.05f,
                animationSpec = infiniteRepeatable(tween(760), RepeatMode.Reverse),
                label = "tutorialScale",
            ).value
        } else 1f
        val cell = if (boardRect.width > 0f) boardRect.width / BOARD_COLS else 0f
        val highlights = buildList {
            if (guide.highlightBubble && bubbleRect.width > 0f) {
                add(Rect(bubbleRect.left - origin.x, bubbleRect.top - origin.y, bubbleRect.right - origin.x, bubbleRect.bottom - origin.y))
            }
            if (cell > 0f) guide.cells.forEach { index ->
                val left = boardRect.left - origin.x + cell * (index % BOARD_COLS)
                val top = boardRect.top - origin.y + cell * (index / BOARD_COLS)
                add(Rect(left, top, left + cell, top + cell))
            }
        }
        highlights.forEachIndexed { idx, target ->
            val seed = idx * 131L + (guide.cells.getOrNull(idx) ?: 0) * 17L + 7L
            Canvas(
                Modifier.offset { IntOffset(target.left.roundToInt(), target.top.roundToInt()) }
                    .size(with(density) { target.width.toDp() }, with(density) { target.height.toDp() })
                    .graphicsLayer {
                        val pulse = if (drawn.value >= 1f) breathScale else 1f
                        scaleX = pulse
                        scaleY = pulse
                    },
            ) {
                val loop = buildInkRingPath(size.width, size.height, 2.dp.toPx(), seed)
                val pm = PathMeasure().apply { setPath(loop, false) }
                val partial = Path()
                pm.getSegment(0f, pm.length * drawn.value.coerceIn(0f, 1f), partial, true)
                drawPath(
                    path = partial,
                    color = SelectionYellow,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
        val anchor = highlights.firstOrNull() ?: return@BoxWithConstraints
        val gap = with(density) { 6.dp.toPx() }
        val tipWidth = with(density) { 200.dp.toPx() }
        val tipHeight = with(density) { 40.dp.toPx() }
        val screenWidth = with(density) { maxWidth.toPx() }
        val screenHeight = with(density) { maxHeight.toPx() }
        val x: Float
        val y: Float
        if (guide.highlightBubble) {
            // Under the tool bubble, over the board where the tool will land: beside it would cover the first order.
            x = anchor.left.coerceIn(gap, (screenWidth - tipWidth - gap).coerceAtLeast(gap))
            y = anchor.bottom + gap
        } else {
            x = anchor.left.coerceIn(gap, (screenWidth - tipWidth - gap).coerceAtLeast(gap))
            y = if (anchor.bottom + gap + tipHeight <= screenHeight - gap) anchor.bottom + gap
            else (anchor.top - tipHeight - gap).coerceAtLeast(gap)
        }
        GamePanel(Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.widthIn(max = 200.dp).testTag("tutorial_tip"), radius = 12.dp) {
            Text(guide.text, Modifier.padding(horizontal = 10.dp, vertical = 6.dp), fontSize = 12.sp, lineHeight = 16.sp,
                fontWeight = FontWeight.Bold, color = Ink, maxLines = 2)
        }
    }
}

internal fun dragDeform(vxDp: Float, vyDp: Float): Triple<Float, Float, Float> {
    val tilt = (vxDp * 0.02f).coerceIn(-10f, 10f)
    val speed = kotlin.math.hypot(vxDp, vyDp)
    val e = (speed / 3000f).coerceIn(0f, 1f) * 0.12f
    val (sx, sy) = if (kotlin.math.abs(vxDp) >= kotlin.math.abs(vyDp)) {
        (1f + e) to (1f / (1f + e))
    } else {
        (1f / (1f + e)) to (1f + e)
    }
    return Triple(tilt, sx, sy)
}

private data class DragPreviewMeta(
    val uid: Long,
    val asset: String,
    val size: Dp,
    val maxLevel: Boolean,
)

@Composable
private fun DragPreviewOverlay(preview: State<DragPreview?>, screenOrigin: Offset) {
    val meta by remember(preview) {
        derivedStateOf {
            preview.value?.let { DragPreviewMeta(it.piece.uid, it.piece.asset, it.size, it.maxLevel) }
        }
    }
    val dragMeta = meta ?: return
    val motionEnabled = LocalMotionEnabled.current
    val density = LocalDensity.current
    val halfSize = with(density) { dragMeta.size.toPx() / 2 }
    val scale = remember(dragMeta.uid) { Animatable(if (motionEnabled) 1f else 1.15f) }
    val tilt = remember(dragMeta.uid) { Animatable(0f) }
    val stretchX = remember(dragMeta.uid) { Animatable(1f) }
    val stretchY = remember(dragMeta.uid) { Animatable(1f) }
    LaunchedEffect(dragMeta.uid, motionEnabled) {
        if (motionEnabled) scale.animateTo(1.15f, Motion.jellyX(Motion.PANEL))
        else scale.snapTo(1.15f)
    }
    LaunchedEffect(dragMeta.uid, motionEnabled) {
        if (!motionEnabled) {
            tilt.snapTo(0f)
            stretchX.snapTo(1f)
            stretchY.snapTo(1f)
            return@LaunchedEffect
        }
        snapshotFlow { preview.value?.let { it.velocityX to it.velocityY } }
            .collect { vel ->
                if (vel == null) return@collect
                val vxDp = with(density) { vel.first.toDp().value }
                val vyDp = with(density) { vel.second.toDp().value }
                val (targetTilt, targetSx, targetSy) = dragDeform(vxDp, vyDp)
                launch { tilt.animateTo(targetTilt, Motion.settle(Motion.NORMAL)) }
                launch { stretchX.animateTo(targetSx, Motion.jellyX(Motion.PANEL)) }
                launch { stretchY.animateTo(targetSy, Motion.jellyY(Motion.PANEL)) }
            }
    }
    Box(
        Modifier.offset {
            val pos = preview.value?.position ?: return@offset IntOffset.Zero
            IntOffset((pos.x - screenOrigin.x - halfSize).roundToInt(), (pos.y - screenOrigin.y - halfSize).roundToInt())
        }
            .size(dragMeta.size)
            .graphicsLayer {
                scaleX = scale.value * stretchX.value
                scaleY = scale.value * stretchY.value
                rotationZ = tilt.value
            },
    ) {
        GameImage(dragMeta.asset, null, Modifier.fillMaxSize())
        if (dragMeta.maxLevel) {
            MaxLevelCrown(Modifier.align(Alignment.BottomEnd).padding(1.dp), 13.dp)
        }
    }
}

private fun buildInkRingPath(width: Float, height: Float, padPx: Float, seed: Long): Path {
    var s = seed xor 0x5DEECE66DL
    fun nextSigned(): Float {
        s = s * 6364136223846793005L + 1442695040888963407L
        return (((s ushr 40) and 0xFFFFFFL).toFloat() / 0x1000000L.toFloat()) * 2f - 1f
    }
    val n = 20
    val cx = width / 2f
    val cy = height / 2f
    val rx = width / 2f + padPx
    val ry = height / 2f + padPx
    val wobble = padPx * 0.9f
    val pts = Array(n) { i ->
        val angle = (2f * PI.toFloat() * i) / n
        val rJitter = wobble * nextSigned()
        Offset(cx + (rx + rJitter) * cos(angle), cy + (ry + rJitter) * sin(angle))
    }
    return Path().apply {
        val startMid = Offset((pts[n - 1].x + pts[0].x) / 2f, (pts[n - 1].y + pts[0].y) / 2f)
        moveTo(startMid.x, startMid.y)
        for (i in 0 until n) {
            val curr = pts[i]
            val next = pts[(i + 1) % n]
            val mid = Offset((curr.x + next.x) / 2f, (curr.y + next.y) / 2f)
            quadraticTo(curr.x, curr.y, mid.x, mid.y)
        }
        close()
    }
}

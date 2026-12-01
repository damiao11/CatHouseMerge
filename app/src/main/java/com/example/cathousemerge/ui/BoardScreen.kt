package com.example.cathousemerge.ui

import android.os.SystemClock
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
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
import com.example.cathousemerge.R
import com.example.cathousemerge.game.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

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
    var boardRect by remember { mutableStateOf(Rect.Zero) }
    var screenOrigin by remember { mutableStateOf(Offset.Zero) }
    val dragPreview = remember { mutableStateOf<DragPreview?>(null) }
    val demands = remember(state.board, state.delivered, state.day, content) { engine.itemDemandFeedback(state) }
    var lastInteractionAt by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    var generatorTaps by remember { mutableStateOf(emptyMap<Long, Long>()) }
    var touching by remember { mutableStateOf(false) }
    val activeOrders = remember(content, state.day, state.delivered) {
        content.ordersForDay(state.day).filter { it.id !in state.delivered }
    }
    val ordersCollapsed = activeOrders.isEmpty() && state.bubble.isEmpty()
    // A newly reopened strip must not inherit a disposed list's scroll/layout state.
    val ordersScroll = key(ordersCollapsed) { rememberLazyListState() }
    val hintsPaused = touching || ordersScroll.isScrollInProgress
    LaunchedEffect(ordersScroll.isScrollInProgress) {
        lastInteractionAt = SystemClock.uptimeMillis()
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showInfo by remember { mutableStateOf(false) }
    var newToolRect by remember { mutableStateOf(Rect.Zero) }
    var sellConfirm by remember(state.day) { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    LaunchedEffect(state.board, state.tutorialDone) {
        if (!state.tutorialDone && state.board.any { it?.kind == PieceKind.ITEM && it.level > 1 }) onAction(GameAction.TutorialComplete)
    }
    val piece = selected?.let { state.board.getOrNull(it) }
    val countdown = ((ENERGY_INTERVAL_MS - (now - state.energyAt).coerceAtLeast(0) % ENERGY_INTERVAL_MS) / 1000).toInt()
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { screenOrigin = it.boundsInRoot().topLeft }
        .pointerInput(Unit) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val pressed = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                        if (touching != pressed) {
                            touching = pressed
                            lastInteractionAt = SystemClock.uptimeMillis()
                        }
                    }
                }
            } finally {
                touching = false
                lastInteractionAt = SystemClock.uptimeMillis()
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
                BoardEnergy(state.energy, countdown, Modifier.weight(1.15f))
                BoardCoins(state.coins, Modifier.weight(1f))
                GameSquareButton(Icons.Outlined.Pets, "猫图鉴", Modifier.width(40.dp).fillMaxHeight().testTag("almanac_open")) { onNavigate("almanac") }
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
                        LazyRow(Modifier.fillMaxSize().testTag("orders"), state = ordersScroll, contentPadding = PaddingValues(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                            if (state.bubble.isNotEmpty()) item(key = "tools") { NewToolCard(state.bubble, boardRect, { newToolRect = it }, onAction) { dragPreview.value = it } }
                            if (engine.canAdvance(state)) item(key = "advance") {
                                val summaryInteraction = remember { MutableInteractionSource() }
                                GamePanel(Modifier.width(156.dp).height(104.dp).testTag("summary_open").clickable(interactionSource = summaryInteraction, indication = null) { onNavigate("summary") }, color = DemandSatisfied, interactionSource = summaryInteraction) {
                                    Column(Modifier.align(Alignment.Center).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(24.dp), tint = Leaf)
                                        Text(if (state.day == 24) "看看新家" else "结束这一天", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Leaf)
                                        Text("工具可以稍后再领", fontSize = 10.sp, color = Muted)
                                    }
                                }
                            }
                            items(activeOrders, key = OrderDef::id) { order ->
                                OrderCard(content, state, order, engine.orderProgress(state, order), engine.isOrderReady(state, order), cardW) { onAction(GameAction.Deliver(order.id)) }
                            }
                        }
                        // The hint sits in the vertical middle so it never covers the deliver button or the reward.
                        if (canScrollForward) {
                            val hintInteraction = remember { MutableInteractionSource() }
                            GamePanel(Modifier.align(Alignment.CenterEnd).size(28.dp).testTag("orders_scroll_hint")
                                .clickable(interactionSource = hintInteraction, indication = null) { scope.launch { ordersScroll.animateScrollToItem((ordersScroll.firstVisibleItemIndex + 1).coerceAtMost(lastIndex)) } }, radius = 14.dp, interactionSource = hintInteraction) {
                                Icon(Icons.Outlined.ChevronRight, "更多订单", Modifier.align(Alignment.Center).size(18.dp), tint = DarkWood)
                            }
                        }
                    }
                }
            }
            MergeBoard(content, state.board, selected, engine.generatorCap(state.day), !motionEnabled,
                Modifier.weight(1f).fillMaxWidth(), demands, GeneratorHints.mainChain(content, state.day), state.energy, lastInteractionAt, generatorTaps, hintsPaused,
                onBounds = { boardRect = it }, onDragPreview = { dragPreview.value = it },
                onAccessibleStore = { index -> onAction(GameAction.Store(index)); if (state.day >= 4 && state.warehouse.size < state.warehouseCapacity) selected = null },
                onTap = { index ->
                    selected = if (selected == index && state.board[index]?.kind == PieceKind.ITEM) null else index
                    lastInteractionAt = SystemClock.uptimeMillis()
                    state.board[index]?.takeIf { it.kind == PieceKind.GENERATOR }?.let { generator -> generatorTaps = generatorTaps + (generator.uid to lastInteractionAt); onAction(GameAction.Spawn(index)) }
                }, onDrop = { from, to, rootPosition ->
                    if (warehouseRect.contains(rootPosition)) {
                        onAction(GameAction.Store(from))
                        selected = if (state.day >= 4 && state.warehouse.size < state.warehouseCapacity) null else from
                    } else if (to != null && from != to) {
                        onAction(GameAction.Move(from, to))
                        // Keep the frame on the source when the engine is going to reject the drop.
                        selected = if (engine.canMove(state, from, to)) to else from
                    }
                })
            Row(Modifier.fillMaxWidth().height(footerHeight).testTag("board_footer"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val canBuild = !state.completed && state.day !in state.builtDays && state.coins >= content.day(state.day).build.cost
                FooterEntrance(Icons.Outlined.Home, "修缮", Modifier.width(48.dp).fillMaxHeight().testTag("build_open"),
                    badge = canBuild, reducedMotion = !motionEnabled, stateDescription = if (canBuild) "可以修缮" else null) { onNavigate(if (state.completed) "summary" else "build") }
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().testTag("board_action_slot")) {
                    // Selling unlocks on day 2; only then does the column reserve its 54dp.
                    val sellVisible = state.day >= 2 && piece?.kind == PieceKind.ITEM
                    val infoTitleWidth = (maxWidth - if (sellVisible) 54.dp else 0.dp).coerceAtLeast(0.dp)
                    GamePanel(Modifier.fillMaxSize().testTag("item_info")) {
                        if (piece != null) Text(itemDescription(piece, content), Modifier.fillMaxSize().padding(start = 9.dp, end = if (sellVisible) 55.dp else 9.dp, top = 33.dp, bottom = 7.dp),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 20.sp), color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (piece != null) {
                        val headingText = "${pieceName(piece, content)} ${piece.level}级"
                        val headingEm = headingText.fold(0f) { sum, ch -> sum + when { ch.isWhitespace() -> .35f; ch.code < 128 -> .62f; else -> 1f } }
                        val headingSize = minOf(13f, (infoTitleWidth.value - 38f) / (headingEm * fontScale)).coerceAtLeast(9f)
                        Row(Modifier.align(Alignment.TopStart).widthIn(max = infoTitleWidth).testTag("item_info_heading")
                            .background(DarkWood, RoundedCornerShape(topStart = 12.dp, bottomEnd = 8.dp)).padding(start = 2.dp, top = 2.dp, end = 2.dp, bottom = 3.dp)
                            .background(Wood, RoundedCornerShape(topStart = 10.dp, bottomEnd = 6.dp)).padding(start = 6.dp, end = 3.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(headingText, Modifier.weight(1f, fill = false), fontSize = headingSize.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Outlined.Info, "物品说明", Modifier.padding(start = 3.dp).size(20.dp).background(Color(0xFF66BADD), RoundedCornerShape(4.dp)).clickable { showInfo = true }, tint = CardPaper)
                        }
                        if (sellVisible && piece != null) {
                            val price = (content.itemById[piece.itemId]?.value?.div(2) ?: 1).coerceAtLeast(1)
                            val sellInteraction = remember { MutableInteractionSource() }
                            Column(Modifier.align(Alignment.CenterEnd).padding(end = 5.dp).width(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("出售", Modifier.testTag("sell_label"), fontSize = 10.sp, lineHeight = 14.sp, color = Muted, fontWeight = FontWeight.Bold)
                                Box(Modifier.size(48.dp).testTag("sell_selected").clickable(interactionSource = sellInteraction, indication = null) {
                                    // Order materials ask once before they leave the board; everything else sells straight away.
                                    if (piece.itemId in demands) sellConfirm = true
                                    else { selected?.let { onAction(GameAction.Sell(it)) }; selected = null }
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
                FooterEntrance(Icons.Outlined.Inventory2, "仓库", Modifier.width(48.dp).fillMaxHeight().testTag("warehouse_open").onGloballyPositioned { warehouseRect = it.boundsInRoot() },
                    subtitle = if (state.day < 4) "第4天开放" else "${state.warehouse.size}/${state.warehouseCapacity}", locked = state.day < 4) { onNavigate("warehouse") }
            }
        }
        if (!state.tutorialDone && state.day == 1) {
            tutorialGuide(state)?.let { guide -> TutorialOverlay(guide, boardRect, newToolRect, screenOrigin, !motionEnabled) }
        }
        DragPreviewOverlay(dragPreview, screenOrigin)
        if (sellConfirm && piece?.kind == PieceKind.ITEM) {
            val price = (content.itemById[piece.itemId]?.value?.div(2) ?: 1).coerceAtLeast(1)
            GameDialog(
                onDismissRequest = { sellConfirm = false },
                title = "正被订单需要",
                content = { Text("${pieceName(piece, content)} ${piece.level}级正被订单需要，确定卖出吗？", style = MaterialTheme.typography.bodyMedium, color = Ink) },
                confirm = {
                    GamePrimaryButton("卖出 · ${price}金币", {
                        selected?.let { onAction(GameAction.Sell(it)) }
                        selected = null
                        sellConfirm = false
                    }, Modifier.fillMaxWidth().testTag("confirm_sell"))
                },
                dismiss = { GameSecondaryButton("留着", { sellConfirm = false }, Modifier.fillMaxWidth()) },
            )
        }
        if (showInfo && piece != null) GameDialog(
            onDismissRequest = { showInfo = false },
            title = "${pieceName(piece, content)} ${piece.level}级",
            content = {
                Text(itemDescription(piece, content), style = MaterialTheme.typography.bodyMedium, color = Ink)
                Text("同种同级物品可合成。仓库开放后，将物品拖到右下角仓库入口存放；订单只认棋盘上的物品。",
                    style = MaterialTheme.typography.bodySmall, color = Muted)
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
                // A 10dp reminder dot in the corner; the pulse is skipped when motion is reduced.
                val pulse = if (reducedMotion || !motionEnabled) null else rememberInfiniteTransition(label = "buildBadge")
                    .animateFloat(0.82f, 1.15f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "buildBadgePulse")
                Box(Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 3.dp).size(10.dp).graphicsLayer {
                    val scale = pulse?.value ?: 1f
                    scaleX = scale
                    scaleY = scale
                }.background(SelectionYellow, CircleShape).border(1.dp, DarkWood, CircleShape).testTag("build_badge"))
            }
        }
    }
}

@Composable
private fun BoardEnergy(energy: Int, countdown: Int, modifier: Modifier) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        GamePanel(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { expanded = true }.semantics { contentDescription = "体力 $energy，下一点恢复倒计时 $countdown 秒" }, radius = 24.dp) {
            Row(Modifier.fillMaxWidth().padding(start = 3.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(23.dp).background(Color(0xFFEAF4FA), CircleShape).border(1.dp, DarkWood, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Bolt, null, Modifier.size(18.dp), tint = Color(0xFF2F7BAE)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(energy.toString(), fontSize = minOf(16f, 20f / LocalDensity.current.fontScale).sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(if (energy >= MAX_ENERGY) "已满" else "%02d:%02d".format(countdown / 60, countdown % 60), fontSize = 9.sp, lineHeight = 11.sp, color = Muted, maxLines = 1)
                }
            }
        }
        DropdownMenu(expanded, { expanded = false }) { Text("体力 $energy / $MAX_ENERGY", Modifier.padding(16.dp)); Text("每2分钟恢复1点", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun BoardCoins(coins: Int, modifier: Modifier) {
    GamePanel(modifier.heightIn(min = 44.dp).semantics { contentDescription = "金币 $coins" }, radius = 24.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            GameCoinIcon(size = 20.dp)
            BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val font = minOf(18f, maxWidth.value / (coins.toString().length.coerceAtLeast(1) * .62f * LocalDensity.current.fontScale)).coerceAtLeast(8f)
                Text(coins.toString(), fontSize = font.sp, lineHeight = (font + 3).sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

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
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                // Canceled gestures arrive consumed and must never become a tap or drop.
                                if (change.isConsumed) break
                                val position = change.position
                                if ((position - start).getDistance() > 12.dp.toPx()) moved = true
                                if (moved) {
                                    pickedUp = true
                                    change.consume()
                                    latestPreview(DragPreview(tool, origin + position, 44.dp))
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
    onBounds: (Rect) -> Unit,
    onAccessibleStore: (Int) -> Unit,
    onDragPreview: (DragPreview?) -> Unit,
    onTap: (Int) -> Unit,
    onDrop: (Int, Int?, Offset) -> Unit,
) {
    var dragFrom by remember { mutableStateOf<Int?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val currentBoard by rememberUpdatedState(board)
    val currentTap by rememberUpdatedState(onTap)
    val currentDrop by rememberUpdatedState(onDrop)
    val currentStore by rememberUpdatedState(onAccessibleStore)
    val currentPreview by rememberUpdatedState(onDragPreview)
    val latestInteractionAt by rememberUpdatedState(lastInteractionAt)
    val latestGeneratorTaps by rememberUpdatedState(generatorTaps)
    // Read in the draw phase below, so the 16ms glow cadence never recomposes the board.
    val hintState = produceState<GeneratorHint?>(null, board, mainChain, energy, hintsPaused, reducedMotion) {
        if (board.none { it?.kind == PieceKind.GENERATOR }) { value = null; return@produceState }
        while (true) {
            val time = SystemClock.uptimeMillis()
            val next = GeneratorHints.at(board, mainChain, energy, time, latestInteractionAt, latestGeneratorTaps, reducedMotion, hintsPaused)
            value = next
            val animating = next != null && !reducedMotion && next.phase != GeneratorHintPhase.NO_ENERGY &&
                (next.phase == GeneratorHintPhase.BADGE || next.scale != 1f)
            // Animate the active glow & scale cycle at frame cadence; steady states poll at 100ms.
            delay(if (hintsPaused) 250 else if (animating) 16 else 100)
        }
    }
    // Cells observe only the hint identity and phase; the per-frame scale/alpha are read while drawing.
    val hintKey by remember(hintState, hintsPaused) { derivedStateOf { hintState.value?.takeIf { !hintsPaused }?.let { it.uid to it.phase } } }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val rim = 10.dp
        val cell = minOf(56.dp, (maxWidth - rim * 2) / BOARD_COLS, (maxHeight - rim * 2) / BOARD_ROWS).coerceAtLeast(1.dp)
        val cellPx = with(LocalDensity.current) { cell.toPx() }
        val dragPiece = dragFrom?.let { board.getOrNull(it) }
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
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val from = hit(down.position) ?: return@awaitEachGesture
                            val start = down.position
                            var dragging = false
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (change.isConsumed) break
                                    if (!dragging && currentBoard.getOrNull(from) != null && (change.position - start).getDistance() >= 8.dp.toPx()) {
                                        dragging = true
                                        dragFrom = from
                                    }
                                    if (dragging) {
                                        change.consume()
                                        currentBoard.getOrNull(from)?.let { currentPreview(DragPreview(it, origin + change.position, cell)) }
                                    }
                                    if (!change.pressed) {
                                        if (dragging) currentDrop(from, hit(change.position), origin + change.position)
                                        else currentTap(from)
                                        break
                                    }
                                }
                            } finally { dragFrom = null; currentPreview(null) }
                        }
                    },
            ) {
                val canMerge = dragPiece?.let {
                    val maxLevel = if (it.kind == PieceKind.GENERATOR) generatorCap else content.chainById[it.chain]?.itemIds?.size ?: it.level
                    it.level < maxLevel
                } == true
                board.forEachIndexed { index, piece ->
                    val same = canMerge && piece != null && piece.kind == dragPiece.kind && piece.chain == dragPiece.chain && piece.level == dragPiece.level && index != dragFrom
                    val demand = piece?.takeIf { it.kind == PieceKind.ITEM }?.let { demands[it.itemId] }
                    val tint = if (index == selected) SelectionYellow else if (same) Leaf else BoardCell
                    Box(
                        Modifier.offset(x = cell * (index % BOARD_COLS), y = cell * (index / BOARD_COLS)).size(cell).padding(1.dp)
                            .clip(RoundedCornerShape(10.dp)).background(if (index == selected) Color(0xFFFFF0BD) else if (piece?.kind == PieceKind.GENERATOR) Color(0xFFF3EED2) else BoardCell)
                            .border(if (same || index == selected) 2.dp else 0.dp, tint, RoundedCornerShape(10.dp))
                            .testTag("cell_$index")
                            .semantics {
                                contentDescription = piece?.let { "${pieceName(it, content)} ${it.level}级 第${index + 1}格" } ?: "空格 ${index + 1}"
                                stateDescription = when {
                                    piece?.kind == PieceKind.GENERATOR -> if (energy <= 0) "发射器，体力不足，暂不能产出" else "发射器，点击消耗 1 点体力"
                                    demand != null -> "${if (demand.satisfied) "需求已满足" else "需求仍欠缺"}，订单 ${demand.orderId}，${demand.available}/${demand.required}"
                                    else -> "没有当前订单需求"
                                }
                                if (piece != null) customActions = listOf(CustomAccessibilityAction("存入仓库") { currentStore(index); true })
                                onClick { onTap(index); true }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (piece != null) {
                            key(piece.uid, piece.level) {
                                var entered by remember { mutableStateOf(reducedMotion) }
                                LaunchedEffect(Unit) { entered = true }
                                val scale by animateFloatAsState(if (entered) 1f else 0.72f, tween(if (reducedMotion) 0 else 180), label = "pieceAppear")
                                GameImage(piece.asset, null, Modifier.fillMaxSize().padding(if (piece.kind == PieceKind.ITEM) 2.dp else 0.dp)
                                    .graphicsLayer {
                                        val cue = hintState.value?.takeIf { !hintsPaused && it.uid == piece.uid }?.scale ?: 1f
                                        scaleX = scale * cue
                                        scaleY = scale * cue
                                    }
                                    .alpha(if (dragFrom == index) 0.2f else 1f))
                                if (piece.kind == PieceKind.GENERATOR) {
                                    val badgePhase = hintKey?.takeIf { it.first == piece.uid }?.second
                                    if (badgePhase != null && badgePhase != GeneratorHintPhase.WAITING && dragFrom != index) {
                                        val noEnergy = badgePhase == GeneratorHintPhase.NO_ENERGY
                                        GeneratorEnergyBadge(
                                            noEnergy,
                                            Modifier.align(Alignment.Center)
                                                .size(cell * if (noEnergy) 0.46f else 0.64f)
                                                .graphicsLayer {
                                                    val active = hintState.value?.takeIf { !hintsPaused && it.uid == piece.uid }
                                                    val cue = active?.scale ?: 1f
                                                    val badgeScale = if (noEnergy) 1f else (0.9f + 0.1f * (active?.badgeAlpha ?: 0f)) * cue
                                                    scaleX = badgeScale
                                                    scaleY = badgeScale
                                                    alpha = active?.badgeAlpha ?: 0f
                                                },
                                        )
                                    }
                                }
                                if (demand != null) {
                                    // A pending need is a plain dot; only a satisfied one becomes a check mark.
                                    Box(Modifier.align(Alignment.BottomEnd).padding(1.dp).size(11.dp).background(CardPaper, CircleShape), contentAlignment = Alignment.Center) {
                                        if (demand.satisfied) Icon(Icons.Outlined.CheckCircle, null, Modifier.size(11.dp), tint = Leaf)
                                        else Box(Modifier.size(8.dp).background(DemandPendingInk, CircleShape))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class DragPreview(val piece: Piece, val position: Offset, val size: Dp)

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
    BoxWithConstraints(Modifier.fillMaxSize().testTag("tutorial_overlay")) {
        val density = LocalDensity.current
        val breath = if (reducedMotion) null else rememberInfiniteTransition(label = "tutorial")
            .animateFloat(1f, 1.06f, infiniteRepeatable(tween(760), RepeatMode.Reverse), label = "tutorialBreath")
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
        highlights.forEach { target ->
            Box(Modifier.offset { IntOffset(target.left.roundToInt(), target.top.roundToInt()) }
                .size(with(density) { target.width.toDp() }, with(density) { target.height.toDp() })
                .graphicsLayer {
                    val pulse = breath?.value ?: 1f
                    scaleX = pulse
                    scaleY = pulse
                }
                .border(2.dp, SelectionYellow, RoundedCornerShape(10.dp)))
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

@Composable
private fun DragPreviewOverlay(preview: State<DragPreview?>, screenOrigin: Offset) {
    val drag = preview.value ?: return
    val halfSize = with(LocalDensity.current) { drag.size.toPx() / 2 }
    GameImage(
        drag.piece.asset,
        null,
        Modifier.offset { IntOffset((drag.position.x - screenOrigin.x - halfSize).roundToInt(), (drag.position.y - screenOrigin.y - halfSize).roundToInt()) }
            .size(drag.size).graphicsLayer { scaleX = 1.15f; scaleY = 1.15f },
    )
}

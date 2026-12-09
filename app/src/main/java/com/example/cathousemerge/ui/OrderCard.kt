package com.example.cathousemerge.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.cathousemerge.game.*
import kotlinx.coroutines.delay

internal val DemandPending = Color(0xFFFFF0CA)
internal val DemandPendingInk = Color(0xFF906126)
internal val DemandSatisfied = Color(0xFFE6F0CC)

/** Spec order card width (06): 288dp, or 320dp when the font scale is above 1.2. */
internal fun orderCardSpecWidth(fontScale: Float): Dp = if (fontScale > 1.2f) 320.dp else 288.dp

/** Smallest order card; below this the row would rather scroll than squeeze the deliver button. */
internal val ORDER_CARD_MIN_WIDTH = 200.dp
/** Cards narrower than this switch to the smaller avatar so the materials keep most of the space. */
internal val ORDER_CARD_COMPACT_WIDTH = 240.dp

/**
 * One order card. The order row may narrow the card on small screens (a tool bubble takes part of the
 * row), so the width can be supplied; otherwise the 06 spec width applies. Narrow cards shrink the
 * avatar and the material icons instead of pushing the deliver button off screen.
 */
@Composable
internal fun OrderCard(
    content: GameContent,
    state: GameState,
    order: OrderDef,
    progress: List<Int>,
    ready: Boolean,
    cardWidth: Dp? = null,
    onClick: () -> Unit,
) {
    val done = order.id in state.delivered
    val warehouseCounts = remember(state.warehouse) {
        state.warehouse.filter { it.kind == PieceKind.ITEM }.groupingBy(Piece::itemId).eachCount()
    }
    val fontScale = LocalDensity.current.fontScale
    val width = cardWidth ?: orderCardSpecWidth(fontScale)
    val avatarSize = if (width < ORDER_CARD_COMPACT_WIDTH) 40.dp else 50.dp
    val specItemSize = when {
        fontScale > 1.4f -> 34.dp
        fontScale > 1.2f -> 40.dp
        order.req.size == 1 -> 52.dp
        else -> 48.dp
    }
    // Row padding 2×8, two 8dp gaps and the 64dp action column are fixed; the materials share the rest.
    val itemsWidth = width - 16.dp - avatarSize - 16.dp - 64.dp
    val perItem = (itemsWidth - 4.dp * (order.req.size - 1).coerceAtLeast(0)) / order.req.size.coerceAtLeast(1)
    val itemSize = minOf(specItemSize, perItem).coerceAtLeast(24.dp)
    val motionEnabled = LocalMotionEnabled.current
    val density = LocalDensity.current
    var shakeTrigger by remember { mutableIntStateOf(0) }
    val shakeX = remember { Animatable(0f) }
    var missingVisible by remember { mutableStateOf(false) }
    val missingAlpha = remember { Animatable(0f) }
    LaunchedEffect(shakeTrigger, motionEnabled) {
        if (shakeTrigger > 0 && motionEnabled) {
            val velocity = with(density) { 6.dp.toPx() } * 85f
            shakeX.snapTo(0f)
            shakeX.animateTo(0f, Motion.shake(), initialVelocity = velocity)
        } else {
            shakeX.snapTo(0f)
        }
    }
    LaunchedEffect(shakeTrigger, motionEnabled) {
        if (shakeTrigger > 0 && !ready && !done) {
            missingVisible = true
            missingAlpha.snapTo(1f)
            delay(2400L)
            if (motionEnabled) missingAlpha.animateTo(0f, Motion.glide(Motion.NORMAL))
            missingVisible = false
        }
    }
    LaunchedEffect(ready, done) {
        if (ready || done) missingVisible = false
    }
    val missingText = remember(order, progress, content) {
        val parts = order.req.mapIndexedNotNull { index, req ->
            val count = (progress.getOrNull(index) ?: 0).coerceIn(0, req.count)
            val need = req.count - count
            if (need > 0) "${need}个${content.itemById[req.itemId]?.name ?: req.itemId}" else null
        }
        if (parts.isEmpty()) "" else "还差 ${parts.joinToString("、")}"
    }
    GamePanel(Modifier.width(width).height(104.dp)
        .graphicsLayer { translationX = shakeX.value }
        .testTag("order_${order.id}")
        .semantics { stateDescription = if (done) "已交付" else if (ready) "可交付" else "进行中" }) {
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val cat = catForDay(order.day)
            Crossfade(
                targetState = ready && !done,
                animationSpec = if (motionEnabled) Motion.glide(Motion.NORMAL) else tween(0),
                label = "orderCatMood",
            ) { isHappy ->
                GameImage(
                    if (isHappy) "cat_${cat}_happy" else "cat_$cat",
                    "${catName(cat)}的订单",
                    Modifier.size(avatarSize).testTag("order_avatar_${order.id}"),
                )
            }
            Box(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().testTag("order_items_${order.id}"),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    order.req.forEachIndexed { index, req ->
                        val count = if (done) req.count else (progress.getOrNull(index) ?: 0).coerceIn(0, req.count)
                        val satisfied = count >= req.count
                        val item = content.itemById[req.itemId]
                        val name = item?.name ?: req.itemId
                        Column(Modifier.weight(1f).testTag("requirement_${order.id}_$index")
                            .semantics(mergeDescendants = true) {
                                stateDescription = if (satisfied) "已满足 $count/${req.count}" else "未满足 $count/${req.count}"
                                contentDescription = "$name $count/${req.count}"
                            }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Box(Modifier.size(itemSize).testTag("order_item_${order.id}_$index")) {
                                GameImage(item?.asset ?: "ic_${req.itemId}", null, Modifier.fillMaxSize())
                                if (satisfied) Box(Modifier.align(Alignment.BottomEnd).size(13.dp).background(ReadyGreen, CircleShape)
                                    .border(1.dp, ReadyOutline, CircleShape), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Outlined.Check, null, Modifier.size(10.dp), tint = Leaf)
                                } else if (!done && (warehouseCounts[req.itemId] ?: 0) > 0) {
                                    Box(
                                        Modifier.align(Alignment.TopEnd)
                                            .background(Wood, RoundedCornerShape(5.dp))
                                            .border(1.dp, DarkWood, RoundedCornerShape(5.dp))
                                            .padding(horizontal = 3.dp, vertical = 1.dp)
                                            .testTag("order_warehouse_hint_${order.id}_$index"),
                                    ) {
                                        Text("仓", fontSize = 8.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold, color = Ink)
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                                Text(name, Modifier.weight(1f, fill = false), fontSize = 12.sp, lineHeight = 16.sp,
                                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ink)
                                Text("$count/${req.count}", Modifier.testTag("order_count_${order.id}_$index"), fontSize = 14.sp, lineHeight = 18.sp,
                                    fontWeight = FontWeight.Bold, color = if (satisfied) Leaf else DemandPendingInk, maxLines = 1)
                            }
                        }
                    }
                }
                if (missingVisible && missingText.isNotEmpty()) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 1.dp)
                            .graphicsLayer { alpha = missingAlpha.value }
                            .background(CardPaper.copy(alpha = 0.96f), RoundedCornerShape(8.dp))
                            .border(1.dp, DarkWood, RoundedCornerShape(8.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("order_missing_${order.id}")
                            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    ) {
                        Text(
                            missingText,
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = DemandPendingInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val deliverInteraction = remember { MutableInteractionSource() }
                Box(Modifier.fillMaxWidth().height(44.dp)
                    .clickable(interactionSource = deliverInteraction, indication = null, enabled = !done, role = Role.Button) {
                        if (!ready && !done) shakeTrigger++
                        onClick()
                    }
                    .testTag("deliver_${order.id}")) {
                    GamePanel(
                        Modifier.fillMaxSize(),
                        color = if (ready && !done) ReadyGreen else if (done) DemandSatisfied else DemandPending,
                        radius = 11.dp,
                        interactionSource = deliverInteraction,
                        pressEnabled = !done,
                    ) {
                        Text(if (done) "已交付" else "交付", Modifier.align(Alignment.Center), fontSize = 12.sp, lineHeight = 16.sp,
                            color = if (ready || done) Leaf else Muted, fontWeight = FontWeight.Bold)
                    }
                }
                GameCoin(order.reward, size = 16.dp)
            }
        }
    }
}

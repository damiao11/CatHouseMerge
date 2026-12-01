package com.example.cathousemerge.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.cathousemerge.game.*

internal val DemandPending = Color(0xFFFFF0CA)
internal val DemandPendingInk = Color(0xFF906126)
internal val DemandSatisfied = Color(0xFFE6F0CC)

/** Smallest order card; below this the row would rather scroll than squeeze the deliver button. */
internal val ORDER_CARD_MIN_WIDTH = 200.dp
/** Cards narrower than this switch to the smaller avatar. */
internal val ORDER_CARD_COMPACT_WIDTH = 232.dp

/**
 * One order card. The order row narrows cards on small screens, so the width is supplied by the
 * order slot when available; otherwise the 06 spec widths (272dp / 296dp on large fonts) apply.
 */
@Composable
internal fun OrderCard(
    content: GameContent,
    state: GameState,
    order: OrderDef,
    progress: List<Int>,
    ready: Boolean,
    onClick: () -> Unit,
    cardWidth: Dp? = null,
) {
    val done = order.id in state.delivered
    val width = cardWidth ?: if (LocalDensity.current.fontScale > 1.2f) 296.dp else 272.dp
    // Narrow cards trade a little avatar for item names, so short names stay readable.
    val avatar = if (width < ORDER_CARD_COMPACT_WIDTH) 44.dp else 52.dp
    GamePanel(Modifier.width(width).height(104.dp).testTag("order_${order.id}")
        .semantics {
            stateDescription = if (done) "已交付" else if (ready) "可交付" else "进行中"
        }) {
        OrderCatAvatar(state, catForDay(order.day), avatar, Modifier.align(Alignment.CenterStart).padding(start = 2.dp))
        Column(Modifier.align(Alignment.CenterStart).padding(start = avatar + 8.dp, end = 72.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            order.req.forEachIndexed { index, req ->
                val count = if (done) req.count else (progress.getOrNull(index) ?: 0).coerceIn(0, req.count)
                val satisfied = count >= req.count
                val name = content.itemById[req.itemId]?.name ?: req.itemId
                Row(Modifier.fillMaxWidth().heightIn(min = 25.dp).testTag("requirement_${order.id}_$index")
                    .semantics { stateDescription = if (satisfied) "已满足 $count/${req.count}" else "未满足 $count/${req.count}"; contentDescription = "$name $count/${req.count}" },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    GameImage(content.itemById[req.itemId]?.asset ?: "ic_${req.itemId}", null, Modifier.size(24.dp))
                    // The weighted name absorbs whatever is left, so narrow cards ellipsize instead of overflowing.
                    Text(name, Modifier.weight(1f, fill = false).widthIn(max = 50.dp), fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ink)
                    Text("$count/${req.count}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = DemandPendingInk, maxLines = 1)
                    if (satisfied) Box(Modifier.size(13.dp).background(ReadyGreen, CircleShape).border(1.dp, ReadyOutline, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Check, null, Modifier.size(10.dp), tint = Leaf) }
                }
            }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(top = 9.dp, end = 8.dp).width(64.dp).height(44.dp)
            .clickable(enabled = !done, role = Role.Button, onClick = onClick).testTag("deliver_${order.id}"), contentAlignment = Alignment.Center) {
            GamePanel(Modifier.fillMaxSize(), if (ready && !done) ReadyGreen else if (done) DemandSatisfied else Color(0xFFFFF0CA), 11.dp) {
                Text(if (done) "已交付" else "交付", Modifier.align(Alignment.Center), fontSize = 12.sp, lineHeight = 16.sp,
                    color = if (ready || done) Leaf else Muted, fontWeight = FontWeight.Bold)
            }
        }
        GameCoin(order.reward, Modifier.align(Alignment.BottomEnd).padding(end = 9.dp, bottom = 8.dp), 15.dp)
    }
}

/** The story cats appear on their own orders; locked cats stay a question-mark silhouette. */
@Composable
private fun OrderCatAvatar(state: GameState, cat: String, size: Dp, modifier: Modifier = Modifier) {
    val unlocked = cat in state.unlockedCats
    val res = DrawableAssets["cat_$cat"]
    Column(modifier.width(size).semantics { contentDescription = "${catName(cat)}的订单" },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.size(size).clip(CircleShape).background(CardPaper).border(2.dp, DarkWood, CircleShape), contentAlignment = Alignment.Center) {
            if (res != null) Image(
                painterResource(res),
                null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                colorFilter = if (unlocked) null else ColorFilter.tint(Muted.copy(alpha = 0.35f)),
            ) else Icon(Icons.Outlined.Pets, null, Modifier.size(28.dp), tint = if (unlocked) DarkWood else Muted.copy(alpha = .35f))
            if (!unlocked) Text("？", fontSize = 20.sp, lineHeight = 22.sp, fontWeight = FontWeight.Black, color = Muted)
        }
        Box(Modifier.background(CardPaper, RoundedCornerShape(6.dp)).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
            Text(if (unlocked) catName(cat) else "？", fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold,
                color = if (unlocked) Ink else Muted, maxLines = 1)
        }
    }
}

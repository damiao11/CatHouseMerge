package com.example.cathousemerge.ui

import com.example.cathousemerge.audio.LocalGameAudio
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.cathousemerge.BuildConfig
import com.example.cathousemerge.game.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

@Composable
internal fun SummaryScreen(content: GameContent, state: GameState, onAction: (GameAction) -> Unit, onNavigate: (String) -> Unit) {
    val today = content.day(state.day)
    val orders = content.ordersForDay(state.day)
    val scene = when (state.day) { 6 -> "door"; 12 -> "lights"; 18 -> "garden"; 24 -> "ending"; else -> null }
    Box(Modifier.fillMaxSize()) {
        SceneImage(if (scene == null) "rooms/room_${today.room}_${if (state.day % 3 == 0) "after" else "before"}.webp" else "scenes/scene_$scene.webp", "今天的猫屋", Modifier.fillMaxSize(), placeholder = Ink.copy(alpha = 0.9f))
        // Dark gradient scrim: lighter at the top edge, deepest behind the copy so cream text keeps its contrast.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.35f),
            1f to Color.Black.copy(alpha = 0.72f),
        )))
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
            Icon(Icons.Outlined.WbTwilight, null, Modifier.align(Alignment.CenterHorizontally).size(38.dp), tint = Wood)
            Spacer(Modifier.height(18.dp))
            // One cream card holds the copy and the three rows, so every label sits on a light surface with dark ink.
            GamePanel(Modifier.fillMaxWidth(), color = CardPaper.copy(alpha = 0.92f)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(if (state.completed) "灯亮了，猫也都在。" else "第 ${state.day} 天，收工。", style = MaterialTheme.typography.headlineMedium, color = Ink)
                    Spacer(Modifier.height(8.dp))
                    Text(if (state.day == 24) "旧屋重新成了家。\n那些被留下的日子，也终于拼在了一起。" else "今天的努力，已经留在这栋房子里。", style = MaterialTheme.typography.bodyLarge, color = Muted)
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = Line)
                    SummaryRow("完成订单", "${orders.count { it.id in state.delivered }} / ${orders.size}")
                    HorizontalDivider(color = Line)
                    SummaryRow("订单收入", "${orders.filter { it.id in state.delivered }.sumOf(OrderDef::reward)} 金币")
                    HorizontalDivider(color = Line)
                    SummaryRow("今天的修缮", "${roomName(today.room)} · 第 ${today.build.step} 步")
                }
            }
            Spacer(Modifier.height(18.dp))
            if (!state.completed) {
                val ready = GameEngine(content).canAdvance(state)
                GamePrimaryButton(
                    if (state.day == 24) "留住家的样子" else "迎接第 ${state.day + 1} 天",
                    onClick = { onAction(GameAction.NextDay); if (state.day < 24) onNavigate("board") },
                    modifier = Modifier.fillMaxWidth().testTag("next_day"), enabled = ready,
                )
                if (!ready) Text("完成今天的订单和建造后，就可以迎接明天。", Modifier.padding(top = 12.dp), color = CardPaper, style = MaterialTheme.typography.bodySmall)
            } else {
                GamePrimaryButton("看看陪伴你的猫", onClick = { onNavigate("almanac_rooms") }, modifier = Modifier.fillMaxWidth())
            }
            GameSecondaryButton("回到棋盘", onClick = { onNavigate("board") }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 10.dp), style = MaterialTheme.typography.bodyMedium, color = Muted)
        Text(value, style = MaterialTheme.typography.titleSmall, color = Ink, textAlign = TextAlign.End)
    }
}

@Composable
internal fun WarehouseScreen(content: GameContent, state: GameState, onAction: (GameAction) -> Unit, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        GameBackground(Modifier.matchParentSize())
        Column(Modifier.fillMaxSize()) {
            GamePageHeader("仓库", onBack) {
                Text("${state.warehouse.size} / ${state.warehouseCapacity}", style = MaterialTheme.typography.titleSmall, color = Ink, maxLines = 1)
            }
            if (state.day < 4) {
                Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                    GamePanel(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Outlined.Inventory2, null, Modifier.size(52.dp), tint = DarkWood)
                            Text("第 4 天，打开储物间", Modifier.padding(top = 18.dp), style = MaterialTheme.typography.titleLarge, color = Ink, textAlign = TextAlign.Center)
                            Text("修好门廊后，会有 6 个免费格子。\n物品和工具都能先放在这里。", Modifier.padding(top = 10.dp),
                                style = MaterialTheme.typography.bodyMedium, color = Muted, textAlign = TextAlign.Center)
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("点存放的物品取回棋盘。\n交订单时，要先把需要的物品取出来。", style = MaterialTheme.typography.bodyMedium, color = Muted)
                    GamePanel(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(WAREHOUSE_SLOTS / 3) { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    repeat(3) { col ->
                                        val index = row * 3 + col
                                        WarehouseSlot(content, state, index, Modifier.weight(1f), onAction)
                                    }
                                }
                            }
                            if (state.warehouseCapacity < WAREHOUSE_SLOTS) {
                                val price = warehousePrice(state.warehouseCapacity)
                                WarehouseExpandButton(price, enabled = state.coins >= price, onClick = { onAction(GameAction.ExpandWarehouse) })
                            } else Text("每件东西，都有了自己的位置。", Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.bodyMedium, color = Leaf)
                        }
                    }
                    GamePanel(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("添置工具", style = MaterialTheme.typography.titleLarge, color = Ink)
                            Text("新工具进入订单行最前面的气泡。\n两个同级工具可以合成升级。", style = MaterialTheme.typography.bodySmall, color = Muted)
                            content.chains.filter { it.unlockDay <= state.day }.forEach { chain ->
                                val price = 900 + state.purchasedGenerators * 180
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    GameImage("gen_${chain.id}_1", null, Modifier.size(44.dp))
                                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                        Text("${chain.name}工具台", style = MaterialTheme.typography.titleSmall, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("1 级", style = MaterialTheme.typography.bodySmall, color = Muted)
                                    }
                                    GameSecondaryButton(
                                        onClick = { onAction(GameAction.BuyGenerator(chain.id)) },
                                        modifier = Modifier.width(92.dp).semantics { contentDescription = "购买${chain.name}工具台，$price 金币" },
                                        enabled = state.coins >= price,
                                    ) { color ->
                                        GameCoinIcon(size = 16.dp)
                                        Text(price.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

/** 12 slots in a 3 x 4 grid, matching the warehouse prototype. */
private const val WAREHOUSE_SLOTS = 12

@Composable
private fun WarehouseSlot(content: GameContent, state: GameState, index: Int, modifier: Modifier, onAction: (GameAction) -> Unit) {
    val piece = state.warehouse.getOrNull(index)
    val unlocked = index < state.warehouseCapacity
    val nextLocked = index == state.warehouseCapacity
    val surface = when {
        piece != null -> Modifier.background(DemandSatisfied)
        unlocked -> Modifier.dashedRoundBorder(Line, 14.dp)
        else -> Modifier.background(Line.copy(alpha = 0.35f))
    }
    Column(
        modifier.aspectRatio(1f).clip(RoundedCornerShape(14.dp)).then(surface)
            .clickable(enabled = piece != null || nextLocked) {
                if (piece != null) onAction(GameAction.Retrieve(piece.uid)) else onAction(GameAction.ExpandWarehouse)
            }
            .testTag("warehouse_slot_$index")
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        when {
            piece != null -> {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    GameImage(piece.asset, "取出${pieceName(piece, content)}", Modifier.fillMaxSize())
                    if (isMaxLevel(piece, content)) {
                        MaxLevelCrown(Modifier.align(Alignment.BottomEnd).testTag("warehouse_crown_$index"), 14.dp)
                    }
                }
                Text(pieceName(piece, content), fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold,
                    color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${piece.level}级 · 取回", fontSize = 9.sp, lineHeight = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            unlocked -> Text("空位", fontSize = 11.sp, lineHeight = 15.sp, color = Muted, maxLines = 1)
            else -> {
                Icon(Icons.Outlined.Lock, "未解锁", Modifier.size(18.dp), tint = Muted)
                if (nextLocked) {
                    Spacer(Modifier.height(2.dp))
                    GameCoin(warehousePrice(state.warehouseCapacity), size = 14.dp)
                }
            }
        }
    }
}

/** Primary action with the coin price inside the button. */
@Composable
private fun WarehouseExpandButton(price: Int, enabled: Boolean, onClick: () -> Unit) {
    GamePrimaryButton(onClick, Modifier.fillMaxWidth().testTag("warehouse_expand").semantics { contentDescription = "再添一格，$price 金币" }, enabled = enabled) { color ->
        Text("再添一格", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
        GameCoin(price, size = 16.dp)
    }
}

private fun Modifier.dashedRoundBorder(color: Color, radius: Dp): Modifier = drawBehind {
    val stroke = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
    drawRoundRect(
        color = color,
        topLeft = Offset(stroke.width / 2f, stroke.width / 2f),
        size = Size(size.width - stroke.width, size.height - stroke.width),
        cornerRadius = CornerRadius((radius.toPx() - stroke.width / 2f).coerceAtLeast(0f)),
        style = stroke,
    )
}

private val LETTER_UNLOCK_DAYS = listOf(6, 12, 21)
private val ROOM_ORDER = listOf("porch", "entry", "living", "bedroom", "kitchen", "yard", "attic", "whole")

private fun warehousePrice(capacity: Int): Int = listOf(450, 630, 885, 1235, 1730, 2420).getOrElse(capacity - 6) { 0 }

@Composable
internal fun AlmanacScreen(content: GameContent, state: GameState, initialTab: String = "cats", onBack: () -> Unit) {
    var tab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    var selectedCat by remember { mutableStateOf<String?>(null) }
    var lastCat by remember { mutableStateOf<String?>(null) }
    if (selectedCat != null) lastCat = selectedCat
    var letter by remember { mutableStateOf<Int?>(null) }
    var lastLetter by remember { mutableStateOf<Int?>(null) }
    if (letter != null) lastLetter = letter
    var selectedItem by remember { mutableStateOf<ItemDef?>(null) }
    var lastItem by remember { mutableStateOf<ItemDef?>(null) }
    if (selectedItem != null) lastItem = selectedItem
    var viewerRoom by remember { mutableStateOf<String?>(null) }
    var viewerShowAfter by remember { mutableStateOf(true) }
    val context = LocalContext.current
    val motionEnabled = LocalMotionEnabled.current
    LaunchedEffect(viewerRoom) {
        viewerRoom?.let { room ->
            preloadScene(context, "rooms/room_${room}_before.webp")
            preloadScene(context, "rooms/room_${room}_after.webp")
        }
    }
    BackHandler(enabled = viewerRoom != null) { viewerRoom = null }
    val known = state.unlockedCats
    val countText = when (tab) {
        "items" -> "${state.discovered.count { it in content.itemById }} / ${content.items.size}"
        "rooms" -> {
            val rooms = content.days.groupBy(DayDef::room)
            val doneCount = rooms.count { (_, days) -> days.all { it.day in state.builtDays } }
            "$doneCount / ${rooms.size}"
        }
        else -> "${known.size} / 6"
    }
    Box(Modifier.fillMaxSize()) {
        GameBackground(Modifier.matchParentSize())
        Column(Modifier.fillMaxSize()) {
            GamePageHeader("图鉴", onBack) {
                Text(countText, style = MaterialTheme.typography.titleSmall, color = Ink, maxLines = 1)
            }
            GamePanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), radius = 14.dp) {
                Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("cats" to "猫咪", "items" to "物品", "rooms" to "房间").forEach { (key, label) ->
                        val selected = tab == key
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Wood else Color.Transparent)
                                .clickable { tab = key }
                                .padding(vertical = 8.dp)
                                .testTag("almanac_tab_$key"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label, style = MaterialTheme.typography.titleSmall, color = Ink, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }
            }
            when (tab) {
                "items" -> {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        content.chains.forEach { chain ->
                            val unlocked = chain.unlockDay <= state.day
                            val chainItems = chain.itemIds.mapNotNull { content.itemById[it] }
                            val foundCount = chainItems.count { it.id in state.discovered }
                            GamePanel(Modifier.fillMaxWidth()) {
                                if (!unlocked) {
                                    Row(
                                        Modifier.fillMaxWidth().alpha(0.55f).padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(chain.name, style = MaterialTheme.typography.titleSmall, color = Ink)
                                        Text("第 ${chain.unlockDay} 天解锁", style = MaterialTheme.typography.bodySmall, color = Muted)
                                    }
                                } else {
                                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(chain.name, style = MaterialTheme.typography.titleSmall, color = Ink)
                                            Text("$foundCount / ${chainItems.size}", style = MaterialTheme.typography.bodySmall, color = Muted)
                                        }
                                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            chainItems.forEachIndexed { idx, item ->
                                                val isDiscovered = item.id in state.discovered
                                                Box(
                                                    Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
                                                        .background(if (isDiscovered) Paper else Line.copy(alpha = 0.25f))
                                                        .clickable(enabled = isDiscovered) { selectedItem = item }
                                                        .testTag("item_entry_${item.id}")
                                                        .semantics { stateDescription = if (isDiscovered) "已发现" else "未发现" },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    GameImage(
                                                        item.asset,
                                                        null,
                                                        Modifier.size(40.dp),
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
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                "rooms" -> {
                    val roomsByKey = remember(content) { content.days.groupBy(DayDef::room) }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ROOM_ORDER.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { room ->
                                    val roomDays = roomsByKey[room].orEmpty()
                                    val doneCount = roomDays.count { it.day in state.builtDays }
                                    val allDone = roomDays.isNotEmpty() && doneCount == roomDays.size
                                    val started = doneCount > 0
                                    val firstDay = roomDays.minOfOrNull(DayDef::day) ?: 1
                                    val imagePath = "rooms/room_${room}_${if (allDone) "after" else "before"}.webp"
                                    GamePanel(
                                        Modifier.weight(1f).aspectRatio(0.75f)
                                            .clickable(enabled = allDone) { viewerRoom = room; viewerShowAfter = true }
                                            .testTag("room_card_$room"),
                                    ) {
                                        Box(Modifier.fillMaxSize()) {
                                            SceneImage(imagePath, roomName(room), Modifier.fillMaxSize())
                                            if (!started) {
                                                Box(Modifier.fillMaxSize().background(Paper.copy(alpha = 0.6f)))
                                                Column(
                                                    Modifier.align(Alignment.Center).padding(8.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Icon(Icons.Outlined.Lock, null, Modifier.size(22.dp), tint = DarkWood)
                                                    Text("第 $firstDay 天开始", style = MaterialTheme.typography.labelMedium, color = Ink, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            Row(
                                                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                                    .background(CardPaper.copy(alpha = 0.90f))
                                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(roomName(room), style = MaterialTheme.typography.titleSmall, color = Ink)
                                                if (started && !allDone) {
                                                    Text("$doneCount/${roomDays.size}", style = MaterialTheme.typography.labelMedium, color = Muted)
                                                }
                                            }
                                        }
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                else -> {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("慢慢靠近，慢慢熟悉。", style = MaterialTheme.typography.bodyMedium, color = Muted)
                GamePanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("daju", "huahua", "tuanzi", "meiqiu", "ali", "huzi").chunked(3).forEach { cats ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                cats.forEach { cat ->
                                    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { selectedCat = cat }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        val desaturate = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
                                        CatAvatar(
                                            cat,
                                            Modifier.fillMaxWidth().aspectRatio(1f).alpha(if (cat in known) 1f else 0.4f),
                                            colorFilter = if (cat in known) null else desaturate,
                                        )
                                        Text(if (cat in known) catName(cat) else "？？？", Modifier.padding(top = 8.dp),
                                            style = MaterialTheme.typography.titleSmall, color = if (cat in known) Ink else Muted, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
                GamePanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("外婆留下的信", style = MaterialTheme.typography.titleLarge, color = Ink)
                        Spacer(Modifier.height(6.dp))
                        content.dialogue.letters.forEachIndexed { index, item ->
                            val unlockDay = LETTER_UNLOCK_DAYS[index]
                            val unlocked = state.day >= unlockDay && (state.day > unlockDay || state.day in state.builtDays)
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = unlocked) { letter = index }
                                .padding(horizontal = 4.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (unlocked) Icons.Outlined.MailOutline else Icons.Outlined.Lock, null, Modifier.size(20.dp), tint = DarkWood)
                                Spacer(Modifier.width(10.dp))
                                Text(if (unlocked) item.title else "第 $unlockDay 天修好后找到", Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleSmall, color = if (unlocked) Ink else Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (index != content.dialogue.letters.lastIndex) HorizontalDivider(color = Line)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
                }
            }
        }
    }
    val activeCat = selectedCat ?: lastCat
    val catEntry = activeCat?.let { cat -> content.dialogue.almanac.firstOrNull { it.cat == cat } }
    val catRequestDone = activeCat != null && content.orders.any { it.type == "cat" && catForDay(it.day) == activeCat && it.id in state.delivered }
    GameDialog(
        visible = selectedCat != null,
        onDismissRequest = { selectedCat = null },
        title = activeCat?.let(::catName).orEmpty(),
        icon = { activeCat?.let { CatAvatar(it, Modifier.size(112.dp)) } },
        content = {
            if (catRequestDone || state.completed) {
                catEntry?.let {
                    Text(it.title, style = MaterialTheme.typography.titleSmall, color = Ink)
                    Text(it.text, style = MaterialTheme.typography.bodyMedium, color = Ink)
                }
            } else if (activeCat != null) {
                Text(if (activeCat in known) "完成它的请求后，就能读到它的故事。" else "修好更多房间，也许它就会愿意靠近。", style = MaterialTheme.typography.bodyMedium, color = Muted)
            }
        },
        confirm = { GamePrimaryButton("慢慢来", { selectedCat = null }, Modifier.fillMaxWidth()) },
    )
    val activeLetter = (letter ?: lastLetter)?.let { content.dialogue.letters.getOrNull(it) }
    GameDialog(
        visible = letter != null && activeLetter != null,
        onDismissRequest = { letter = null },
        title = activeLetter?.title.orEmpty(),
        content = { activeLetter?.let { Text(it.text, style = MaterialTheme.typography.bodyLarge, color = Ink) } },
        confirm = { GamePrimaryButton("收好这封信", { letter = null }, Modifier.fillMaxWidth()) },
    )
    val activeItem = selectedItem ?: lastItem
    GameDialog(
        visible = selectedItem != null && activeItem != null,
        onDismissRequest = { selectedItem = null },
        title = activeItem?.let { "${it.name} ${it.level}级" }.orEmpty(),
        icon = { activeItem?.let { GameImage(it.asset, null, Modifier.size(64.dp)) } },
        content = {
            activeItem?.let { item ->
                Text(itemDescription(Piece(0, item.chain, item.level, PieceKind.ITEM), content), style = MaterialTheme.typography.bodyMedium, color = Ink)
                val nextItem = content.itemById["${item.chain}_${item.level + 1}"]
                Text(
                    if (nextItem != null) "两个合成 → ${nextItem.name} ${nextItem.level}级" else "已是最高级，无法再合成",
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                )
            }
        },
        confirm = { GamePrimaryButton("知道了", { selectedItem = null }, Modifier.fillMaxWidth()) },
    )
    viewerRoom?.let { room ->
        Box(Modifier.fillMaxSize().background(Ink).safeDrawingPadding().testTag("room_viewer")) {
            Crossfade(
                targetState = viewerShowAfter,
                animationSpec = tween(if (motionEnabled) 600 else 0),
                label = "roomViewer",
            ) { after ->
                SceneImage(
                    "rooms/room_${room}_${if (after) "after" else "before"}.webp",
                    roomName(room),
                    Modifier.fillMaxSize().testTag(if (after) "room_viewer_after" else "room_viewer_before"),
                )
            }
            Row(
                Modifier.align(Alignment.TopStart).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GamePanel(Modifier.size(44.dp).clickable { viewerRoom = null }, radius = 12.dp) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.align(Alignment.Center).size(22.dp), tint = Ink)
                }
                GamePanel(radius = 12.dp) {
                    Text(roomName(room), Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium, color = Ink)
                }
            }
            GamePrimaryButton(
                if (viewerShowAfter) "看看修缮前" else "看看修缮后",
                { viewerShowAfter = !viewerShowAfter },
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp).testTag("room_viewer_toggle"),
            )
        }
    }
}

@Composable
internal fun SettingsScreen(settings: GameSettings, onSettings: (GameSettings) -> Unit, onReset: () -> Unit, onBack: () -> Unit) {
    ProvideMotion(settings) {
    val audio = LocalGameAudio.current
    var confirmReset by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        GameBackground(Modifier.matchParentSize())
        Column(Modifier.fillMaxSize()) {
            GamePageHeader("设置", onBack)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                GamePanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("声音", style = MaterialTheme.typography.titleLarge, color = Ink)
                        Spacer(Modifier.height(6.dp))
                        VolumeRow("音乐音量", settings.musicVolume, "music_volume") { onSettings(settings.copy(musicVolume = it)) }
                        // Releasing the effects slider plays one tap so the new level can be heard.
                        VolumeRow("音效音量", settings.soundVolume, "sound_volume", onFinished = { audio.play(Sfx.UI_TAP) }) {
                            onSettings(settings.copy(soundVolume = it))
                        }
                    }
                }
                GamePanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        SettingToggleRow("触感反馈", "合成与交付时轻轻提醒") {
                            Switch(settings.haptics, { audio.play(Sfx.UI_TOGGLE); onSettings(settings.copy(haptics = it)) }, Modifier.testTag("haptics_toggle"), colors = gameSwitchColors())
                        }
                        HorizontalDivider(color = Line)
                        SettingToggleRow("减少动态效果", "缩短转场，关闭打字机效果") {
                            Switch(settings.reducedMotion, { audio.play(Sfx.UI_TOGGLE); onSettings(settings.copy(reducedMotion = it)) }, Modifier.testTag("motion_toggle"), colors = gameSwitchColors())
                        }
                    }
                }
                GamePanel(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("存档", style = MaterialTheme.typography.titleLarge, color = Ink)
                        Spacer(Modifier.height(6.dp))
                        Text("进度会自动保存在这台设备上。", style = MaterialTheme.typography.bodyMedium, color = Muted)
                        Spacer(Modifier.height(12.dp))
                        GameSecondaryButton("重新开始", { confirmReset = true }, Modifier.fillMaxWidth().testTag("reset_game"),
                            leadingIcon = Icons.Outlined.RestartAlt, textColor = ErrorInk)
                        Spacer(Modifier.height(16.dp))
                        Text("猫屋合合", style = MaterialTheme.typography.titleLarge, color = Ink)
                        Spacer(Modifier.height(4.dp))
                        Text("合成一件家具，修好一段时光。\n单机游玩 · 24 天的旧屋故事\nv${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
    GameDialog(
        visible = confirmReset,
        onDismissRequest = { confirmReset = false },
        title = "从第一天重新开始？",
        content = { Text("当前的棋盘、订单和修缮进度会被清除。", style = MaterialTheme.typography.bodyMedium, color = Ink) },
        confirm = { GameSecondaryButton("重新开始", { confirmReset = false; onReset() }, Modifier.fillMaxWidth().testTag("confirm_reset"), textColor = ErrorInk) },
        dismiss = { GameSecondaryButton("继续住在这里", { confirmReset = false }, Modifier.fillMaxWidth()) },
    )
    }
}

@Composable
private fun VolumeRow(title: String, value: Float, tag: String, onFinished: () -> Unit = {}, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = Ink)
        Text(if (value <= 0f) "关闭" else "${(value * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium, color = Muted)
    }
    Slider(value, onChange, Modifier.testTag(tag).semantics { contentDescription = title }, onValueChangeFinished = onFinished, colors = gameSliderColors())
}

@Composable
private fun SettingToggleRow(title: String, subtitle: String, toggle: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Ink)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        toggle()
    }
}

@Composable
internal fun DebugPanel(
    visible: Boolean,
    content: GameContent,
    state: GameState,
    onAction: (GameAction) -> Unit,
    telemetrySummaryProvider: (() -> TelemetrySummary)? = null,
    telemetryFilePath: String? = null,
    onExportTelemetry: (() -> String)? = null,
    onClearTelemetry: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var day by remember(state.day) { mutableFloatStateOf(state.day.toFloat()) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var backgroundRunning by remember { mutableStateOf(false) }
    var backgroundStatus by remember { mutableStateOf<String?>(null) }
    var telemetrySummary by remember { mutableStateOf<TelemetrySummary?>(null) }
    var telemetryStatus by remember { mutableStateOf<String?>(null) }
    var telemetryRefreshTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(visible, telemetryRefreshTick, telemetrySummaryProvider) {
        if (visible && telemetrySummaryProvider != null) {
            telemetrySummary = withContext(Dispatchers.IO) { telemetrySummaryProvider() }
        }
    }
    GameDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = "开发调试",
        confirm = { GamePrimaryButton("回到猫屋", onDismiss, Modifier.fillMaxWidth()) },
        content = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GameSecondaryButton("恢复体力", { onAction(GameAction.DebugEnergy) }, Modifier.weight(1f).testTag("debug_energy"))
                GameSecondaryButton("加金币", { onAction(GameAction.DebugCoins) }, Modifier.weight(1f).testTag("debug_coins"))
            }
            Text("嵌套 for 循环会阻塞主线程约 20 秒。点击后继续触摸界面，可观察系统的无响应提示。", style = MaterialTheme.typography.bodySmall, color = Muted)
            GameSecondaryButton("触发 ANR（嵌套 for 循环）", { runNestedLoops() }, Modifier.fillMaxWidth().testTag("debug_anr"))
            GameSecondaryButton(
                "后台执行（界面保持响应）",
                onClick = {
                    backgroundRunning = true
                    backgroundStatus = "后台计算中，可以拖动下方滑块测试响应。"
                    scope.launch {
                        try {
                            val elapsed = runInterruptible(Dispatchers.Default) { runNestedLoops() }
                            backgroundStatus = "后台计算完成，用时 ${elapsed / 1_000} 秒。"
                        } finally {
                            backgroundRunning = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("debug_background_loop"),
                enabled = !backgroundRunning,
            )
            if (backgroundRunning) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Wood, trackColor = Line)
            backgroundStatus?.let {
                Text(it, Modifier.testTag("debug_background_status"), style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            Text("跳到第 ${day.toInt()} 天", style = MaterialTheme.typography.titleSmall, color = Ink)
            Slider(day, { day = it }, valueRange = 1f..24f, steps = 22, colors = gameSliderColors())
            GameSecondaryButton("跳转并初始化棋盘", { onAction(GameAction.DebugJump(day.toInt())); onDismiss() }, Modifier.fillMaxWidth())
            Text("为当前订单补齐物品", style = MaterialTheme.typography.titleSmall, color = Ink)
            content.ordersForDay(state.day).filter { it.id !in state.delivered }.forEach { order ->
                GameSecondaryButton("补齐 ${order.id}", { onAction(GameAction.DebugFillOrder(order.id)); onDismiss() }, Modifier.fillMaxWidth().testTag("debug_fill_${order.id}"))
            }
            if (telemetrySummaryProvider != null) {
                HorizontalDivider(color = Line)
                Text("埋点统计（本地 JSONL）", style = MaterialTheme.typography.titleSmall, color = Ink)
                val summary = telemetrySummary
                if (summary != null) {
                    val topBlocked = if (summary.blockedByReason.isEmpty()) {
                        "无"
                    } else {
                        summary.blockedByReason.entries
                            .sortedByDescending { it.value }
                            .take(3)
                            .joinToString("，") { "${it.key}:${it.value}" }
                    }
                    Text(
                        "总事件 ${summary.totalEvents} · 最高第 ${summary.maxDayReached} 天\n" +
                            "产出 ${summary.spawns} · 合成 ${summary.merges} · 交付 ${summary.ordersDelivered} · 修缮 ${summary.builds}\n" +
                            "卖出 ${summary.sells}（撤销 ${summary.sellUndos}） · 扩仓 ${summary.warehouseExpands} · 买工具 ${summary.generatorBuys}\n" +
                            "对话读完 ${summary.dialoguesFinished} / 跳过 ${summary.dialoguesSkipped}\n" +
                            "受阻 Top：$topBlocked",
                        Modifier.testTag("debug_telemetry_summary"),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
                telemetryFilePath?.let { path ->
                    Text("文件：$path", style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GameSecondaryButton(
                        "复制埋点",
                        onClick = {
                            scope.launch {
                                val (jsonl, count) = withContext(Dispatchers.IO) {
                                    val text = onExportTelemetry?.invoke().orEmpty()
                                    val lineCount = if (text.isBlank()) 0 else text.lineSequence().count { it.isNotBlank() }
                                    text to lineCount
                                }
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("telemetry", jsonl))
                                telemetryStatus = if (count == 0) "暂无埋点数据可复制" else "已复制 $count 条事件到剪贴板"
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("debug_telemetry_copy"),
                    )
                    GameSecondaryButton(
                        "清空埋点",
                        onClick = {
                            onClearTelemetry?.invoke()
                            telemetryStatus = "已清空本地埋点"
                            telemetryRefreshTick++
                        },
                        modifier = Modifier.weight(1f).testTag("debug_telemetry_clear"),
                        textColor = ErrorInk,
                    )
                }
                telemetryStatus?.let {
                    Text(it, Modifier.testTag("debug_telemetry_status"), style = MaterialTheme.typography.bodySmall, color = Muted)
                }
            }
        },
    )
}

private fun runNestedLoops(): Long {
    val startedAt = SystemClock.uptimeMillis()
    val thread = Thread.currentThread()
    var checksum = 0L
    Log.w("AnrExperiment", "Starting nested for loops on ${thread.name} for 20 seconds")

    // Both buttons use the same workload. The ANR button calls it directly on the main thread.
    for (outer in 0 until Int.MAX_VALUE) {
        if (thread.isInterrupted) throw InterruptedException("Nested loop experiment cancelled")
        for (inner in 0 until 100_000) {
            checksum += outer.toLong() xor inner.toLong()
        }
        if (SystemClock.uptimeMillis() - startedAt >= 20_000L) break
    }

    val elapsed = SystemClock.uptimeMillis() - startedAt
    Log.w("AnrExperiment", "Nested for loops finished on ${thread.name} after $elapsed ms, checksum=$checksum")
    return elapsed
}

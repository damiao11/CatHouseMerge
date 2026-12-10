package com.example.cathousemerge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.cathousemerge.game.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Length of the repair-complete flourish over the scene (glow, ring, stars, badge). */
internal const val REPAIR_CELEBRATION_MS = 1400

/** Chapter-end illustration for days 6 / 12 / 18 / 24 (also used by the end-of-day summary). */
internal fun chapterScene(day: Int): String? = when (day) { 6 -> "door"; 12 -> "lights"; 18 -> "garden"; 24 -> "ending"; else -> null }

/** Full-screen art shown after a day's repair, with its headline and optional code-drawn animated layer (CgAmbient.kt). */
internal data class RepairCg(val path: String, val headline: String, val ambient: AmbientSpec? = AmbientSpecs[path])

/**
 * Which CG follows today's repair. A dedicated `scenes/cg_day_N.webp` wins as soon as it ships
 * ([sceneFiles] lists `assets/scenes`); otherwise chapter days use their chapter art, a room's last
 * step shows the finished room, and its first two steps show a close-up of the part repaired that
 * day inside the finished art ([RepairCloseUps]).
 */
internal fun repairCgFor(day: DayDef, sceneFiles: Set<String>): RepairCg? {
    val chapter = chapterScene(day.day)
    return when {
        "cg_day_${day.day}.webp" in sceneFiles -> RepairCg("scenes/cg_day_${day.day}.webp", day.build.name, ambient = null)
        chapter != null -> RepairCg("scenes/scene_$chapter.webp", when (chapter) { "door" -> "门能关上了"; "lights" -> "全屋通电了"; "garden" -> "院子开花了"; else -> "招牌挂回门口" })
        day.build.step == 3 -> RepairCg("rooms/room_${day.room}_after.webp", "${roomName(day.room)}修好了")
        else -> RepairCloseUps[day.room to day.build.step]?.let { c ->
            val path = "rooms/room_${day.room}_after.webp"
            RepairCg(path, c.headline, AmbientSpecs[path]?.copy(focus = c.focus, closeUp = c.zoom, push = .05f))
        }
    }
}

@Composable
internal fun BuildScreen(content: GameContent, state: GameState, settings: GameSettings, onAction: (GameAction) -> Unit, onNavigate: (String) -> Unit) {
    ProvideMotion(settings) {
    val motionEnabled = LocalMotionEnabled.current
    val today = content.day(state.day)
    val done = state.day in state.builtDays
    // Steps read in build order: finished (green tick), today (highlighted card), future (grey circle).
    val roomDays = content.days.filter { it.room == today.room }.sortedBy { it.build.step }
    val repaired = roomDays.count { it.day in state.builtDays }
    val roomDone = roomDays.all { it.day in state.builtDays }
    // Tapping the scene label flips the art: before the room is done it previews the finished room,
    // afterwards it looks back at the before scene (same state as the footer compare button).
    var flipped by remember(today.room, roomDone) { mutableStateOf(false) }
    val showAfter = roomDone != flipped
    val showBefore = roomDone && flipped
    val affordable = state.coins >= today.build.cost
    val context = LocalContext.current
    // Completion flourish: only when today's repair flips to done while this screen is open (not when
    // reopening an already finished day). Reduced motion skips it and every transition below snaps.
    var seenDone by remember(state.day) { mutableStateOf(done) }
    var celebrating by remember(state.day) { mutableStateOf(false) }
    val cardJelly = remember { JellyScale() }
    val badgeJelly = remember { JellyScale() }
    val sceneFiles = remember { runCatching { context.assets.list("scenes")?.toSet() }.getOrNull().orEmpty() }
    val cg = remember(today, sceneFiles) { repairCgFor(today, sceneFiles) }
    var cgShown by remember(state.day) { mutableStateOf(false) }
    LaunchedEffect(cg) { cg?.let { preloadScene(context, it.path) } }
    LaunchedEffect(done) {
        val justFinished = done && !seenDone
        seenDone = done
        if (!justFinished) return@LaunchedEffect
        if (motionEnabled) {
            celebrating = true
            launch { cardJelly.kick(.05f, -.06f) }
            launch { delay(260); badgeJelly.kick(.22f, .22f, Motion.NORMAL) }
            // The CG follows once the flourish has had its moment.
            delay(REPAIR_CELEBRATION_MS - 200L)
        }
        if (cg != null) cgShown = true
    }
    BackHandler(enabled = cgShown) { cgShown = false }
    val progress by animateFloatAsState(repaired.toFloat() / roomDays.size.coerceAtLeast(1),
        if (motionEnabled) tween(700, delayMillis = 120, easing = FastOutSlowInEasing) else snap(), label = "repairProgress")
    val taskColor by animateColorAsState(if (done) DemandSatisfied else Color(0xFFFFF0C7), if (motionEnabled) tween(Motion.SCENE) else snap(), label = "repairTaskColor")
    val swap: () -> ContentTransform = {
        if (!motionEnabled) EnterTransition.None togetherWith ExitTransition.None
        else (slideInVertically(tween(Motion.PANEL, 90, FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(Motion.PANEL, 90))) togetherWith
            (slideOutVertically(tween(Motion.NORMAL)) { -it / 2 } + fadeOut(tween(Motion.NORMAL)))
    }
    // Warm both scenes so the full-room before → after swap (and the outro that follows) never
    // starts on the placeholder colour.
    LaunchedEffect(today.room) {
        preloadScene(context, "rooms/room_${today.room}_before.webp")
        preloadScene(context, "rooms/room_${today.room}_after.webp")
    }
    // The page pads its own safe area so the CG below can cover the whole window, status bar included.
    Box(Modifier.fillMaxSize()) {
    GameBackground(Modifier.matchParentSize())
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().testTag("build_screen")) {
        val sceneWidth = maxWidth - 24.dp
        val scale = LocalDensity.current.fontScale
        val sheetMaxHeight = maxHeight * (if (scale > 1.2f) .61f else .51f)
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                GameSquareButton(Icons.AutoMirrored.Outlined.ArrowBack, "返回棋盘", Modifier.width(42.dp).height(48.dp).testTag("build_back"), Sfx.UI_BACK) { onNavigate("board") }
                Column(Modifier.weight(1f)) {
                    Text(roomName(today.room), fontSize = 18.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
                    Text("第${state.day}天 · 给旧屋一点新意", fontSize = 10.sp, lineHeight = 15.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                GamePanel(radius = 24.dp) {
                    Row(Modifier.padding(horizontal = 9.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        GameCoinIcon(size = 18.dp)
                        RollingNumber(state.coins, style = MaterialTheme.typography.labelLarge, color = Ink, fontWeight = FontWeight.Bold)
                    }
                }
            }
            var celebrationBreath by remember { mutableStateOf(0f) }
            GamePanel(Modifier.fillMaxWidth().weight(1f).testTag("repair_scene"), radius = 20.dp) {
                // Only the whole-room completion swaps art; individual steps keep the before scene.
                Crossfade(showAfter, Modifier.fillMaxSize().graphicsLayer {
                    // A soft breath of the whole picture while the flourish plays.
                    val b = 1f + .015f * celebrationBreath; scaleX = b; scaleY = b
                }, animationSpec = tween(if (!motionEnabled) 0 else 600), label = "repairScene") { after ->
                    SceneImage("rooms/room_${today.room}_${if (after) "after" else "before"}.webp", "${roomName(today.room)}修缮${if (after) "后" else "前"}",
                        Modifier.fillMaxSize().testTag(if (after) "repair_scene_after" else "repair_scene_before"), alignment = Alignment.TopCenter)
                }
                Surface({ flipped = !flipped }, Modifier.align(Alignment.TopStart).padding(9.dp).testTag("repair_scene_label")
                    .semantics { stateDescription = if (showAfter) "正在看修缮后" else "正在看修缮前" }, shape = RoundedCornerShape(8.dp), color = CardPaper.copy(alpha = .96f)) {
                    Row(Modifier.heightIn(min = 32.dp).padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(when { !showAfter -> "修缮前"; roomDone -> "${roomName(today.room)}已修好"; else -> "修好后" }, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Ink)
                        Icon(Icons.Outlined.SwapHoriz, "切换修缮前后", Modifier.size(14.dp), tint = Muted)
                    }
                }
                if (today.room == "porch" && today.build.step == 3 && !done) {
                    Canvas(Modifier.align(Alignment.TopStart).offset(x = sceneWidth * .62f, y = sceneWidth * .24f).size(28.dp).testTag("repair_target")
                        .semantics { contentDescription = "当前修缮位置：${today.build.name}" }) {
                        drawCircle(SelectionYellow, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
                    }
                }
                if (done && cg != null) {
                    Surface({ cgShown = true }, Modifier.align(Alignment.TopEnd).padding(9.dp).testTag("repair_cg_open"), shape = RoundedCornerShape(8.dp), color = CardPaper.copy(alpha = .96f)) {
                        Row(Modifier.heightIn(min = 32.dp).padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Outlined.Collections, null, Modifier.size(14.dp), tint = Muted)
                            Text("回看插画", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Ink)
                        }
                    }
                }
                if (celebrating) {
                    RepairCelebration(if (roomDone) "${roomName(today.room)}修好啦" else "修好一角", Modifier.matchParentSize(), { celebrationBreath = it }) { celebrating = false; celebrationBreath = 0f }
                }
                Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp), shape = RoundedCornerShape(8.dp), color = CardPaper.copy(alpha = .94f)) {
                    Text(when { !showAfter -> "老屋，等你慢慢修好。"; roomDone -> "每个角落，都有了家的样子。"; else -> "修好后会是这个样子，再加把劲。" }, Modifier.padding(horizontal = 9.dp, vertical = 6.dp), fontSize = 10.sp, lineHeight = 14.sp, color = Muted)
                }
            }
            GamePanel(Modifier.fillMaxWidth().heightIn(max = sheetMaxHeight).testTag("repair_panel"), radius = 20.dp) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${roomName(today.room)}焕新计划", Modifier.weight(1f), fontSize = 18.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$repaired/${roomDays.size}", Modifier.graphicsLayer { scaleX = badgeJelly.x.value; scaleY = badgeJelly.y.value }.background(DemandSatisfied, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp).testTag("repair_progress")
                            .semantics { stateDescription = "${roomName(today.room)}已完成${repaired}步，共${roomDays.size}步" }, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = Leaf)
                    }
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(7.dp), color = Color(0xFF93BC56), trackColor = Color(0xFFE9E6CE),
                        // One continuous bar: no M3 stop dot or split gap at 0/3.
                        gapSize = 0.dp, drawStopIndicator = {})
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        roomDays.forEach { step ->
                            val finished = step.day in state.builtDays
                            if (step.day == state.day) {
                                Surface(Modifier.fillMaxWidth().graphicsLayer { scaleX = cardJelly.x.value; scaleY = cardJelly.y.value }
                                    .testTag(if (done) "repair_finished_task" else "repair_current_task"), shape = RoundedCornerShape(12.dp), color = taskColor) {
                                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                        // The tool icon pops out and a tick pops in, a beat behind the card's colour change.
                                        AnimatedContent(done, transitionSpec = {
                                            if (!motionEnabled) EnterTransition.None togetherWith ExitTransition.None
                                            else (scaleIn(Motion.jellyX(Motion.PANEL), initialScale = .3f) + fadeIn(tween(Motion.QUICK, 120))) togetherWith
                                                (scaleOut(tween(Motion.QUICK), targetScale = .6f) + fadeOut(tween(Motion.QUICK)))
                                        }, label = "repairTaskIcon") { finishedNow ->
                                            if (finishedNow) Icon(Icons.Outlined.CheckCircle, "已完成", Modifier.size(30.dp), tint = Leaf)
                                            else Icon(if (today.room == "porch" && today.build.step == 3) Icons.Outlined.Lightbulb else Icons.Outlined.Handyman, null, Modifier.size(30.dp), tint = DarkWood)
                                        }
                                        AnimatedContent(done, Modifier.weight(1f), transitionSpec = { swap() }, label = "repairTaskText") { finishedNow ->
                                            Column(Modifier.fillMaxWidth()) {
                                                Text(if (finishedNow) "${today.build.name}，完成了" else today.build.name, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
                                                Text(when { finishedNow && roomDone -> "这间修好了，下一段故事等你开启。"; finishedNow -> "今天又修好一角，离新家更近了。"; !affordable -> "还差 ${today.build.cost - state.coins} 金币，完成订单后再来。"; else -> "慢慢修好，留住家的温度。" }, fontSize = 11.sp, lineHeight = 17.sp, color = Muted)
                                            }
                                        }
                                    }
                                }
                            } else {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(if (finished) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, if (finished) "已完成" else "待修缮", Modifier.size(16.dp), tint = if (finished) Leaf else Muted)
                                    Text(step.build.name, fontSize = 11.sp, lineHeight = 16.sp, color = if (finished) Leaf else Muted, maxLines = 2)
                                }
                            }
                        }
                    }
                    GamePrimaryButton({ if (done || !affordable) onNavigate("board") else onAction(GameAction.Build) }, Modifier.fillMaxWidth().testTag("build_pay"), done = done) { color ->
                        AnimatedContent(when { done -> "返回合成"; !affordable -> "去合成赚金币"; else -> "修缮 · ${today.build.cost}金币" }, transitionSpec = { swap() }, label = "repairButton") { GameButtonLabel(it, color) }
                    }
                    // The only remaining footer entry: compare after/before once the whole room is done.
                    if (roomDone) {
                        TextButton({ flipped = !flipped }, Modifier.fillMaxWidth().heightIn(min = 36.dp).testTag("repair_compare")) {
                            Text(if (showBefore) "重新看看修缮后" else "重新看看修缮前", fontSize = 12.sp, lineHeight = 17.sp, color = Muted)
                        }
                    }
                }
            }
        }
    }
    cg?.let { RepairCgOverlay(cgShown, it, "第${state.day}天 · ${today.build.name}") { cgShown = false } }
    }
    }
}

@Composable
private fun RepairCgOverlay(visible: Boolean, cg: RepairCg, caption: String, onDismiss: () -> Unit) {
    val motionEnabled = LocalMotionEnabled.current
    AnimatedVisibility(visible, Modifier.fillMaxSize(),
        enter = if (motionEnabled) fadeIn(tween(520)) else EnterTransition.None,
        exit = if (motionEnabled) fadeOut(tween(320)) else ExitTransition.None) {
        // Slow push-in on the art; snaps with reduced motion.
        val zoom = remember { Animatable(if (motionEnabled) 1.08f else 1f) }
        LaunchedEffect(Unit) { zoom.animateTo(1f, tween(5200, easing = FastOutSlowInEasing)) }
        RepairCgFrame(cg.headline, caption, Modifier
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "关闭插画", onClick = onDismiss)
            .testTag("repair_cg")) {
            val ambient = cg.ambient
            // The animated art runs its own slow camera, so it skips the still push-in.
            if (ambient != null) AmbientCg(ambient, it.testTag("repair_cg_ambient").semantics { contentDescription = cg.headline })
            else SceneImage(cg.path, cg.headline, it.graphicsLayer { scaleX = zoom.value; scaleY = zoom.value }, placeholder = Ink)
        }
    }
}

/** Full-window CG layout: the art (still or animated) with a bottom scrim, headline, caption and hint rising a beat later. */
@Composable
internal fun RepairCgFrame(headline: String, caption: String, modifier: Modifier = Modifier, art: @Composable (Modifier) -> Unit) {
    val motionEnabled = LocalMotionEnabled.current
    val rise = remember { Animatable(if (motionEnabled) 0f else 1f) }
    LaunchedEffect(Unit) { delay(280); rise.animateTo(1f, tween(Motion.SCENE, easing = FastOutSlowInEasing)) }
    Box(modifier.fillMaxSize().background(Ink)) {
        art(Modifier.fillMaxSize())
        Box(Modifier.fillMaxWidth().fillMaxHeight(.42f).align(Alignment.BottomCenter)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .66f)))))
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(horizontal = 28.dp, vertical = 30.dp)
            .graphicsLayer { alpha = rise.value; translationY = 20.dp.toPx() * (1f - rise.value) },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(headline, style = MaterialTheme.typography.headlineMedium, color = CardPaper, textAlign = TextAlign.Center)
            Text(caption, style = MaterialTheme.typography.bodyMedium, color = CardPaper.copy(alpha = .82f), textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text("轻触任意处继续", style = MaterialTheme.typography.labelMedium, color = CardPaper.copy(alpha = .62f))
        }
    }
}

/**
 * One-shot flourish over the repair scene: warm glow, a yellow ring, a burst of four-point stars
 * and a small badge. Drawn on top of the real art only; it never fakes an intermediate scene.
 */
@Composable
private fun RepairCelebration(badge: String, modifier: Modifier, onBreath: (Float) -> Unit, onFinished: () -> Unit) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        t.animateTo(1f, tween(REPAIR_CELEBRATION_MS, easing = LinearEasing)) { onBreath(sin(PI.toFloat() * min(value / .45f, 1f))) }
        onFinished()
    }
    val stars = remember { List(14) { i -> Triple(2f * PI.toFloat() * i / 14 + (i % 3 - 1) * .12f, .62f + (i * 37 % 10) / 22f, i % 3) } }
    Box(modifier.testTag("repair_celebration"), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val p = t.value
            val c = Offset(size.width / 2f, size.height * .45f)
            val span = min(size.width, size.height)
            // Warm wash that rises fast and lingers.
            val glow = sin(PI.toFloat() * min(p / .7f, 1f))
            if (glow > 0f) drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF3C4).copy(alpha = .55f * glow), Color.Transparent), c, span * .75f), span * .75f, c)
            // Expanding ring.
            val ring = (p / .45f).coerceIn(0f, 1f)
            if (ring < 1f) {
                val e = Motion.glideEase(ring)
                drawCircle(SelectionYellow.copy(alpha = 1f - ring), span * (.08f + .42f * e), c, style = Stroke(4.dp.toPx() * (1f - e) + .5f))
            }
            // Stars fly out, drift down slightly and fade.
            val sp = (p / .8f).coerceIn(0f, 1f)
            if (sp < 1f) {
                val travel = Motion.glideEase(sp)
                val alpha = (1f - sp * sp).coerceIn(0f, 1f)
                stars.forEach { (angle, reach, tone) ->
                    val d = span * .42f * reach * travel
                    val pos = Offset(c.x + cos(angle) * d, c.y + sin(angle) * d + span * .06f * sp * sp)
                    val color = when (tone) { 0 -> SelectionYellow; 1 -> Color(0xFFFFF7DD); else -> Wood }
                    drawFourPointStar(pos, (6f + 3f * tone).dp.toPx() * (1f - .4f * sp), color.copy(alpha = alpha))
                }
            }
        }
        // Badge: jelly-ish pop in, hold, then float up and fade.
        val p = t.value
        val appear = Motion.glideEase(((p - .08f) / .18f).coerceIn(0f, 1f))
        val overshoot = 1f + .12f * sin(PI.toFloat() * ((p - .08f) / .3f).coerceIn(0f, 1f))
        val leave = ((p - .78f) / .22f).coerceIn(0f, 1f)
        Surface(Modifier.offset(y = (-24).dp).graphicsLayer {
            val s = (.6f + .4f * appear) * overshoot; scaleX = s; scaleY = s
            alpha = appear * (1f - leave); translationY = -18.dp.toPx() * leave
        }, shape = RoundedCornerShape(50), color = CardPaper, shadowElevation = 2.dp) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp), tint = SelectionYellow)
                Text(badge, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            }
        }
    }
}

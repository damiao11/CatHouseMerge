package com.example.cathousemerge.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.cathousemerge.audio.LocalGameAudio
import com.example.cathousemerge.game.DialogueLine
import com.example.cathousemerge.game.DialogueScene
import com.example.cathousemerge.game.Sfx
import com.example.cathousemerge.game.SoundCues
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun DialogueOverlay(
    id: String,
    scene: DialogueScene,
    room: String,
    roomRepaired: Boolean,
    reducedMotion: Boolean,
    onSkip: (() -> Unit)? = null,
    onFinish: () -> Unit,
) {
    ProvideMotion(reducedMotion) {
    val motionEnabled = LocalMotionEnabled.current
    val audio = LocalGameAudio.current
    LaunchedEffect(id) { audio.play(Sfx.DIALOG_OPEN) }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val textStyle = TextStyle(fontFamily = BodyFont, fontSize = 20.sp, lineHeight = 32.sp, color = Ink)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val bodyWidthPx = with(density) { (maxWidth - 80.dp).roundToPx().coerceAtLeast(1) }
        // Page using the actual width and font scale, so no text is lost behind maxLines.
        val pages = remember(id, scene, bodyWidthPx, density.fontScale) {
            buildList {
                scene.lines.forEach { source ->
                    var remaining = source.text
                    while (remaining.isNotEmpty()) {
                        val layout = measurer.measure(remaining, textStyle, maxLines = 3, constraints = Constraints(maxWidth = bodyWidthPx))
                        val end = if (layout.hasVisualOverflow) layout.getLineEnd(layout.lineCount - 1).coerceAtLeast(1) else remaining.length
                        add(DialogueLine(source.who, remaining.take(end), source.mood))
                        remaining = remaining.drop(end)
                    }
                }
            }
        }
        var page by rememberSaveable(id, bodyWidthPx, density.fontScale) { mutableIntStateOf(0) }
        val line = pages.getOrNull(page) ?: return@BoxWithConstraints
        var visible by remember(id, page, bodyWidthPx, density.fontScale) { mutableIntStateOf(if (!motionEnabled) line.text.length else 0) }
        // Each cat meows once per scene, the first time it speaks.
        val catsHeard = remember(id) { mutableSetOf<String>() }
        LaunchedEffect(id, line.who) {
            if (catsHeard.add(line.who)) SoundCues.cat(line.who)?.let(audio::play)
        }
        LaunchedEffect(id, page, bodyWidthPx, motionEnabled) {
            if (!motionEnabled) {
                visible = line.text.length
            } else {
                while (visible < line.text.length) {
                    delay(33L)
                    visible = (visible + 1).coerceAtMost(line.text.length)
                    if (visible % 3 == 0) audio.play(Sfx.TEXT_BLIP)
                }
            }
        }

        // Card entrance (200ms slide from 16dp below + fade)
        val cardSlidePx = with(density) { 16.dp.toPx() }
        val cardOffsetY = remember(id) { Animatable(if (motionEnabled) cardSlidePx else 0f) }
        val cardAlpha = remember(id) { Animatable(if (motionEnabled) 0f else 1f) }
        LaunchedEffect(id, motionEnabled) {
            if (!motionEnabled) {
                cardOffsetY.snapTo(0f)
                cardAlpha.snapTo(1f)
            } else {
                launch { cardOffsetY.animateTo(0f, Motion.settle(Motion.NORMAL)) }
                launch { cardAlpha.animateTo(1f, Motion.glide(Motion.NORMAL)) }
            }
        }

        // Avatar entrance (180ms Jelly from 1.05 -> 1) and speaker switch (0.9 Jelly + ribbon slide 12dp)
        var lastSpeaker by remember(id) { mutableStateOf<String?>(null) }
        val avatarJelly = remember(id) { JellyScale(if (motionEnabled) 1.05f else 1f) }
        val ribbonSlidePx = with(density) { (-12).dp.toPx() }
        val nameSlideX = remember(id) { Animatable(0f) }
        val nameAlpha = remember(id) { Animatable(1f) }
        LaunchedEffect(id, line.who, motionEnabled) {
            val previous = lastSpeaker
            lastSpeaker = line.who
            if (!motionEnabled) {
                avatarJelly.snapToOne()
                nameSlideX.snapTo(0f)
                nameAlpha.snapTo(1f)
            } else if (previous == null) {
                avatarJelly.pop(1.05f, 1.05f, 180)
            } else if (previous != line.who) {
                launch { avatarJelly.pop(0.9f, 0.9f, Motion.NORMAL) }
                launch {
                    nameSlideX.snapTo(ribbonSlidePx)
                    nameSlideX.animateTo(0f, Motion.settle(Motion.NORMAL))
                }
                launch {
                    nameAlpha.snapTo(0f)
                    nameAlpha.animateTo(1f, Motion.glide(Motion.NORMAL))
                }
            }
        }

        val isLastPage = page == pages.lastIndex
        val bobOffsetDp = if (isLastPage && motionEnabled) {
            val bobTransition = rememberInfiniteTransition(label = "dialogueEndBob")
            bobTransition.animateFloat(
                initialValue = -2f,
                targetValue = 2f,
                animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
                label = "dialogueBob",
            ).value
        } else 0f

        val advance: () -> Unit = {
            if (visible < line.text.length) visible = line.text.length
            else if (page < pages.lastIndex) page++
            else onFinish()
        }
        val cardHeight = with(density) { 96.sp.toDp() } + 88.dp
        Box(Modifier.fillMaxSize().clickable(onClick = advance).testTag("dialogue_next")) {
            SceneImage("rooms/room_${room}_${if (roomRepaired) "after" else "before"}.webp", "当前房间", Modifier.fillMaxSize(), placeholder = Ink.copy(alpha = 0.9f))
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.60f)))
            // Art and scrim stay edge-to-edge; only the controls respect the system bars.
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                TextButton({ onSkip?.invoke() ?: onFinish() }, Modifier.align(Alignment.TopEnd).padding(12.dp).testTag("dialogue_skip")) {
                    Text("略过这段", color = CardPaper)
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
                        .height(cardHeight + 112.dp)
                        .graphicsLayer {
                            translationY = cardOffsetY.value
                            alpha = cardAlpha.value
                        },
                ) {
                    Surface(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(cardHeight)
                            .shadow(12.dp, RoundedCornerShape(24.dp), ambientColor = Ink.copy(alpha = 0.18f), spotColor = Ink.copy(alpha = 0.18f))
                            .testTag("dialogue_card"),
                        color = CardPaper, shape = RoundedCornerShape(24.dp), border = BorderStroke(4.dp, Wood),
                    ) {
                        Box {
                            Text(line.text.take(visible), Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 32.dp)
                                .testTag("dialogue_text"), style = textStyle, maxLines = 3)
                            IconButton(advance, Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 4.dp)
                                .size(48.dp).testTag("dialogue_advance")) {
                                Icon(
                                    if (isLastPage) Icons.Outlined.ArrowDropDown else Icons.Outlined.FastForward,
                                    if (visible < line.text.length) "显示完整对话" else if (isLastPage) "结束对话" else "下一句",
                                    Modifier.size(24.dp).graphicsLayer {
                                        translationY = with(density) { bobOffsetDp.dp.toPx() }
                                    },
                                    tint = DarkWood,
                                )
                            }
                        }
                    }
                    Crossfade(
                        targetState = line.who to line.mood,
                        animationSpec = if (motionEnabled) Motion.glide(Motion.NORMAL) else tween(0),
                        label = "dialogueSpeakerAvatar",
                    ) { (who, mood) ->
                        if (who != "narrator" && who != "player") {
                            val asset = if (mood != null) "cat_${who}_$mood" else "cat_$who"
                            GameImage(
                                asset,
                                catName(who),
                                Modifier
                                    .offset(x = 8.dp)
                                    .size(128.dp)
                                    .graphicsLayer {
                                        scaleX = avatarJelly.x.value
                                        scaleY = avatarJelly.y.value
                                    }
                                    .testTag("dialogue_avatar"),
                            )
                        }
                    }
                    val ribbon = remember { GenericShape { size, _ ->
                        moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width - size.height * 0.25f, size.height / 2)
                        lineTo(size.width, size.height); lineTo(0f, size.height); close()
                    } }
                    Surface(
                        Modifier
                            .offset(x = (-4).dp, y = 92.dp)
                            .graphicsLayer {
                                translationX = nameSlideX.value
                                alpha = nameAlpha.value
                            }
                            .testTag("dialogue_name"),
                        color = Color(0xFF7FA05A),
                        shape = ribbon,
                    ) {
                        Text(catName(line.who), Modifier.padding(horizontal = 24.dp, vertical = 7.dp), fontFamily = BodyFont,
                            fontSize = 18.sp, color = Color.White)
                    }
                }
            }
        }
    }
    }
}

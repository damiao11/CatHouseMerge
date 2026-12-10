package com.example.cathousemerge.ui

import com.example.cathousemerge.game.Sfx
import com.example.cathousemerge.audio.LocalGameAudio
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.example.cathousemerge.game.*

internal val BoardBlue = Color(0xFF91C2D0)
internal val BoardCell = Color(0xFFE5EFF0)
internal val ReadyGreen = Color(0xFFBFE584)
internal val ReadyOutline = Color(0xFF71913E)
internal val SelectionYellow = Color(0xFFE69B22)

/** The approved cream surface, caramel outline and slightly deeper lower edge. */
@Composable
internal fun GamePanel(
    modifier: Modifier = Modifier,
    color: Color = CardPaper,
    radius: Dp = 16.dp,
    interactionSource: InteractionSource? = null,
    pressEnabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val innerRadius = (radius - 2.dp).coerceAtLeast(0.dp)
    if (interactionSource == null) {
        Box(modifier.background(DarkWood, RoundedCornerShape(radius))
            .padding(start = 2.dp, top = 2.dp, end = 2.dp, bottom = 4.dp)
            .clip(RoundedCornerShape(innerRadius)).background(color), content = content)
    } else {
        val pm = rememberPressMotion(interactionSource, pressEnabled)
        Layout(
            modifier = modifier
                .graphicsLayer {
                    scaleX = pm.scale.value
                    scaleY = pm.scale.value
                }
                .drawBehind {
                    val stroke = 2.dp.toPx()
                    val bottomLip = 4.dp.toPx()
                    val topShift = stroke * pm.depth.value
                    val outerRadiusPx = radius.toPx()
                    val innerRadiusPx = innerRadius.toPx()
                    drawRoundRect(
                        color = DarkWood,
                        topLeft = Offset(0f, topShift),
                        size = Size(size.width, (size.height - topShift).coerceAtLeast(0f)),
                        cornerRadius = CornerRadius(outerRadiusPx, outerRadiusPx),
                    )
                    val innerW = (size.width - stroke * 2f).coerceAtLeast(0f)
                    val innerH = (size.height - stroke - bottomLip).coerceAtLeast(0f)
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(stroke, stroke + topShift),
                        size = Size(innerW, innerH),
                        cornerRadius = CornerRadius(innerRadiusPx, innerRadiusPx),
                    )
                    if (!pm.motionEnabled && pm.pressed) {
                        drawRoundRect(
                            color = Ink.copy(alpha = 0.08f),
                            topLeft = Offset(stroke, stroke + topShift),
                            size = Size(innerW, innerH),
                            cornerRadius = CornerRadius(innerRadiusPx, innerRadiusPx),
                        )
                    }
                }
                .padding(start = 2.dp, top = 2.dp, end = 2.dp, bottom = 4.dp),
            content = {
                Box(
                    Modifier
                        .graphicsLayer { translationY = 2.dp.toPx() * pm.depth.value }
                        .clip(RoundedCornerShape(innerRadius)),
                    content = content,
                )
            },
        ) { measurables, constraints ->
            val placeable = measurables[0].measure(constraints)
            layout(placeable.width, placeable.height) {
                placeable.placeRelative(0, 0)
            }
        }
    }
}

@Composable
internal fun GameCoin(value: Int, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        GameCoinIcon(size = size)
        Text(value.toString(), color = Ink, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
internal fun GameCoinIcon(modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Box(modifier.size(size).background(Wood, CircleShape).border(1.5.dp, DarkWood, CircleShape), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Pets, contentDescription = null, modifier = Modifier.size(size * 0.60f), tint = Ink)
    }
}

@Composable
internal fun GameSquareButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, sound: Sfx = Sfx.UI_TAP, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val audio = LocalGameAudio.current
    Box(
        modifier
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClickLabel = label) { audio.play(sound); onClick() }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        GamePanel(Modifier.fillMaxWidth().height(40.dp), radius = 12.dp, interactionSource = interactionSource) {
            Icon(icon, null, Modifier.align(Alignment.Center).size(21.dp), tint = Ink)
        }
    }
}

/** Same back square as `build_back` plus a single-line title and an optional pill on the right. */
@Composable
internal fun GamePageHeader(title: String, onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        GameSquareButton(Icons.AutoMirrored.Outlined.ArrowBack, "返回", Modifier.width(42.dp).height(48.dp), Sfx.UI_BACK, onBack)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (trailing != null) {
            GamePanel(radius = 24.dp) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 5.dp), contentAlignment = Alignment.Center) { trailing() }
            }
        }
    }
}

@Composable
internal fun GamePrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, done: Boolean = false, enabled: Boolean = true) {
    GamePrimaryButton(onClick, modifier, done, enabled) { color -> GameButtonLabel(text, color) }
}

/** Primary button with its own content row, e.g. a label plus a coin price. The lambda receives the text colour. */
@Composable
internal fun GamePrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    done: Boolean = false,
    enabled: Boolean = true,
    content: @Composable RowScope.(contentColor: Color) -> Unit,
) {
    val baseColor = when {
        !enabled -> Line
        done -> ReadyGreen
        else -> Wood
    }
    val textColor = when {
        !enabled -> Muted
        done -> Leaf
        else -> Ink
    }
    // Glide between wood / green / disabled so a state change (e.g. repair done) does not snap.
    val motion = LocalMotionEnabled.current
    val animatedBase by animateColorAsState(baseColor, if (motion) Motion.glide(Motion.SCENE) else snap(), label = "primaryButtonColor")
    val animatedText by animateColorAsState(textColor, if (motion) Motion.glide(Motion.SCENE) else snap(), label = "primaryButtonText")
    GameButtonSurface(onClick, modifier, enabled, animatedBase) { content(animatedText) }
}

@Composable
internal fun GameSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    textColor: Color = Ink,
) {
    GameSecondaryButton(onClick, modifier, enabled, textColor) { color ->
        if (leadingIcon != null) Icon(leadingIcon, null, Modifier.size(18.dp), tint = color)
        GameButtonLabel(text, color)
    }
}

/** Secondary button with its own content row. The lambda receives the text colour (Muted when disabled). */
@Composable
internal fun GameSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textColor: Color = Ink,
    content: @Composable RowScope.(contentColor: Color) -> Unit,
) {
    val contentColor = if (enabled) textColor else Muted
    GameButtonSurface(onClick, modifier, enabled, CardPaper) { content(contentColor) }
}

@Composable
private fun GameButtonSurface(onClick: () -> Unit, modifier: Modifier, enabled: Boolean, color: Color, content: @Composable RowScope.() -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val audio = LocalGameAudio.current
    GamePanel(
        modifier.heightIn(min = 48.dp).clickable(interactionSource = interactionSource, indication = null, enabled = enabled, role = Role.Button) {
            audio.play(Sfx.UI_TAP)
            onClick()
        },
        color = color,
        radius = 14.dp,
        interactionSource = interactionSource,
        pressEnabled = enabled,
    ) {
        Row(Modifier.align(Alignment.Center).padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
internal fun GameButtonLabel(text: String, color: Color) {
    Text(text, color = color, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun gameSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = CardPaper,
    checkedTrackColor = Wood,
    checkedBorderColor = DarkWood,
    uncheckedThumbColor = CardPaper,
    uncheckedTrackColor = Line,
    uncheckedBorderColor = DarkWood,
)

@Composable
internal fun gameSliderColors(): SliderColors = SliderDefaults.colors(
    thumbColor = DarkWood,
    activeTrackColor = Wood,
    inactiveTrackColor = Line,
)

/**
 * Cream panel dialog: title, scrollable body, then confirm (and optional dismiss) buttons.
 * Pass `Modifier.fillMaxWidth()` on the buttons so both slots share the row evenly.
 * Remains mounted during exit transition when motion is enabled.
 */
@Composable
internal fun GameDialog(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    content: @Composable ColumnScope.() -> Unit,
    confirm: @Composable () -> Unit,
    dismiss: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
) {
    val motionEnabled = LocalMotionEnabled.current
    val audio = LocalGameAudio.current
    // Paper sounds only on a real open/close, not when the dialog first composes hidden.
    var heardVisible by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible != heardVisible) audio.play(if (visible) Sfx.UI_PANEL_OPEN else Sfx.UI_PANEL_CLOSE)
        heardVisible = visible
    }
    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = visible
    val shouldMount = if (!motionEnabled) visible else (visibleState.currentState || visibleState.targetState || !visibleState.isIdle)
    if (!shouldMount) return

    val transition = rememberTransition(visibleState, label = "gameDialog")
    val scrimAlpha by transition.animateFloat(
        transitionSpec = {
            when {
                !motionEnabled -> snap()
                targetState -> Motion.glide(Motion.NORMAL)
                else -> Motion.glide(Motion.QUICK)
            }
        },
        label = "dialogScrim",
    ) { shown -> if (shown) 0.40f else 0f }
    val panelAlpha by transition.animateFloat(
        transitionSpec = {
            when {
                !motionEnabled -> snap()
                targetState -> Motion.glide(Motion.NORMAL)
                else -> Motion.glide(Motion.QUICK)
            }
        },
        label = "dialogAlpha",
    ) { shown -> if (shown) 1f else 0f }
    val panelScale by transition.animateFloat(
        transitionSpec = {
            when {
                !motionEnabled -> snap()
                targetState -> Motion.settle(Motion.PANEL)
                else -> Motion.glide(Motion.QUICK)
            }
        },
        label = "dialogScale",
    ) { shown -> if (shown) 1f else if (visible) 0.90f else 0.95f }

    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { dialogWindow?.setDimAmount(0f) }
        Box(Modifier.fillMaxSize()) {
            // Keeping the window-filling layout bounded means long bodies scroll instead of overflowing;
            // an explicit scrim restores the tap-outside-to-dismiss behaviour of the old dialogs.
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind { drawRect(Color.Black.copy(alpha = if (motionEnabled) scrimAlpha else 0.40f)) }
                    .pointerInput(Unit) { detectTapGestures { onDismissRequest() } },
            )
            Box(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 32.dp), contentAlignment = Alignment.Center) {
                GamePanel(
                    Modifier
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .graphicsLayer {
                            if (motionEnabled) {
                                scaleX = panelScale
                                scaleY = panelScale
                                alpha = panelAlpha
                            }
                        }
                        .pointerInput(Unit) { detectTapGestures { } },
                    radius = 20.dp,
                ) {
                    Column(Modifier.padding(20.dp)) {
                        if (icon != null) {
                            Box(Modifier.fillMaxWidth().padding(bottom = 12.dp), contentAlignment = Alignment.Center) { icon() }
                        }
                        Text(title, style = MaterialTheme.typography.titleLarge, color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(12.dp))
                        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
                        Spacer(Modifier.height(18.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (dismiss != null) {
                                Box(Modifier.weight(1f)) { confirm() }
                                Box(Modifier.weight(1f)) { dismiss() }
                            } else {
                                Box(Modifier.fillMaxWidth()) { confirm() }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun GameBackground(modifier: Modifier = Modifier) {
    Box(modifier.background(Paper)) {
        Icon(Icons.Outlined.Pets, null, Modifier.align(Alignment.TopStart).padding(start = 76.dp, top = 5.dp).size(22.dp), tint = Leaf.copy(alpha = .08f))
        Icon(Icons.Outlined.Pets, null, Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(21.dp), tint = Leaf.copy(alpha = .07f))
        Icon(Icons.Outlined.Pets, null, Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 5.dp).size(18.dp), tint = Leaf.copy(alpha = .08f))
    }
}

internal fun itemDescription(piece: Piece, content: GameContent): String = when {
    piece.kind == PieceKind.GENERATOR -> "点击产出材料，拖动可调整位置。"
    piece.itemId == "metal_1" -> "把松动的木件重新钉牢。"
    piece.itemId == "wood_3" -> "平整结实，适合修补旧屋。"
    piece.itemId == "wood_4" -> "收好零碎，也收好生活。"
    piece.itemId == "light_3" -> "一盏暖灯，照亮安静的角落。"
    piece.itemId == "relic_4" -> "停住的指针，藏着一段旧时光。"
    piece.chain == "wood" -> "结实的木料，慢慢修好旧屋。"
    piece.chain == "metal" -> "小小零件，让连接更牢靠。"
    piece.chain == "fabric" -> "柔软的织物，给房间添点温暖。"
    piece.chain == "light" -> "留一盏暖灯，等猫咪回家。"
    piece.chain == "ceramic" -> "细细打磨，把日常过得精致。"
    piece.chain == "plant" -> "一抹新绿，让窗边有了生机。"
    else -> "旧物里的故事，等你慢慢发现。"
}

internal fun isMaxLevel(piece: Piece, content: GameContent): Boolean =
    piece.kind == PieceKind.ITEM && piece.level == content.chainById[piece.chain]?.itemIds?.size

@Composable
internal fun MaxLevelCrown(modifier: Modifier = Modifier, size: Dp) {
    Box(
        modifier.size(size).background(CardPaper, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * 0.78f)) {
            val w = this.size.width
            val h = this.size.height
            val crown = Path().apply {
                moveTo(w * 0.12f, h * 0.72f)
                lineTo(w * 0.08f, h * 0.28f)
                lineTo(w * 0.34f, h * 0.50f)
                lineTo(w * 0.50f, h * 0.16f)
                lineTo(w * 0.66f, h * 0.50f)
                lineTo(w * 0.92f, h * 0.28f)
                lineTo(w * 0.88f, h * 0.72f)
                close()
            }
            drawPath(crown, Wood)
            drawPath(crown, DarkWood, style = Stroke(1.dp.toPx(), join = StrokeJoin.Round))
            drawLine(
                color = DarkWood,
                start = Offset(w * 0.12f, h * 0.86f),
                end = Offset(w * 0.88f, h * 0.86f),
                strokeWidth = 1.2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

package com.example.cathousemerge.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.cathousemerge.game.GameSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI

internal object Motion {
    const val QUICK = 90
    const val NORMAL = 200
    const val PANEL = 280
    const val SCENE = 420

    private fun stiffness(ms: Int): Float {
        val w = 2f * PI.toFloat() / (ms / 1000f)
        return w * w
    }

    /** Position & size: light magnetic snap. */
    fun <T> settle(ms: Int = PANEL): SpringSpec<T> =
        spring(dampingRatio = 0.75f, stiffness = stiffness(ms))

    /** Color & alpha: critically damped, never overshoots. */
    fun <T> glide(ms: Int = NORMAL): SpringSpec<T> =
        spring(dampingRatio = 1f, stiffness = stiffness(ms))

    /** Jelly bounce; Y uses 0.7x stiffness so horizontal and vertical wobble are staggered. */
    fun jellyX(ms: Int = PANEL): SpringSpec<Float> =
        spring(dampingRatio = 0.45f, stiffness = stiffness(ms))

    fun jellyY(ms: Int = PANEL): SpringSpec<Float> =
        spring(dampingRatio = 0.5f, stiffness = stiffness(ms) * 0.7f)

    /** 3-cycle horizontal shake (~300ms). */
    fun shake(): SpringSpec<Float> =
        spring(dampingRatio = 0.3f, stiffness = 4300f)

    /** Cubic ease-out for frame-clock driven arcs & rings. */
    fun glideEase(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        val inv = 1f - c
        return 1f - inv * inv * inv
    }

    fun smoothstep(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }
}

/** Effective motion state: false whenever either in-app reducedMotion or system animation-off is active. */
internal val LocalMotionEnabled = staticCompositionLocalOf { true }

private fun readSystemMotionEnabled(context: Context): Boolean =
    runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    }.getOrDefault(true)

@Composable
internal fun rememberSystemMotionEnabled(): Boolean {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var systemEnabled by remember(context) { mutableStateOf(readSystemMotionEnabled(context)) }
    DisposableEffect(lifecycleOwner, context) {
        systemEnabled = readSystemMotionEnabled(context)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                systemEnabled = readSystemMotionEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return systemEnabled
}

@Composable
internal fun ProvideMotion(settings: GameSettings, content: @Composable () -> Unit) {
    ProvideMotion(reducedMotion = settings.reducedMotion, content = content)
}

@Composable
internal fun ProvideMotion(reducedMotion: Boolean, content: @Composable () -> Unit) {
    val systemEnabled = rememberSystemMotionEnabled()
    CompositionLocalProvider(LocalMotionEnabled provides (!reducedMotion && systemEnabled), content = content)
}

@Stable
internal class JellyScale(initial: Float = 1f) {
    val x = Animatable(initial)
    val y = Animatable(initial)

    suspend fun pop(sx: Float, sy: Float, ms: Int = Motion.PANEL) = coroutineScope {
        x.snapTo(sx)
        y.snapTo(sy)
        launch { x.animateTo(1f, Motion.jellyX(ms)) }
        launch { y.animateTo(1f, Motion.jellyY(ms)) }
    }

    suspend fun animateToOne(ms: Int = Motion.PANEL) = coroutineScope {
        launch { x.animateTo(1f, Motion.jellyX(ms)) }
        launch { y.animateTo(1f, Motion.jellyY(ms)) }
    }

    suspend fun snapToOne() = coroutineScope {
        launch { x.snapTo(1f) }
        launch { y.snapTo(1f) }
    }
}

@Stable
internal class PressMotion {
    val scale = Animatable(1f)
    val depth = Animatable(0f)
    var pressed by mutableStateOf(false)
    var motionEnabled by mutableStateOf(true)
}

@Composable
internal fun rememberPressMotion(interactionSource: InteractionSource, enabled: Boolean = true): PressMotion {
    val pressed by interactionSource.collectIsPressedAsState()
    val motionEnabled = LocalMotionEnabled.current
    val state = remember { PressMotion() }
    var hadPress by remember { mutableStateOf(false) }
    state.pressed = pressed && enabled
    state.motionEnabled = motionEnabled
    LaunchedEffect(pressed, enabled, motionEnabled) {
        if (!motionEnabled || !enabled) {
            hadPress = false
            state.scale.snapTo(1f)
            state.depth.snapTo(0f)
        } else if (pressed) {
            hadPress = true
            coroutineScope {
                launch { state.scale.animateTo(0.97f, Motion.settle(Motion.QUICK)) }
                launch { state.depth.animateTo(1f, Motion.settle(Motion.QUICK)) }
            }
        } else if (hadPress) {
            hadPress = false
            coroutineScope {
                launch { state.scale.animateTo(1f, Motion.jellyX(Motion.NORMAL), initialVelocity = 1.8f) }
                launch { state.depth.animateTo(0f, Motion.settle(Motion.QUICK)) }
            }
        }
    }
    return state
}

internal fun Modifier.pressable(interactionSource: InteractionSource, enabled: Boolean = true): Modifier =
    this.then(PressableElement(interactionSource, enabled))

private data class PressableElement(
    val interactionSource: InteractionSource,
    val enabled: Boolean,
) : ModifierNodeElement<PressableNode>() {
    override fun create(): PressableNode = PressableNode(interactionSource, enabled)

    override fun update(node: PressableNode) {
        node.update(interactionSource, enabled)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "pressable"
        properties["enabled"] = enabled
    }
}

private class PressableNode(
    private var interactionSource: InteractionSource,
    private var enabled: Boolean,
) : Modifier.Node(), CompositionLocalConsumerModifierNode, LayoutModifierNode, DrawModifierNode {
    private val scale = Animatable(1f)
    private val depth = Animatable(0f)
    private var isPressed = false
    private var collectJob: Job? = null
    private var animJob: Job? = null

    override fun onAttach() {
        restartCollection()
    }

    override fun onDetach() {
        collectJob?.cancel()
        animJob?.cancel()
    }

    fun update(interactionSource: InteractionSource, enabled: Boolean) {
        val sourceChanged = this.interactionSource !== interactionSource
        this.interactionSource = interactionSource
        this.enabled = enabled
        if (!enabled && isPressed) {
            isPressed = false
            animatePressState(pressed = false)
        }
        if (sourceChanged && isAttached) {
            restartCollection()
        }
    }

    private fun restartCollection() {
        collectJob?.cancel()
        collectJob = coroutineScope.launch {
            val activePresses = mutableSetOf<PressInteraction.Press>()
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> activePresses += interaction
                    is PressInteraction.Release -> activePresses -= interaction.press
                    is PressInteraction.Cancel -> activePresses -= interaction.press
                }
                val nowPressed = enabled && activePresses.isNotEmpty()
                if (nowPressed != isPressed) {
                    isPressed = nowPressed
                    animatePressState(nowPressed)
                }
            }
        }
    }

    private fun animatePressState(pressed: Boolean) {
        val motionEnabled = currentValueOf(LocalMotionEnabled)
        invalidateDraw()
        animJob?.cancel()
        animJob = coroutineScope.launch {
            if (!motionEnabled || !enabled) {
                scale.snapTo(1f)
                depth.snapTo(0f)
            } else if (pressed) {
                launch { scale.animateTo(0.97f, Motion.settle(Motion.QUICK)) }
                launch { depth.animateTo(1f, Motion.settle(Motion.QUICK)) }
            } else {
                launch { scale.animateTo(1f, Motion.jellyX(Motion.NORMAL), initialVelocity = 1.8f) }
                launch { depth.animateTo(0f, Motion.settle(Motion.QUICK)) }
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                scaleX = scale.value
                scaleY = scale.value
                translationY = depth.value * 2.dp.toPx()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (isPressed && !currentValueOf(LocalMotionEnabled)) {
            drawRect(Ink.copy(alpha = 0.08f))
        }
    }
}

@Composable
internal fun RollingNumber(
    value: Int,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
) {
    val motionEnabled = LocalMotionEnabled.current
    val tnumStyle = style.copy(fontFeatureSettings = "tnum")
    if (!motionEnabled) {
        Text(
            text = value.toString(),
            modifier = modifier,
            style = tnumStyle,
            color = color,
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = fontWeight,
            maxLines = 1,
            softWrap = false,
        )
    } else {
        AnimatedContent(
            targetState = value,
            modifier = modifier.animateContentSize(Motion.settle(Motion.PANEL)),
            transitionSpec = {
                val spec = Motion.settle<androidx.compose.ui.unit.IntOffset>(Motion.PANEL)
                val enterFade = fadeIn(Motion.glide(Motion.NORMAL))
                val exitFade = fadeOut(Motion.glide(Motion.QUICK))
                val transform = when {
                    targetState > initialState ->
                        (slideInVertically(spec) { it } + enterFade) togetherWith (slideOutVertically(spec) { -it } + exitFade)
                    targetState < initialState ->
                        (slideInVertically(spec) { -it } + enterFade) togetherWith (slideOutVertically(spec) { it } + exitFade)
                    else -> EnterTransition.None togetherWith ExitTransition.None
                }
                transform using SizeTransform(clip = true)
            },
            label = "rollingNumber",
        ) { target ->
            Text(
                text = target.toString(),
                style = tnumStyle,
                color = color,
                fontSize = fontSize,
                lineHeight = lineHeight,
                fontWeight = fontWeight,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

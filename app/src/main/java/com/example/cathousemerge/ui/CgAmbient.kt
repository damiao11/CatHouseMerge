package com.example.cathousemerge.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/*
 * Animated CG: an existing watercolour (room "after" art or chapter illustration) with code-drawn
 * life on top — flickering lamps, breathing window light, light shafts, dust, drifting leaves or
 * petals, fireflies, steam — and a slow camera push. Each picture gets one [AmbientSpec]; every
 * position is normalised to the 1080×1920 source art and every radius / width to the drawn image
 * width. One frame clock is read inside draw, so frames redraw without recomposing. With reduced
 * motion the picture renders a single still.
 */

/** A soft light. [flicker] 0 = steady daylight that slowly breathes, 1 = a lively lamp. [squash] < 1 flattens it into a floor pool. */
internal class Glow(val at: Offset, val radius: Float, val color: Color, val strength: Float, val flicker: Float = 0f, val core: Boolean = false, val squash: Float = 1f)

/** A slanted band of light from [top] to [bottom]. */
internal class Shaft(val top: Offset, val bottom: Offset, val width: Float, val alpha: Float = .06f)

/** Dust (or pollen) drifting up through [area]; brighter near [hotspot] if given. */
internal class Motes(val area: Rect, val count: Int, val hotspot: Offset? = null, val color: Color = Color(0xFFFFF4D6), val speed: Float = 1f)

/** Leaves or petals falling through [xRange] from [yFrom] to [yTo], drifting by [wind] across their fall. */
internal class Drift(val xRange: ClosedFloatingPointRange<Float>, val yFrom: Float, val yTo: Float, val count: Int, val colors: List<Color>, val size: Float = .018f, val wind: Float = -.06f, val petals: Boolean = false)

/** Blinking fireflies wandering inside [area]. */
internal class Fireflies(val area: Rect, val count: Int)

/** Wisps of steam rising from [from]. */
internal class Steam(val from: Offset, val height: Float, val width: Float)

/**
 * [closeUp] > 1 frames a detail: the camera starts that much tighter, centred on [focus], and only
 * eases in a little further; at 1 the whole picture fills the screen and pushes toward [focus].
 */
internal data class AmbientSpec(
    val path: String,
    val focus: Offset,
    val push: Float = .07f,
    val closeUp: Float = 1f,
    val glows: List<Glow> = emptyList(),
    val shafts: List<Shaft> = emptyList(),
    val motes: List<Motes> = emptyList(),
    val drift: Drift? = null,
    val fireflies: Fireflies? = null,
    val steam: Steam? = null,
)

private val LampWarm = Color(0xFFFFD98A)
private val Daylight = Color(0xFFFFF1C9)
private val LeafTones = listOf(Color(0xFF9DB46E), Color(0xFFD9A15B), Color(0xFF7FA05A), Color(0xFFE2703A))
private val PetalTones = listOf(Color(0xFFE2703A), Color(0xFFE88A6A), Color(0xFFF2B19A), Color(0xFFD65A3C))

/** Night porch glows shared by the "lights on" chapter art and the ending (same house, same lamp). */
private val NightHouseGlows = listOf(
    Glow(Offset(.51f, .43f), .3f, LampWarm, .6f, flicker = 1f, core = true),
    Glow(Offset(.33f, .47f), .14f, LampWarm, .35f, flicker = .3f),
    Glow(Offset(.6f, .46f), .16f, LampWarm, .35f, flicker = .3f),
    Glow(Offset(.93f, .45f), .1f, LampWarm, .3f, flicker = .3f),
    Glow(Offset(.45f, .8f), .38f, LampWarm, .22f, flicker = 1f, squash = .3f),
)

/** The animated layer for each picture that has one, keyed by asset path. */
internal val AmbientSpecs: Map<String, AmbientSpec> = listOf(
    // Day 3 · porch: the new lantern, light through the garden opening, leaves past the railing.
    AmbientSpec("rooms/room_porch_after.webp", Offset(.6f, .34f),
        glows = listOf(Glow(Offset(.655f, .235f), .3f, LampWarm, .55f, flicker = 1f, core = true), Glow(Offset(.6f, .8f), .42f, LampWarm, .3f, flicker = 1f, squash = .32f)),
        shafts = List(3) { i -> Shaft(Offset(.62f + i * .1f, .28f), Offset(.38f + i * .12f, .9f), .05f + .02f * i) },
        motes = listOf(Motes(Rect(.42f, .18f, .92f, .78f), 42, hotspot = Offset(.655f, .235f))),
        drift = Drift(.55f..0.85f, .27f, .76f, 5, LeafTones)),
    // Day 6 · the door closes again: daylight through the doorway, its patch on the floor, a calico peeking.
    AmbientSpec("scenes/scene_door.webp", Offset(.55f, .6f),
        glows = listOf(Glow(Offset(.6f, .45f), .45f, Daylight, .4f), Glow(Offset(.62f, .88f), .36f, Color(0xFFFFC98A), .3f, squash = .35f)),
        shafts = listOf(Shaft(Offset(.6f, .2f), Offset(.55f, .95f), .12f, .07f), Shaft(Offset(.66f, .22f), Offset(.72f, .95f), .07f, .05f)),
        motes = listOf(Motes(Rect(.45f, .18f, .78f, .9f), 34, hotspot = Offset(.6f, .45f))),
        drift = Drift(.52f..0.66f, .35f, .7f, 3, LeafTones, size = .014f, wind = -.03f)),
    // Day 9 · living room: window light falling across the sofa onto the rug.
    AmbientSpec("rooms/room_living_after.webp", Offset(.5f, .45f),
        glows = listOf(Glow(Offset(.5f, .3f), .42f, Daylight, .4f), Glow(Offset(.52f, .78f), .42f, Color(0xFFFFD9A0), .22f, squash = .32f)),
        shafts = List(3) { i -> Shaft(Offset(.42f + i * .08f, .22f), Offset(.3f + i * .18f, .85f), .06f + .015f * i) },
        motes = listOf(Motes(Rect(.3f, .2f, .75f, .85f), 40, hotspot = Offset(.5f, .3f)))),
    // Day 12 · lights on: the porch lamp and windows at night, fireflies in the shrubs.
    AmbientSpec("scenes/scene_lights.webp", Offset(.5f, .55f),
        glows = NightHouseGlows,
        motes = listOf(Motes(Rect(.4f, .35f, .62f, .6f), 14, hotspot = Offset(.51f, .43f), speed = .6f)),
        fireflies = Fireflies(Rect(.04f, .55f, .96f, .92f), 16)),
    // Day 15 · kitchen: the window's slanted light and steam from the pot on the stove.
    AmbientSpec("rooms/room_kitchen_after.webp", Offset(.48f, .45f),
        glows = listOf(Glow(Offset(.22f, .3f), .34f, Daylight, .45f), Glow(Offset(.45f, .78f), .4f, Color(0xFFFFD9A0), .2f, squash = .3f)),
        shafts = listOf(Shaft(Offset(.2f, .25f), Offset(.48f, .85f), .1f, .07f), Shaft(Offset(.28f, .26f), Offset(.62f, .82f), .06f, .05f)),
        motes = listOf(Motes(Rect(.15f, .25f, .65f, .85f), 32, hotspot = Offset(.22f, .3f))),
        steam = Steam(Offset(.29f, .47f), .2f, .05f)),
    // Day 18 · the yard blooms: soft sun, rose petals and leaves on the breeze, pollen.
    AmbientSpec("scenes/scene_garden.webp", Offset(.55f, .6f),
        glows = listOf(Glow(Offset(.2f, .12f), .6f, Daylight, .4f)),
        motes = listOf(Motes(Rect(.05f, .3f, .95f, .9f), 30, color = Color(0xFFFFF0B8), speed = .6f)),
        drift = Drift(.2f..1.0f, .05f, .95f, 14, PetalTones + LeafTones.take(2), size = .016f, wind = -.25f, petals = true)),
    // Room "after" art that is otherwise only seen in close-ups (their full-room day is chapter art).
    AmbientSpec("rooms/room_entry_after.webp", Offset(.4f, .45f),
        glows = listOf(Glow(Offset(.3f, .3f), .5f, Daylight, .3f), Glow(Offset(.38f, .48f), .05f, Color(0xFFFFE7A0), .5f, flicker = .4f, core = true)),
        shafts = listOf(Shaft(Offset(.15f, .1f), Offset(.45f, .9f), .1f, .05f)),
        motes = listOf(Motes(Rect(.1f, .15f, .8f, .9f), 30))),
    AmbientSpec("rooms/room_bedroom_after.webp", Offset(.5f, .4f),
        glows = listOf(Glow(Offset(.37f, .19f), .14f, LampWarm, .5f, flicker = .6f, core = true), Glow(Offset(.5f, .15f), .12f, LampWarm, .5f, flicker = .6f, core = true),
            Glow(Offset(.66f, .18f), .14f, LampWarm, .5f, flicker = .6f, core = true), Glow(Offset(.28f, .52f), .16f, LampWarm, .45f, flicker = .5f, core = true),
            Glow(Offset(.5f, .37f), .3f, Daylight, .3f)),
        motes = listOf(Motes(Rect(.2f, .1f, .8f, .8f), 30, hotspot = Offset(.5f, .17f)))),
    AmbientSpec("rooms/room_yard_after.webp", Offset(.5f, .5f),
        glows = listOf(Glow(Offset(.55f, .08f), .6f, Daylight, .4f)),
        motes = listOf(Motes(Rect(.05f, .3f, .95f, .9f), 26, color = Color(0xFFFFF0B8), speed = .6f)),
        drift = Drift(.15f..0.95f, .1f, .95f, 10, PetalTones + LeafTones.take(2), size = .016f, wind = -.2f, petals = true)),
    AmbientSpec("rooms/room_whole_after.webp", Offset(.5f, .45f),
        glows = listOf(Glow(Offset(.5f, .42f), .24f, LampWarm, .55f, flicker = 1f, core = true), Glow(Offset(.33f, .46f), .12f, LampWarm, .35f, flicker = .3f),
            Glow(Offset(.77f, .46f), .12f, LampWarm, .35f, flicker = .3f), Glow(Offset(.5f, .1f), .6f, Color(0xFFFFC98A), .25f)),
        motes = listOf(Motes(Rect(.4f, .33f, .6f, .55f), 12, hotspot = Offset(.5f, .42f), speed = .6f)),
        drift = Drift(.1f..0.9f, .2f, .95f, 5, LeafTones, size = .014f, wind = -.1f),
        fireflies = Fireflies(Rect(.04f, .6f, .96f, .95f), 12)),
    // Day 21 · attic: a wide beam from the window full of dust, the wall sconce glowing.
    AmbientSpec("rooms/room_attic_after.webp", Offset(.45f, .55f),
        glows = listOf(Glow(Offset(.5f, .38f), .4f, Daylight, .45f), Glow(Offset(.92f, .34f), .12f, LampWarm, .5f, flicker = 1f, core = true)),
        shafts = List(3) { i -> Shaft(Offset(.4f + i * .1f, .3f), Offset(.22f + i * .2f, .95f), .08f + .02f * i, .07f) },
        motes = listOf(Motes(Rect(.2f, .28f, .8f, .95f), 60, hotspot = Offset(.5f, .38f))),
        drift = null),
    // Day 24 · ending: the same lit house at night, three cats on the step, fireflies.
    AmbientSpec("scenes/scene_ending.webp", Offset(.5f, .72f),
        glows = NightHouseGlows,
        motes = listOf(Motes(Rect(.4f, .35f, .62f, .6f), 14, hotspot = Offset(.51f, .43f), speed = .6f)),
        fireflies = Fireflies(Rect(.04f, .5f, .96f, .95f), 18)),
).associateBy { it.path }

/** A day's close-up CG: a detail of the room's finished art with its own headline. */
internal class RepairCloseUp(val headline: String, val focus: Offset, val zoom: Float)

/**
 * Close-ups for each room's first two steps, keyed by room and step. Each frames the part repaired
 * that day inside the room's "after" art (positions normalised to the 1080×1920 source).
 */
internal val RepairCloseUps: Map<Pair<String, Int>, RepairCloseUp> = mapOf(
    ("porch" to 1) to RepairCloseUp("新地板铺好了", Offset(.55f, .82f), 1.7f),
    ("porch" to 2) to RepairCloseUp("栏杆补好了", Offset(.72f, .58f), 1.8f),
    ("entry" to 1) to RepairCloseUp("门框扶正了", Offset(.4f, .44f), 1.4f),
    ("entry" to 2) to RepairCloseUp("门锁装上了", Offset(.38f, .48f), 2f),
    ("living" to 1) to RepairCloseUp("沙发换新衣了", Offset(.5f, .58f), 1.5f),
    ("living" to 2) to RepairCloseUp("新窗帘挂好了", Offset(.5f, .32f), 1.6f),
    ("bedroom" to 1) to RepairCloseUp("吊灯亮了", Offset(.5f, .17f), 1.8f),
    ("bedroom" to 2) to RepairCloseUp("床铺换新了", Offset(.55f, .62f), 1.6f),
    ("kitchen" to 1) to RepairCloseUp("灶台能用了", Offset(.2f, .55f), 1.8f),
    ("kitchen" to 2) to RepairCloseUp("水槽换好了", Offset(.55f, .55f), 1.9f),
    ("yard" to 1) to RepairCloseUp("花坛砌好了", Offset(.25f, .48f), 1.6f),
    ("yard" to 2) to RepairCloseUp("长椅修好了", Offset(.88f, .5f), 1.6f),
    ("attic" to 1) to RepairCloseUp("蛛网清干净了", Offset(.5f, .15f), 1.6f),
    ("attic" to 2) to RepairCloseUp("窗户亮堂了", Offset(.5f, .38f), 1.7f),
    ("whole" to 1) to RepairCloseUp("屋顶换新瓦了", Offset(.5f, .33f), 1.6f),
    ("whole" to 2) to RepairCloseUp("外墙刷好了", Offset(.5f, .48f), 1.4f),
)

/** Elapsed milliseconds since first composition, driven by the frame clock (virtual in tests). */
@Composable
private fun rememberCgClock(motionEnabled: Boolean, stillAtMs: Long): State<Long> =
    produceState(if (motionEnabled) 0L else stillAtMs, motionEnabled) {
        if (!motionEnabled) { value = stillAtMs; return@produceState }
        val start = withFrameMillis { it }
        while (true) withFrameMillis { value = it - start }
    }

private fun ease(t: Float): Float = Motion.glideEase(t)
private fun clamp01(v: Float) = v.coerceIn(0f, 1f)
private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

private class Particle(val x: Float, val y: Float, val r: Float, val speed: Float, val sway: Float, val seed: Float)
private class Faller(val x: Float, val delay: Float, val dur: Float, val sway: Float, val size: Float, val color: Color, val spin: Float)

/** Flicker for lamps (incommensurate sines, never visibly loops) blended with a slow daylight breath. */
private fun lightLevel(t: Float, flicker: Float, seed: Float): Float {
    val lamp = .86f + .07f * sin(t * 2.3f + seed) + .04f * sin(t * 7.1f + 1f + seed * 2f) + .03f * sin(t * 13.7f + seed * 3f)
    val breath = .9f + .1f * sin(t * .8f + seed)
    return lerp(breath, lamp, flicker)
}

@Composable
internal fun AmbientCg(spec: AmbientSpec, modifier: Modifier = Modifier, motionEnabled: Boolean = LocalMotionEnabled.current) {
    val bitmap = rememberSceneBitmap(spec.path)
    val clock = rememberCgClock(motionEnabled, stillAtMs = 2600L)
    val motes = remember(spec) {
        val r = Random(spec.path.hashCode())
        spec.motes.map { m -> List(m.count) { Particle(r.nextFloat(), r.nextFloat(), .6f + r.nextFloat() * 1.6f, (.012f + r.nextFloat() * .02f) * m.speed, .004f + r.nextFloat() * .01f, r.nextFloat() * 6.28f) } }
    }
    val fallers = remember(spec) {
        val d = spec.drift ?: return@remember emptyList()
        val r = Random(spec.path.hashCode() + 1)
        List(d.count) { i ->
            Faller(r.nextFloat(), i * (8f / d.count) + r.nextFloat() * .6f, 5f + r.nextFloat() * 2.5f, .025f + r.nextFloat() * .02f,
                .8f + r.nextFloat() * .5f, d.colors[i % d.colors.size], if (i % 2 == 0) 1f else -1f)
        }
    }
    val flies = remember(spec) {
        val f = spec.fireflies ?: return@remember emptyList()
        val r = Random(spec.path.hashCode() + 2)
        List(f.count) { Particle(r.nextFloat(), r.nextFloat(), 1.8f + r.nextFloat() * 1.4f, .3f + r.nextFloat() * .5f, .02f + r.nextFloat() * .03f, r.nextFloat() * 6.28f) }
    }
    Canvas(modifier) {
        val t = clock.value / 1000f
        val img = bitmap ?: return@Canvas
        // Camera: crop-fill, then a slow push toward the picture's focus. A close-up starts tight on
        // the focus (kept inside the picture) and only eases in a little further.
        val push = if (motionEnabled) ease(clamp01(t / 10f)) else .5f
        val base = max(size.width / img.width, size.height / img.height) * spec.closeUp * (1f + spec.push * push)
        val dw = img.width * base; val dh = img.height * base
        val ox: Float; val oy: Float
        if (spec.closeUp > 1f) {
            ox = (size.width / 2f - spec.focus.x * dw).coerceIn(size.width - dw, 0f)
            // Sit the detail a little above centre so the caption scrim below does not cover it.
            oy = (size.height * .42f - spec.focus.y * dh).coerceIn(size.height - dh, 0f)
        } else {
            ox = (size.width - dw) * lerp(.5f, spec.focus.x, push)
            oy = (size.height - dh) * lerp(.5f, spec.focus.y, push)
        }
        fun p(n: Offset) = Offset(ox + n.x * dw, oy + n.y * dh)
        fun p(nx: Float, ny: Float) = Offset(ox + nx * dw, oy + ny * dh)
        drawImage(img, dstOffset = IntOffset(ox.roundToInt(), oy.roundToInt()), dstSize = IntSize(dw.roundToInt(), dh.roundToInt()))

        spec.glows.forEachIndexed { i, g ->
            val level = lightLevel(t, g.flicker, i * 1.7f)
            val c = p(g.at); val r = dw * g.radius
            withTransform({ scale(1f, g.squash, c) }) {
                drawCircle(Brush.radialGradient(listOf(g.color.copy(alpha = g.strength * level), g.color.copy(alpha = g.strength * .3f * level), Color.Transparent), c, r), r, c, blendMode = BlendMode.Screen)
            }
            if (g.core) drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF6D8).copy(alpha = .8f * level), Color.Transparent), c, dw * .035f), dw * .035f, c, blendMode = BlendMode.Screen)
        }
        spec.shafts.forEachIndexed { i, s ->
            val a = s.alpha * (.75f + .35f * sin(t * .6f + i * 2f))
            val top = p(s.top); val bottom = p(s.bottom); val w = dw * s.width
            val path = Path().apply { moveTo(top.x - w * .4f, top.y); lineTo(top.x + w * .4f, top.y); lineTo(bottom.x + w, bottom.y); lineTo(bottom.x - w, bottom.y); close() }
            drawPath(path, Brush.verticalGradient(listOf(Daylight.copy(alpha = a), Color.Transparent), top.y, bottom.y), blendMode = BlendMode.Screen)
        }
        spec.steam?.let { s -> drawSteam(p(s.from), dh * s.height, dw * s.width, t) }
        spec.motes.forEachIndexed { k, m ->
            val hot = m.hotspot?.let(::p)
            motes[k].forEach { q ->
                val y = ((q.y - t * q.speed) % 1f + 1f) % 1f
                val pos = p(m.area.left + m.area.width * (q.x + q.sway * 10f * sin(t * .9f + q.seed) / 10f), m.area.top + m.area.height * y)
                val near = if (hot == null) .5f else clamp01(1f - (pos - hot).getDistance() / (dw * .45f))
                val twinkle = .5f + .5f * sin(t * 2.2f + q.seed * 3f)
                drawCircle(m.color.copy(alpha = (.18f + .55f * near) * (.4f + .6f * twinkle)), q.r * density, pos, blendMode = BlendMode.Screen)
            }
        }
        spec.drift?.let { d ->
            fallers.forEach { l ->
                val life = (t - l.delay) / l.dur
                if (life <= 0f) return@forEach
                val k = life % 1f
                val nx = lerp(d.xRange.start, d.xRange.endInclusive, l.x) + l.sway * sin(k * 9f + l.delay) + d.wind * k
                val ny = lerp(d.yFrom, d.yTo, k)
                val alpha = clamp01(k / .1f) * clamp01((1f - k) / .2f)
                val deg = l.spin * (k * 540f + 30f * sin(k * 12f))
                val color = l.color.copy(alpha = .85f * alpha)
                if (d.petals && l.spin > 0f) drawPetal(p(nx, ny), dw * d.size * l.size, deg, color)
                else drawLeaf(p(nx, ny), dw * d.size * l.size, deg, color)
            }
        }
        spec.fireflies?.let { f ->
            flies.forEach { q ->
                val wander = Offset(sin(t * q.speed + q.seed) * q.sway, sin(t * q.speed * .7f + q.seed * 2f) * q.sway * .6f)
                val pos = p(f.area.left + f.area.width * q.x + wander.x, f.area.top + f.area.height * q.y + wander.y)
                val blink = clamp01(sin(t * (1.1f + q.speed) + q.seed * 5f) * 1.6f)
                if (blink <= 0f) return@forEach
                val r = q.r * density
                drawCircle(Brush.radialGradient(listOf(Color(0xFFE9F59A).copy(alpha = .7f * blink), Color.Transparent), pos, r * 5f), r * 5f, pos, blendMode = BlendMode.Screen)
                drawCircle(Color(0xFFFBFFD0).copy(alpha = .9f * blink), r, pos, blendMode = BlendMode.Screen)
            }
        }
    }
}

private fun DrawScope.drawLeaf(c: Offset, r: Float, deg: Float, color: Color) {
    rotate(deg, c) {
        val path = Path().apply {
            moveTo(c.x - r, c.y)
            quadraticTo(c.x, c.y - r * .7f, c.x + r, c.y)
            quadraticTo(c.x, c.y + r * .7f, c.x - r, c.y)
            close()
        }
        drawPath(path, color)
        drawLine(Ink.copy(alpha = color.alpha * .35f), Offset(c.x - r, c.y), Offset(c.x + r * .8f, c.y), r * .08f)
    }
}

/** A rounded rose petal with a lighter heart. */
private fun DrawScope.drawPetal(c: Offset, r: Float, deg: Float, color: Color) {
    rotate(deg, c) {
        val path = Path().apply {
            moveTo(c.x, c.y + r * .8f)
            cubicTo(c.x - r * 1.1f, c.y + r * .2f, c.x - r * .7f, c.y - r * .9f, c.x, c.y - r * .55f)
            cubicTo(c.x + r * .7f, c.y - r * .9f, c.x + r * 1.1f, c.y + r * .2f, c.x, c.y + r * .8f)
            close()
        }
        drawPath(path, color)
        drawCircle(Color.White.copy(alpha = color.alpha * .25f), r * .3f, Offset(c.x, c.y + r * .2f))
    }
}

/** Three soft wisps that rise, sway and fade, offset in time so the steam never pauses. */
private fun DrawScope.drawSteam(from: Offset, height: Float, width: Float, t: Float) {
    for (k in 0 until 3) {
        val life = ((t * .35f + k / 3f) % 1f)
        val alpha = clamp01(life / .2f) * clamp01((1f - life) / .5f) * .5f
        val path = Path()
        val steps = 10
        for (s in 0..steps) {
            val u = s / steps.toFloat()
            val y = from.y - height * (life * .5f + u * .5f)
            val x = from.x + (k - 1) * width * .35f + width * .5f * sin(u * 5f + t * 1.6f + k * 2f) * u
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, Color.White.copy(alpha = alpha), style = androidx.compose.ui.graphics.drawscope.Stroke(width * (.35f + .25f * life), cap = StrokeCap.Round), blendMode = BlendMode.Screen)
    }
}

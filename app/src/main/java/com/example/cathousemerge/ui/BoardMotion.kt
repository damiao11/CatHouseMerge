package com.example.cathousemerge.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.cathousemerge.game.BOARD_COLS
import com.example.cathousemerge.game.BOARD_ROWS
import com.example.cathousemerge.game.BOARD_SIZE
import com.example.cathousemerge.game.Piece
import com.example.cathousemerge.game.PieceKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal const val MAX_MERGE_FX_GROUPS = 3
internal const val MAX_PARTICLES_PER_GROUP = 12
internal const val MERGE_DELAY_MS = 90L
internal const val SPAWN_FLIGHT_MS = 300L
internal const val LEAVE_DURATION_MS = 200L
internal const val MERGE_FX_TOTAL_MS = 490L

@Stable
internal class PieceAnimState(
    val uid: Long,
    initialOffsetX: Float = 0f,
    initialOffsetY: Float = 0f,
    initialScaleX: Float = 1f,
    initialScaleY: Float = 1f,
    initialAlpha: Float = 1f,
) {
    val offsetX = Animatable(initialOffsetX)
    val offsetY = Animatable(initialOffsetY)
    val jelly = JellyScale(initialScaleX).apply {
        // Y may start at a different ratio (e.g. generator merge squash 1.25 / 0.8)
    }
    val alpha = Animatable(initialAlpha)
    val pressScale = Animatable(1f)
    val pressLiftY = Animatable(0f)
    val hoverScale = Animatable(1f)
    val dragOrigAlpha = Animatable(1f)
    val neighborOffsetX = Animatable(0f)
    val neighborOffsetY = Animatable(0f)
    val neighborScale = Animatable(1f)
    val shakeX = Animatable(0f)

    // Synchronous frame-0 overrides so moves/merges never flash 1 frame before LaunchedEffect runs.
    var hasSyncMove by mutableStateOf(false)
    var syncOffsetX by mutableFloatStateOf(0f)
    var syncOffsetY by mutableFloatStateOf(0f)
    var syncScaleY by mutableFloatStateOf(initialScaleY)
    var useSyncScaleY by mutableStateOf(initialScaleY != initialScaleX)
    var forceVisible by mutableStateOf(false)

    /** The one running offset/scale/alpha animation for this piece; a newer one replaces it. */
    var primaryJob: Job? = null

    /** Final resting values, used whenever an in-flight animation is superseded or reset. */
    suspend fun snapToRest() {
        offsetX.snapTo(0f)
        offsetY.snapTo(0f)
        jelly.x.snapTo(1f)
        jelly.y.snapTo(1f)
        alpha.snapTo(1f)
        neighborOffsetX.snapTo(0f)
        neighborOffsetY.snapTo(0f)
        neighborScale.snapTo(1f)
        shakeX.snapTo(0f)
        useSyncScaleY = false
    }
}

internal data class LandingRecord(
    val uid: Long,
    val localCenter: Offset,
    val fromCell: Int,
    val toCell: Int,
)

internal data class GeneratorTapRecord(
    val cellIndex: Int,
    val uid: Long,
)

internal data class LeaveTargetRecord(
    val uid: Long,
    val toCoins: Boolean,
)

internal data class MergeGhost(
    val id: Long,
    val asset: String,
    val isItem: Boolean,
    val startOffset: Offset,
    val targetCell: Int,
    val isTarget: Boolean,
    val startTimeMs: Long,
)

internal data class LeavingPiece(
    val id: Long,
    val asset: String,
    val isItem: Boolean,
    val cell: Int,
    val driftPx: Offset,
    val startTimeMs: Long,
)

internal data class FxParticle(
    val angleRad: Float,
    val distanceCells: Float,
    val radiusDp: Float,
    val gravityCells: Float,
)

internal data class MergeFxGroup(
    val id: Long,
    val center: Offset,
    val cellPx: Float,
    val startTimeMs: Long,
    val isGenerator: Boolean,
    val particles: List<FxParticle>,
)

internal sealed interface BoardDiffEvent {
    data class Move(val uid: Long, val hasLanding: Boolean) : BoardDiffEvent
    data class Merge(
        val newUid: Long,
        val toCell: Int,
        val isGenerator: Boolean,
        val neighborCells: List<Int>,
    ) : BoardDiffEvent

    data class Spawn(val uid: Long, val generatorCell: Int, val targetCell: Int) : BoardDiffEvent
    data class Appear(val uid: Long) : BoardDiffEvent
}

@Stable
internal class BoardMotionState {
    private val pieceStates = mutableMapOf<Long, PieceAnimState>()
    private var prevBoard: List<Piece?>? = null
    private var prevDay: Int = -1
    private var nextFxId = 1L

    private var pendingLanding: LandingRecord? = null
    private var pendingGeneratorTap: GeneratorTapRecord? = null
    private var pendingLeaveTarget: LeaveTargetRecord? = null

    /** Pieces whose animations must be stopped at their resting values (day change, bulk change, motion off). */
    private val pendingRest = mutableListOf<PieceAnimState>()

    val mergeGhosts = mutableStateListOf<MergeGhost>()
    val leavingPieces = mutableStateListOf<LeavingPiece>()
    val fxGroups = mutableStateListOf<MergeFxGroup>()
    var fxFrameTimeMs by mutableLongStateOf(0L)

    var pressedCell by mutableStateOf<Int?>(null)
    var settledHoverCell by mutableStateOf<Int?>(null)

    fun stateFor(uid: Long): PieceAnimState =
        pieceStates.getOrPut(uid) { PieceAnimState(uid) }

    fun recordLanding(uid: Long, localCenter: Offset, fromCell: Int, toCell: Int) {
        pendingLanding = LandingRecord(uid, localCenter, fromCell, toCell)
    }

    fun recordGeneratorTap(cellIndex: Int, uid: Long) {
        pendingGeneratorTap = GeneratorTapRecord(cellIndex, uid)
    }

    fun recordLeaveTarget(uid: Long, toCoins: Boolean) {
        pendingLeaveTarget = LeaveTargetRecord(uid, toCoins)
    }

    private fun cellCenter(cell: Int, cellPx: Float): Offset =
        Offset(
            x = (cell % BOARD_COLS + 0.5f) * cellPx,
            y = (cell / BOARD_COLS + 0.5f) * cellPx,
        )

    private fun resetAllImmediate(board: List<Piece?>) {
        val activeUids = board.asSequence().filterNotNull().map { it.uid }.toSet()
        pieceStates.keys.retainAll(activeUids)
        pieceStates.values.forEach { ps ->
            ps.hasSyncMove = false
            ps.useSyncScaleY = false
            ps.forceVisible = false
            pendingRest += ps
        }
        mergeGhosts.clear()
        leavingPieces.clear()
        fxGroups.clear()
        pendingLanding = null
        pendingGeneratorTap = null
        pendingLeaveTarget = null
    }

    /**
     * Synchronously compares [board] with the previous snapshot during composition so newly
     * spawned/merged pieces start at their initial scale/offset on the very first frame.
     */
    fun syncBoard(
        board: List<Piece?>,
        day: Int,
        cellPx: Float,
        warehouseDrift: Offset,
        coinsDrift: Offset,
        motionEnabled: Boolean,
    ): List<BoardDiffEvent> {
        val previous = prevBoard
        if (previous === board && prevDay == day) return emptyList()

        prevBoard = board.toList()
        val dayChanged = prevDay != -1 && prevDay != day
        prevDay = day

        if (previous == null || dayChanged || cellPx <= 0f) {
            resetAllImmediate(board)
            return emptyList()
        }

        var changedCells = 0
        for (i in 0 until BOARD_SIZE) {
            if (previous[i] != board[i]) changedCells++
        }
        if (changedCells == 0) return emptyList()
        if (changedCells > 8 || !motionEnabled) {
            resetAllImmediate(board)
            return emptyList()
        }

        val prevIndexByUid = HashMap<Long, Int>(BOARD_SIZE)
        for (i in 0 until BOARD_SIZE) {
            previous[i]?.let { prevIndexByUid[it.uid] = i }
        }
        val currUids = HashSet<Long>(BOARD_SIZE)
        for (i in 0 until BOARD_SIZE) {
            board[i]?.let { currUids += it.uid }
        }

        val landing = pendingLanding
        val genTap = pendingGeneratorTap
        val leaveTarget = pendingLeaveTarget
        pendingLanding = null
        pendingGeneratorTap = null
        pendingLeaveTarget = null

        val nowMs = SystemClock.uptimeMillis()
        fxFrameTimeMs = nowMs
        val events = mutableListOf<BoardDiffEvent>()
        val consumedGoneCells = HashSet<Int>()

        for (to in 0 until BOARD_SIZE) {
            val curr = board[to] ?: continue
            val prevAtTo = previous[to]
            val prevCellForCurr = prevIndexByUid[curr.uid]

            if (prevCellForCurr != null) {
                if (prevCellForCurr != to) {
                    val ps = stateFor(curr.uid)
                    val destCenter = cellCenter(to, cellPx)
                    val hasLanding = landing != null && landing.uid == curr.uid && landing.toCell == to
                    val startCenter = if (hasLanding) landing!!.localCenter else cellCenter(prevCellForCurr, cellPx)
                    ps.syncOffsetX = startCenter.x - destCenter.x
                    ps.syncOffsetY = startCenter.y - destCenter.y
                    ps.hasSyncMove = true
                    events += BoardDiffEvent.Move(curr.uid, hasLanding)
                }
                continue
            }

            if (prevAtTo != null &&
                prevAtTo.kind == curr.kind &&
                prevAtTo.chain == curr.chain &&
                curr.level == prevAtTo.level + 1
            ) {
                val from = if (landing != null && landing.toCell == to &&
                    previous[landing.fromCell]?.let {
                        it.kind == prevAtTo.kind && it.chain == prevAtTo.chain && it.level == prevAtTo.level
                    } == true && board[landing.fromCell] == null
                ) {
                    landing.fromCell
                } else {
                    (0 until BOARD_SIZE).firstOrNull { idx ->
                        idx != to &&
                            board[idx] == null &&
                            previous[idx]?.let {
                                it.kind == prevAtTo.kind && it.chain == prevAtTo.chain && it.level == prevAtTo.level
                            } == true
                    }
                }
                if (from != null) {
                    consumedGoneCells += from
                    consumedGoneCells += to
                    val prevFrom = previous[from]!!
                    val destCenter = cellCenter(to, cellPx)
                    val startCenter = if (landing != null && landing.toCell == to) landing.localCenter else cellCenter(from, cellPx)
                    val isGenerator = curr.kind == PieceKind.GENERATOR

                    mergeGhosts += MergeGhost(
                        id = nextFxId++,
                        asset = prevFrom.asset,
                        isItem = prevFrom.kind == PieceKind.ITEM,
                        startOffset = startCenter - destCenter,
                        targetCell = to,
                        isTarget = false,
                        startTimeMs = nowMs,
                    )
                    mergeGhosts += MergeGhost(
                        id = nextFxId++,
                        asset = prevAtTo.asset,
                        isItem = prevAtTo.kind == PieceKind.ITEM,
                        startOffset = Offset.Zero,
                        targetCell = to,
                        isTarget = true,
                        startTimeMs = nowMs,
                    )

                    val initScaleX = if (isGenerator) 1.25f else 0.3f
                    val initScaleY = if (isGenerator) 0.8f else 0.3f
                    pieceStates[curr.uid] = PieceAnimState(
                        uid = curr.uid,
                        initialScaleX = initScaleX,
                        initialScaleY = initScaleY,
                        initialAlpha = 0f,
                    )

                    val neighbors = buildList {
                        val c = to % BOARD_COLS
                        val r = to / BOARD_COLS
                        if (c > 0 && board[to - 1] != null) add(to - 1)
                        if (c + 1 < BOARD_COLS && board[to + 1] != null) add(to + 1)
                        if (r > 0 && board[to - BOARD_COLS] != null) add(to - BOARD_COLS)
                        if (r + 1 < BOARD_ROWS && board[to + BOARD_COLS] != null) add(to + BOARD_COLS)
                    }
                    events += BoardDiffEvent.Merge(curr.uid, to, isGenerator, neighbors)
                    continue
                }
            }

            if (prevAtTo == null && curr.kind == PieceKind.ITEM && genTap != null) {
                val delta = cellCenter(genTap.cellIndex, cellPx) - cellCenter(to, cellPx)
                pieceStates[curr.uid] = PieceAnimState(
                    uid = curr.uid,
                    initialOffsetX = delta.x,
                    initialOffsetY = delta.y,
                    initialScaleX = 0.5f,
                    initialScaleY = 0.5f,
                    initialAlpha = 1f,
                )
                events += BoardDiffEvent.Spawn(curr.uid, genTap.cellIndex, to)
                continue
            }

            if (prevAtTo == null) {
                pieceStates[curr.uid] = PieceAnimState(
                    uid = curr.uid,
                    initialScaleX = 0.6f,
                    initialScaleY = 0.6f,
                    initialAlpha = 1f,
                )
                events += BoardDiffEvent.Appear(curr.uid)
            }
        }

        for (i in 0 until BOARD_SIZE) {
            if (i in consumedGoneCells) continue
            val old = previous[i] ?: continue
            if (old.uid !in currUids) {
                val drift = if (leaveTarget?.uid == old.uid && leaveTarget.toCoins) coinsDrift else warehouseDrift
                leavingPieces += LeavingPiece(
                    id = nextFxId++,
                    asset = old.asset,
                    isItem = old.kind == PieceKind.ITEM,
                    cell = i,
                    driftPx = drift,
                    startTimeMs = nowMs,
                )
            }
        }

        pieceStates.keys.retainAll(currUids)
        return events
    }

    /**
     * Starts the given piece's animation in the board's long-lived [scope], replacing whatever that
     * piece was still playing. The superseded animation is snapped to rest first, so a cancelled
     * flight, pop or merge fade-in can never leave the piece displaced, shrunken or invisible.
     */
    private fun launchPrimary(ps: PieceAnimState, scope: CoroutineScope, block: suspend CoroutineScope.() -> Unit) {
        val previous = ps.primaryJob
        ps.primaryJob = scope.launch {
            if (previous != null && previous.isActive) {
                previous.cancelAndJoin()
                ps.snapToRest()
            }
            block()
        }
    }

    /**
     * Launches the animations for [events] in [scope], which must outlive individual board changes:
     * a newer board must never cancel the animations of pieces it did not touch.
     */
    fun startDiffEvents(
        events: List<BoardDiffEvent>,
        board: List<Piece?>,
        cellPx: Float,
        density: Density,
        scope: CoroutineScope,
    ) {
        if (pendingRest.isNotEmpty()) {
            val toRest = pendingRest.toList()
            pendingRest.clear()
            toRest.forEach { ps ->
                ps.primaryJob?.cancel()
                ps.primaryJob = scope.launch { ps.snapToRest() }
            }
        }
        if (events.isEmpty() || cellPx <= 0f) return
        val nudgePx = with(density) { 3.dp.toPx() }
        for (event in events) {
            when (event) {
                is BoardDiffEvent.Move -> {
                    val ps = stateFor(event.uid)
                    launchPrimary(ps, scope) {
                        if (ps.hasSyncMove) {
                            ps.offsetX.snapTo(ps.syncOffsetX)
                            ps.offsetY.snapTo(ps.syncOffsetY)
                            ps.hasSyncMove = false
                        }
                        launch { ps.offsetX.animateTo(0f, Motion.settle(Motion.PANEL)) }
                        launch { ps.offsetY.animateTo(0f, Motion.settle(Motion.PANEL)) }
                        ps.jelly.pop(1.08f, 0.92f, Motion.NORMAL)
                    }
                }

                is BoardDiffEvent.Appear -> {
                    val ps = stateFor(event.uid)
                    launchPrimary(ps, scope) { ps.jelly.pop(0.6f, 0.6f, Motion.PANEL) }
                }

                is BoardDiffEvent.Spawn -> {
                    val ps = stateFor(event.uid)
                    val startOffset = cellCenter(event.generatorCell, cellPx) - cellCenter(event.targetCell, cellPx)
                    val arcHeight = 0.6f * cellPx
                    launchPrimary(ps, scope) {
                        val startFrameMs = withFrameMillis { it }
                        while (true) {
                            val elapsed = withFrameMillis { it } - startFrameMs
                            val raw = (elapsed.toFloat() / SPAWN_FLIGHT_MS).coerceIn(0f, 1f)
                            val t = Motion.glideEase(raw)
                            val inv = 1f - t
                            ps.offsetX.snapTo(startOffset.x * inv)
                            ps.offsetY.snapTo(startOffset.y * inv - arcHeight * 4f * t * inv)
                            val sc = 0.5f + 0.5f * t
                            ps.jelly.x.snapTo(sc)
                            ps.jelly.y.snapTo(sc)
                            if (raw >= 1f) break
                        }
                        ps.offsetX.snapTo(0f)
                        ps.offsetY.snapTo(0f)
                        ps.jelly.pop(1.18f, 0.82f, Motion.PANEL)
                    }
                }

                is BoardDiffEvent.Merge -> {
                    val ps = stateFor(event.newUid)
                    launchPrimary(ps, scope) {
                        delay(MERGE_DELAY_MS)
                        ps.forceVisible = false
                        ps.alpha.snapTo(1f)
                        ps.useSyncScaleY = false
                        if (event.isGenerator) {
                            launch { ps.jelly.pop(1.25f, 0.8f, Motion.PANEL) }
                        } else {
                            launch { ps.jelly.pop(0.3f, 0.3f, Motion.PANEL) }
                        }
                        addFxGroup(
                            center = cellCenter(event.toCell, cellPx),
                            cellPx = cellPx,
                            seed = event.newUid,
                            isGenerator = event.isGenerator,
                        )
                        val mc = event.toCell % BOARD_COLS
                        val mr = event.toCell / BOARD_COLS
                        for (nIdx in event.neighborCells) {
                            val nPiece = board.getOrNull(nIdx) ?: continue
                            val ns = stateFor(nPiece.uid)
                            val dx = ((nIdx % BOARD_COLS) - mc).toFloat() * nudgePx
                            val dy = ((nIdx / BOARD_COLS) - mr).toFloat() * nudgePx
                            scope.launch {
                                ns.neighborOffsetX.snapTo(dx)
                                ns.neighborOffsetY.snapTo(dy)
                                ns.neighborScale.snapTo(0.96f)
                                launch { ns.neighborOffsetX.animateTo(0f, Motion.jellyX(Motion.NORMAL)) }
                                launch { ns.neighborOffsetY.animateTo(0f, Motion.jellyY(Motion.NORMAL)) }
                                launch { ns.neighborScale.animateTo(1f, Motion.jellyX(Motion.NORMAL)) }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun addFxGroup(center: Offset, cellPx: Float, seed: Long, isGenerator: Boolean) {
        val count = if (isGenerator) MAX_PARTICLES_PER_GROUP else 6 + ((seed ushr 2) % 3).toInt()
        val particles = buildParticles(seed, count)
        val now = SystemClock.uptimeMillis()
        fxFrameTimeMs = now
        while (fxGroups.size >= MAX_MERGE_FX_GROUPS) {
            fxGroups.removeAt(0)
        }
        fxGroups += MergeFxGroup(
            id = nextFxId++,
            center = center,
            cellPx = cellPx,
            startTimeMs = now,
            isGenerator = isGenerator,
            particles = particles,
        )
    }

    fun pruneExpiredFx(nowMs: Long) {
        fxFrameTimeMs = nowMs
        fxGroups.removeAll { nowMs - it.startTimeMs >= MERGE_FX_TOTAL_MS }
        mergeGhosts.removeAll { nowMs - it.startTimeMs >= MERGE_DELAY_MS }
        leavingPieces.removeAll { nowMs - it.startTimeMs >= LEAVE_DURATION_MS }
    }

    fun onDragBeginImmediate(uid: Long, scope: CoroutineScope) {
        val ps = stateFor(uid)
        ps.forceVisible = true
        scope.launch {
            ps.alpha.snapTo(1f)
            ps.pressScale.snapTo(1f)
            ps.pressLiftY.snapTo(0f)
        }
    }

    fun triggerInvalidDrop(
        uid: Long,
        fromCell: Int,
        dropLocalPos: Offset,
        cellPx: Float,
        scope: CoroutineScope,
        motionEnabled: Boolean,
    ) {
        if (!motionEnabled || cellPx <= 0f) return
        val ps = stateFor(uid)
        val originCenter = cellCenter(fromCell, cellPx)
        val delta = dropLocalPos - originCenter
        launchPrimary(ps, scope) {
            ps.offsetX.snapTo(delta.x)
            ps.offsetY.snapTo(delta.y)
            launch { ps.offsetX.animateTo(0f, Motion.settle(Motion.NORMAL)) }
            launch { ps.offsetY.animateTo(0f, Motion.settle(Motion.NORMAL)) }
        }
    }

    fun triggerTapRelease(
        uid: Long,
        isGenerator: Boolean,
        scope: CoroutineScope,
        motionEnabled: Boolean,
    ) {
        if (!motionEnabled) return
        val ps = stateFor(uid)
        launchPrimary(ps, scope) {
            if (isGenerator) ps.jelly.pop(1.08f, 0.88f, Motion.NORMAL)
            else ps.jelly.pop(0.96f, 1.04f, Motion.NORMAL)
        }
    }

    fun triggerShake(
        uid: Long,
        density: Density,
        scope: CoroutineScope,
        motionEnabled: Boolean,
    ) {
        if (!motionEnabled) return
        val ps = stateFor(uid)
        val velocity = with(density) { 6.dp.toPx() } * 85f
        scope.launch {
            ps.shakeX.snapTo(0f)
            ps.shakeX.animateTo(0f, Motion.shake(), initialVelocity = velocity)
        }
    }
}

private fun buildParticles(seed: Long, count: Int): List<FxParticle> {
    var s = seed xor 0x5DEECE66DL
    fun nextFloat(): Float {
        s = (s * 6364136223846793005L + 1442695040888963407L)
        return ((s ushr 40) and 0xFFFFFFL).toFloat() / 0x1000000L.toFloat()
    }
    val n = count.coerceIn(1, MAX_PARTICLES_PER_GROUP)
    return List(n) { i ->
        val baseAngle = (2f * PI.toFloat() * i) / n
        val jitter = (nextFloat() - 0.5f) * (PI.toFloat() / n)
        FxParticle(
            angleRad = baseAngle + jitter,
            distanceCells = 0.5f + 0.4f * nextFloat(),
            radiusDp = 4.5f + 3f * nextFloat(),
            gravityCells = 0.25f + 0.15f * nextFloat(),
        )
    }
}

internal fun DrawScope.drawMergeFx(group: MergeFxGroup, nowMs: Long) {
    val elapsed = (nowMs - group.startTimeMs).toFloat()
    if (elapsed < 0f || elapsed >= MERGE_FX_TOTAL_MS) return

    // 1. White flash (0 -> 0.85 -> 0 over 160ms, starting immediately in FxLayer when group spawns at 90ms)
    if (elapsed < 160f) {
        val tFlash = (elapsed / 160f).coerceIn(0f, 1f)
        val flashAlpha = sin(tFlash * PI.toFloat()) * 0.85f
        drawCircle(
            color = CardPaper.copy(alpha = flashAlpha),
            radius = group.cellPx * (if (group.isGenerator) 0.72f else 0.55f),
            center = group.center,
        )
    }

    // 2. SelectionYellow expanding ring (0.6 -> 1.6 cells, 2.2 for generator; stroke 3dp -> 0)
    val ringDuration = if (group.isGenerator) 400f else 320f
    if (elapsed < ringDuration) {
        val tRing = Motion.glideEase(elapsed / ringDuration)
        val startR = 0.6f * group.cellPx
        val endR = (if (group.isGenerator) 2.2f else 1.6f) * group.cellPx
        val radius = startR + (endR - startR) * tRing
        val strokeW = 3.dp.toPx() * (1f - tRing)
        if (strokeW > 0.2f) {
            drawCircle(
                color = SelectionYellow.copy(alpha = (1f - tRing * 0.85f).coerceIn(0f, 1f)),
                radius = radius,
                center = group.center,
                style = Stroke(width = strokeW),
            )
        }
    }

    // 3. Four-pointed Wood stars flying out 0.5-0.9 cells with gravity & fade over 400ms
    val starDuration = 400f
    if (elapsed < starDuration) {
        val t = (elapsed / starDuration).coerceIn(0f, 1f)
        val travel = Motion.glideEase(t)
        val starAlpha = (1f - t * t).coerceIn(0f, 1f)
        val starColor = Wood.copy(alpha = starAlpha)
        group.particles.forEach { p ->
            val dist = p.distanceCells * group.cellPx * travel
            val px = group.center.x + cos(p.angleRad) * dist
            val py = group.center.y + sin(p.angleRad) * dist + p.gravityCells * group.cellPx * t * t
            val r = p.radiusDp.dp.toPx() * (1f - 0.35f * t)
            drawFourPointStar(Offset(px, py), r, starColor)
        }
    }
}

private fun DrawScope.drawFourPointStar(center: Offset, radius: Float, color: androidx.compose.ui.graphics.Color) {
    val inner = radius * 0.36f
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + inner, center.y - inner)
        lineTo(center.x + radius, center.y)
        lineTo(center.x + inner, center.y + inner)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - inner, center.y + inner)
        lineTo(center.x - radius, center.y)
        lineTo(center.x - inner, center.y - inner)
        close()
    }
    drawPath(path, color)
}

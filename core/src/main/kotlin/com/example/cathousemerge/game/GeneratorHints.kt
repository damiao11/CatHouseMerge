package com.example.cathousemerge.game

import kotlin.math.PI
import kotlin.math.cos

/** Monotonic milliseconds supplied by the UI make idle timing independently testable. */
enum class GeneratorHintPhase { WAITING, BADGE, PULSE, NO_ENERGY }

data class GeneratorHint(val uid: Long, val phase: GeneratorHintPhase, val scale: Float = 1f, val badgeAlpha: Float = 1f)

object GeneratorHints {
    const val IDLE_MS = 3_000L
    const val COOLDOWN_MS = 10_000L
    const val CYCLE_MS = 4_000L
    const val ACTIVE_MS = 2_400L
    const val FADE_MS = 400L

    fun mainChain(content: GameContent, day: Int): String? {
        val room = content.day(day).room
        return content.days.firstOrNull { it.room == room && it.newGenerator != null }
            ?.newGenerator?.removePrefix("gen_")
    }

    fun at(
        board: List<Piece?>,
        mainChain: String?,
        energy: Int,
        now: Long,
        lastInteractionAt: Long,
        tappedAt: Map<Long, Long>,
        reducedMotion: Boolean = false,
        interactionInProgress: Boolean = false,
    ): GeneratorHint? {
        if (interactionInProgress) return null
        val candidate = board.asSequence().filterNotNull().filter { piece ->
            piece.kind == PieceKind.GENERATOR && tappedAt[piece.uid]?.let { now - it >= COOLDOWN_MS } != false
        }.maxWithOrNull(compareBy<Piece> { it.chain == mainChain }.thenBy { it.level })
            ?: return null
        val idle = (now - lastInteractionAt).coerceAtLeast(0)
        if (idle < IDLE_MS) {
            return GeneratorHint(candidate.uid, GeneratorHintPhase.WAITING, scale = 1f, badgeAlpha = 0f)
        }
        if (energy <= 0) return GeneratorHint(candidate.uid, GeneratorHintPhase.NO_ENERGY, scale = 1f, badgeAlpha = 1f)
        if (reducedMotion) return GeneratorHint(candidate.uid, GeneratorHintPhase.BADGE, scale = 1f, badgeAlpha = 1f)
        val cycle = (idle - IDLE_MS) % CYCLE_MS
        if (cycle < ACTIVE_MS) {
            val alpha = when {
                cycle < FADE_MS -> (0.5 * (1.0 - cos(PI * cycle / FADE_MS))).toFloat()
                cycle > ACTIVE_MS - FADE_MS -> (0.5 * (1.0 + cos(PI * (cycle - (ACTIVE_MS - FADE_MS)) / FADE_MS))).toFloat()
                else -> 1f
            }
            val pulse = (0.5 * (1.0 - cos(2.0 * PI * cycle / ACTIVE_MS))).toFloat()
            val scale = 1f + 0.07f * pulse
            return GeneratorHint(candidate.uid, GeneratorHintPhase.BADGE, scale = scale, badgeAlpha = alpha)
        }
        return GeneratorHint(candidate.uid, GeneratorHintPhase.WAITING, scale = 1f, badgeAlpha = 0f)
    }
}

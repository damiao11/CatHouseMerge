package com.example.cathousemerge.game

/** Pure helpers for anti-frustration board prompts (full-board sell suggestion and low energy). */
object BoardAdvice {
    const val FULL_BOARD_EMPTY_THRESHOLD = 3
    const val LOW_ENERGY_THRESHOLD = 10

    /**
     * Returns the index of the cheapest non-demanded item on the board when selling is unlocked
     * (day >= 2) and fewer than [FULL_BOARD_EMPTY_THRESHOLD] empty slots remain; otherwise null.
     */
    fun cheapestSellableIndex(engine: GameEngine, state: GameState): Int? {
        if (state.day < 2) return null
        if (state.board.count { it == null } >= FULL_BOARD_EMPTY_THRESHOLD) return null
        val demanded = engine.itemDemandFeedback(state).keys
        var bestIndex: Int? = null
        var bestValue = Int.MAX_VALUE
        var bestLevel = Int.MAX_VALUE
        for (index in state.board.indices) {
            val piece = state.board[index] ?: continue
            if (piece.kind != PieceKind.ITEM || piece.itemId in demanded) continue
            val value = engine.content.itemById[piece.itemId]?.value ?: continue
            if (bestIndex == null ||
                value < bestValue ||
                (value == bestValue && piece.level < bestLevel)
            ) {
                bestIndex = index
                bestValue = value
                bestLevel = piece.level
            }
        }
        return bestIndex
    }

    fun isLowEnergy(state: GameState): Boolean = state.energy < LOW_ENERGY_THRESHOLD
}

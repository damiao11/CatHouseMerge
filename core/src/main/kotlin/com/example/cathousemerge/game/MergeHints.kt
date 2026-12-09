package com.example.cathousemerge.game

import kotlin.math.abs

data class MergePairHint(val first: Int, val second: Int)

object MergeHints {
    fun find(
        content: GameContent,
        board: List<Piece?>,
        demandedItemIds: Set<String>,
        mainChain: String?,
        generatorCap: Int = 1,
    ): MergePairHint? {
        var best: MergePairHint? = null
        var bestDemanded = false
        var bestMainChain = false
        var bestLevel = Int.MAX_VALUE
        var bestDistance = Int.MAX_VALUE

        for (i in board.indices) {
            val a = board[i] ?: continue
            val canUpgrade = when (a.kind) {
                PieceKind.ITEM -> "${a.chain}_${a.level + 1}" in content.itemById
                PieceKind.GENERATOR -> a.level < generatorCap
            }
            if (!canUpgrade) continue

            val demanded = a.kind == PieceKind.ITEM && "${a.chain}_${a.level + 1}" in demandedItemIds
            val isMain = a.chain == mainChain
            val rowA = i / BOARD_COLS
            val colA = i % BOARD_COLS

            for (j in (i + 1) until board.size) {
                val b = board[j] ?: continue
                if (b.kind != a.kind || b.chain != a.chain || b.level != a.level) continue

                val dist = abs(rowA - j / BOARD_COLS) + abs(colA - j % BOARD_COLS)
                val better = when {
                    best == null -> true
                    demanded != bestDemanded -> demanded
                    isMain != bestMainChain -> isMain
                    a.level != bestLevel -> a.level < bestLevel
                    dist != bestDistance -> dist < bestDistance
                    else -> false
                }
                if (better) {
                    best = MergePairHint(i, j)
                    bestDemanded = demanded
                    bestMainChain = isMain
                    bestLevel = a.level
                    bestDistance = dist
                }
            }
        }
        return best
    }
}

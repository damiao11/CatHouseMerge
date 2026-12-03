package com.example.cathousemerge.game

/**
 * Short sound effects. Each one is `android-assets/audio/sfx/sfx_<id>.ogg`; see docs/15 §4 for
 * where each is triggered. `build_chapter` from the manifest is the [Sting.CHAPTER] one-shot.
 */
enum class Sfx {
    UI_TAP, UI_BACK, UI_PANEL_OPEN, UI_PANEL_CLOSE, UI_TOGGLE, UI_ERROR,
    ITEM_PICK, ITEM_DROP, MERGE_LOW, MERGE_MID, MERGE_HIGH, MERGE_INVALID,
    GEN_TAP_WOOD, GEN_TAP_METAL, GEN_TAP_FABRIC, GEN_TAP_GLASS, GEN_TAP_CERAMIC, GEN_TAP_PLANT, GEN_TAP_RELIC,
    GEN_UPGRADE, GEN_BLOCKED,
    ORDER_READY, ORDER_COMPLETE, COIN_FLY,
    BUILD_STEP, BUILD_REVEAL,
    STORE_ITEM, RETRIEVE_ITEM, WAREHOUSE_FULL, BUBBLE_APPEAR, BUBBLE_PLACE,
    CAT_ORANGE, CAT_CALICO, CAT_RAGDOLL, CAT_BLACK, CAT_TABBY, CAT_HUZI,
    TEXT_BLIP, DIALOG_OPEN, ENERGY_GAIN, ENERGY_EMPTY;

    val id: String get() = name.lowercase()
    val file: String get() = "sfx/sfx_$id.ogg"
}

/** Looping background music, one at a time with a crossfade. */
enum class MusicTrack(val file: String) {
    TITLE("bgm/bgm_title.ogg"),
    DAY("bgm/bgm_day.ogg"),
    NIGHT("bgm/bgm_night.ogg"),
}

/** Quiet looping bed that plays under the music on specific days. */
enum class Ambience(val file: String) {
    RAIN("amb/amb_rain.ogg"),
    BIRDS("amb/amb_birds.ogg"),
}

/** One-shot music cues; the background music ducks while one plays. */
enum class Sting(val file: String) {
    CHAPTER("bgm/sting_chapter.ogg"),
    ENDING("bgm/sting_ending.ogg"),
}

data class AudioCues(val sfx: List<Sfx> = emptyList(), val sting: Sting? = null) {
    val isEmpty: Boolean get() = sfx.isEmpty() && sting == null
}

/** Days that close a chapter: finishing their repair plays the chapter sting (docs/15 §3). */
val CHAPTER_END_DAYS = setOf(6, 12, 18)

object SoundCues {
    fun music(day: Int, onTitle: Boolean): MusicTrack = when {
        onTitle -> MusicTrack.TITLE
        day in 19..21 -> MusicTrack.NIGHT
        else -> MusicTrack.DAY
    }

    fun ambience(day: Int, onTitle: Boolean): Ambience? = when {
        onTitle -> null
        day == 1 -> Ambience.RAIN
        day in 16..18 -> Ambience.BIRDS
        else -> null
    }

    fun cat(who: String): Sfx? = when (who) {
        "daju" -> Sfx.CAT_ORANGE
        "huahua" -> Sfx.CAT_CALICO
        "tuanzi" -> Sfx.CAT_RAGDOLL
        "meiqiu" -> Sfx.CAT_BLACK
        "ali" -> Sfx.CAT_TABBY
        "huzi" -> Sfx.CAT_HUZI
        else -> null
    }

    fun generatorTap(chain: String): Sfx = when (chain) {
        "metal" -> Sfx.GEN_TAP_METAL
        "fabric" -> Sfx.GEN_TAP_FABRIC
        "light" -> Sfx.GEN_TAP_GLASS
        "ceramic" -> Sfx.GEN_TAP_CERAMIC
        "plant" -> Sfx.GEN_TAP_PLANT
        "relic" -> Sfx.GEN_TAP_RELIC
        else -> Sfx.GEN_TAP_WOOD
    }

    fun merge(level: Int): Sfx = when {
        level <= 2 -> Sfx.MERGE_LOW
        level <= 4 -> Sfx.MERGE_MID
        else -> Sfx.MERGE_HIGH
    }

    /**
     * What the player should hear after [engine] reduced [action] from [before] into [result].
     * Rejected actions (the engine returns a message without changing the relevant state) get a
     * soft error sound that matches the rejection.
     */
    fun forAction(engine: GameEngine, action: GameAction, before: GameState, result: GameResult): AudioCues {
        val after = result.state
        val rejected = result.message != null
        val sfx = mutableListOf<Sfx>()
        var sting: Sting? = null
        when (action) {
            is GameAction.Spawn -> when {
                result.effect == GameEffect.SPAWN -> {
                    before.board.getOrNull(action.index)?.let { sfx += generatorTap(it.chain) }
                    if (after.energy <= 0) sfx += Sfx.ENERGY_EMPTY
                }
                rejected && after.energy <= 0 -> sfx += Sfx.ENERGY_EMPTY
                rejected -> sfx += Sfx.GEN_BLOCKED
            }
            is GameAction.Move -> when {
                result.effect == GameEffect.MERGE -> after.board.getOrNull(action.to)?.let { piece ->
                    sfx += if (piece.kind == PieceKind.GENERATOR) Sfx.GEN_UPGRADE else merge(piece.level)
                }
                rejected -> sfx += Sfx.MERGE_INVALID
                after.board != before.board -> sfx += Sfx.ITEM_DROP
            }
            is GameAction.TakeBubble -> when {
                after.bubble.size < before.bubble.size -> sfx += Sfx.BUBBLE_PLACE
                rejected -> sfx += Sfx.UI_ERROR
            }
            is GameAction.Store -> when {
                after.warehouse.size > before.warehouse.size -> sfx += Sfx.STORE_ITEM
                rejected && before.day >= 4 && before.warehouse.size >= before.warehouseCapacity -> sfx += Sfx.WAREHOUSE_FULL
                rejected -> sfx += Sfx.UI_ERROR
            }
            is GameAction.Retrieve -> when {
                after.warehouse.size < before.warehouse.size -> sfx += Sfx.RETRIEVE_ITEM
                rejected -> sfx += Sfx.UI_ERROR
            }
            is GameAction.Deliver -> when {
                result.effect == GameEffect.DELIVER -> sfx += Sfx.ORDER_COMPLETE
                rejected -> sfx += Sfx.UI_ERROR
            }
            GameAction.Build -> when {
                result.effect == GameEffect.BUILD -> {
                    val day = engine.content.day(before.day)
                    sfx += if (day.build.step == 3) Sfx.BUILD_REVEAL else Sfx.BUILD_STEP
                    if (before.day in CHAPTER_END_DAYS) sting = Sting.CHAPTER
                }
                rejected -> sfx += Sfx.UI_ERROR
            }
            GameAction.NextDay -> when {
                after.completed && !before.completed -> sting = Sting.ENDING
                result.effect == GameEffect.DAY -> if (after.energy > before.energy) sfx += Sfx.ENERGY_GAIN
                rejected -> sfx += Sfx.UI_ERROR
            }
            is GameAction.Sell -> when {
                after.coins > before.coins -> sfx += Sfx.COIN_FLY
                rejected -> sfx += Sfx.UI_ERROR
            }
            is GameAction.UndoSell -> when {
                rejected -> sfx += Sfx.UI_ERROR
                after.nextUid > before.nextUid -> sfx += Sfx.RETRIEVE_ITEM
            }
            GameAction.ExpandWarehouse -> when {
                after.warehouseCapacity > before.warehouseCapacity -> sfx += Sfx.COIN_FLY
                rejected -> sfx += Sfx.UI_ERROR
            }
            is GameAction.BuyGenerator -> if (rejected && after.bubble.size == before.bubble.size) sfx += Sfx.UI_ERROR
            GameAction.DebugEnergy -> sfx += Sfx.ENERGY_GAIN
            GameAction.DebugCoins -> sfx += Sfx.COIN_FLY
            is GameAction.SeenDialogue, is GameAction.Choose, GameAction.TutorialComplete,
            is GameAction.DebugJump, is GameAction.DebugFillOrder -> Unit
        }
        // New tools (room finished, new day, bought) pop into the bubble row.
        if (after.bubble.size > before.bubble.size) sfx += Sfx.BUBBLE_APPEAR
        // An order that just became deliverable chimes once, whatever action completed it.
        if (after.day == before.day && action !is GameAction.Deliver) {
            val becameReady = engine.content.ordersForDay(after.day).any { order ->
                engine.isOrderReady(after, order) && !engine.isOrderReady(before, order)
            }
            if (becameReady) sfx += Sfx.ORDER_READY
        }
        return AudioCues(sfx.distinct(), sting)
    }
}

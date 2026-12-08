package com.example.cathousemerge.game

import kotlinx.serialization.Serializable

/** Single structured analytics event derived deterministically from gameplay or UI lifecycle. */
@Serializable
data class TelemetryEvent(
    val name: String,
    val ts: Long,
    val sessionId: String,
    val day: Int,
    val params: Map<String, String> = emptyMap(),
)

/** Aggregated counters computed from recorded [TelemetryEvent]s for playtest review. */
data class TelemetrySummary(
    val totalEvents: Int,
    val spawns: Int,
    val merges: Int,
    val ordersDelivered: Int,
    val builds: Int,
    val daysCompleted: Int,
    val sells: Int,
    val sellUndos: Int,
    val warehouseExpands: Int,
    val generatorBuys: Int,
    val blockedByReason: Map<String, Int>,
    val dialoguesFinished: Int,
    val dialoguesSkipped: Int,
    val maxDayReached: Int,
) {
    companion object {
        fun fromEvents(events: List<TelemetryEvent>): TelemetrySummary {
            var spawns = 0
            var merges = 0
            var ordersDelivered = 0
            var builds = 0
            var daysCompleted = 0
            var sells = 0
            var sellUndos = 0
            var warehouseExpands = 0
            var generatorBuys = 0
            var dialoguesFinished = 0
            var dialoguesSkipped = 0
            var maxDay = 0
            val blocked = linkedMapOf<String, Int>()

            for (event in events) {
                if (event.day > maxDay) maxDay = event.day
                when (event.name) {
                    "piece_spawn" -> spawns++
                    "piece_merge" -> merges++
                    "order_deliver" -> ordersDelivered++
                    "room_build" -> builds++
                    "day_complete" -> daysCompleted++
                    "item_sell" -> sells++
                    "item_sell_undo" -> sellUndos++
                    "warehouse_expand" -> warehouseExpands++
                    "generator_buy" -> generatorBuys++
                    "action_blocked" -> {
                        val reason = event.params["reason"] ?: "unknown"
                        blocked[reason] = (blocked[reason] ?: 0) + 1
                    }
                    "dialogue_finish" -> {
                        if (event.params["skipped"] == "true") dialoguesSkipped++ else dialoguesFinished++
                    }
                }
            }

            return TelemetrySummary(
                totalEvents = events.size,
                spawns = spawns,
                merges = merges,
                ordersDelivered = ordersDelivered,
                builds = builds,
                daysCompleted = daysCompleted,
                sells = sells,
                sellUndos = sellUndos,
                warehouseExpands = warehouseExpands,
                generatorBuys = generatorBuys,
                blockedByReason = blocked,
                dialoguesFinished = dialoguesFinished,
                dialoguesSkipped = dialoguesSkipped,
                maxDayReached = maxDay,
            )
        }
    }
}

/**
 * Translates one reduced [GameAction] into zero or more [TelemetryEvent]s, mirroring [SoundCues].
 * Pure and deterministic so it can be unit-tested without Android dependencies.
 */
object TelemetryMapper {
    fun forAction(
        engine: GameEngine,
        action: GameAction,
        before: GameState,
        result: GameResult,
        now: Long,
        sessionId: String,
        dayDurationSec: Long? = null,
        dayEnergySpent: Int? = null,
    ): List<TelemetryEvent> {
        val after = result.state
        val rejected = result.message != null
        val events = mutableListOf<TelemetryEvent>()

        fun emit(name: String, day: Int = before.day, params: Map<String, String> = emptyMap()) {
            events += TelemetryEvent(name = name, ts = now, sessionId = sessionId, day = day, params = params)
        }

        fun blocked(actionName: String, reason: String) {
            emit("action_blocked", params = mapOf("action" to actionName, "reason" to reason))
        }

        when (action) {
            is GameAction.Spawn -> when {
                result.effect == GameEffect.SPAWN -> {
                    val generator = before.board.getOrNull(action.index)
                    val params = buildMap {
                        if (generator != null) {
                            put("chain", generator.chain)
                            put("gen_level", generator.level.toString())
                        }
                        put("energy_left", after.energy.toString())
                        result.discovered?.let { put("item_discovered", it) }
                    }
                    emit("piece_spawn", params = params)
                }
                rejected -> {
                    val reason = when {
                        before.energy <= 0 -> "no_energy"
                        before.board.none { it == null } -> "board_full"
                        else -> "config_missing"
                    }
                    blocked("spawn", reason)
                }
            }

            is GameAction.Move -> when {
                result.effect == GameEffect.MERGE -> {
                    val merged = after.board.getOrNull(action.to)
                    if (merged != null) {
                        emit(
                            "piece_merge",
                            params = mapOf(
                                "kind" to merged.kind.name.lowercase(),
                                "chain" to merged.chain,
                                "result_level" to merged.level.toString(),
                                "is_new" to (result.discovered != null).toString(),
                            ),
                        )
                    }
                }
                rejected -> {
                    val source = before.board.getOrNull(action.from)
                    val destination = before.board.getOrNull(action.to)
                    val samePair = source != null && destination != null &&
                        source.chain == destination.chain &&
                        source.kind == destination.kind &&
                        source.level == destination.level
                    val reason = when {
                        samePair && source?.kind == PieceKind.GENERATOR &&
                            source.level >= engine.generatorCap(before.day) -> "gen_cap"
                        samePair && source?.kind == PieceKind.ITEM &&
                            "${source.chain}_${source.level + 1}" !in engine.content.itemById -> "item_max_level"
                        else -> "invalid_merge"
                    }
                    blocked("move", reason)
                }
            }

            is GameAction.TakeBubble -> {
                if (rejected) blocked("take_bubble", "board_full")
            }

            is GameAction.Store -> when {
                after.warehouse.size > before.warehouse.size -> {
                    val stored = before.board.getOrNull(action.index)
                    val params = buildMap {
                        if (stored != null) {
                            put("kind", stored.kind.name.lowercase())
                            put("item_id", stored.itemId)
                        }
                        put("warehouse_used", after.warehouse.size.toString())
                        put("warehouse_cap", after.warehouseCapacity.toString())
                    }
                    emit("warehouse_store", params = params)
                }
                rejected -> {
                    val reason = if (before.day < 4) "locked" else "warehouse_full"
                    blocked("store", reason)
                }
            }

            is GameAction.Retrieve -> when {
                after.warehouse.size < before.warehouse.size -> {
                    emit(
                        "warehouse_retrieve",
                        params = mapOf("warehouse_used" to after.warehouse.size.toString()),
                    )
                }
                rejected -> {
                    val reason = if (before.day < 4) "locked" else "board_full"
                    blocked("retrieve", reason)
                }
            }

            is GameAction.Deliver -> when {
                result.effect == GameEffect.DELIVER -> {
                    val order = engine.content.orderById[action.orderId]
                    val params = buildMap {
                        put("order_id", action.orderId)
                        if (order != null) {
                            put("order_type", order.type)
                            put("reward", order.reward.toString())
                        }
                        put("coins_after", after.coins.toString())
                    }
                    emit("order_deliver", params = params)
                }
                rejected -> blocked("deliver", "order_incomplete")
            }

            GameAction.Build -> when {
                result.effect == GameEffect.BUILD -> {
                    val dayDef = engine.content.day(before.day)
                    emit(
                        "room_build",
                        params = mapOf(
                            "room" to dayDef.room,
                            "step" to dayDef.build.step.toString(),
                            "cost" to dayDef.build.cost.toString(),
                            "coins_after" to after.coins.toString(),
                        ),
                    )
                }
                rejected -> blocked("build", "insufficient_coins")
            }

            GameAction.NextDay -> when {
                result.effect == GameEffect.DAY -> {
                    val completeParams = buildMap {
                        put("completed_game", after.completed.toString())
                        put("coins_end", after.coins.toString())
                        dayDurationSec?.let { put("duration_sec", it.coerceAtLeast(0L).toString()) }
                        dayEnergySpent?.let { put("energy_spent", it.coerceAtLeast(0).toString()) }
                    }
                    emit("day_complete", day = before.day, params = completeParams)
                    if (!after.completed) {
                        val nextDayDef = engine.content.day(after.day)
                        emit(
                            "day_start",
                            day = after.day,
                            params = mapOf(
                                "room" to nextDayDef.room,
                                "energy_after" to after.energy.toString(),
                            ),
                        )
                    }
                }
                rejected -> blocked("next_day", "day_not_ready")
            }

            is GameAction.Sell -> when {
                after.coins > before.coins -> {
                    val piece = before.board.getOrNull(action.index)
                    val price = after.coins - before.coins
                    val wasDemanded = piece != null && piece.itemId in engine.itemDemandFeedback(before)
                    val params = buildMap {
                        if (piece != null) put("item_id", piece.itemId)
                        put("price", price.toString())
                        put("was_demanded", wasDemanded.toString())
                    }
                    emit("item_sell", params = params)
                }
                rejected -> {
                    val reason = if (before.day < 2) "locked" else "generator_unsellable"
                    blocked("sell", reason)
                }
            }

            is GameAction.UndoSell -> {
                if (after.nextUid > before.nextUid) {
                    emit(
                        "item_sell_undo",
                        params = mapOf(
                            "item_id" to "${action.chain}_${action.level}",
                            "price" to action.price.toString(),
                        ),
                    )
                } else if (rejected) {
                    val reason = if (before.coins < action.price) "insufficient_coins" else "board_full"
                    blocked("undo_sell", reason)
                }
            }

            GameAction.ExpandWarehouse -> when {
                after.warehouseCapacity > before.warehouseCapacity -> {
                    emit(
                        "warehouse_expand",
                        params = mapOf(
                            "new_capacity" to after.warehouseCapacity.toString(),
                            "price" to (before.coins - after.coins).toString(),
                        ),
                    )
                }
                rejected -> {
                    val reason = when {
                        before.day < 4 -> "locked"
                        before.warehouseCapacity >= 12 -> "max_capacity"
                        else -> "insufficient_coins"
                    }
                    blocked("expand_warehouse", reason)
                }
            }

            is GameAction.BuyGenerator -> when {
                after.purchasedGenerators > before.purchasedGenerators -> {
                    emit(
                        "generator_buy",
                        params = mapOf(
                            "chain" to action.chain,
                            "price" to (before.coins - after.coins).toString(),
                            "total_purchased" to after.purchasedGenerators.toString(),
                        ),
                    )
                }
                rejected -> {
                    val reason = if (before.day < 4) "locked" else "insufficient_coins"
                    blocked("buy_generator", reason)
                }
            }

            GameAction.TutorialComplete -> {
                if (!before.tutorialDone && after.tutorialDone) {
                    emit("tutorial_complete")
                }
            }

            is GameAction.Choose -> {
                if (after.choices != before.choices) {
                    emit("dialogue_choice", params = mapOf("scene_id" to action.sceneId))
                }
            }

            is GameAction.SeenDialogue,
            GameAction.DebugEnergy,
            GameAction.DebugCoins,
            is GameAction.DebugJump,
            is GameAction.DebugFillOrder -> Unit
        }

        return events
    }
}

package com.example.cathousemerge

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.cathousemerge.audio.GameAudio
import com.example.cathousemerge.data.GameAnalytics
import com.example.cathousemerge.data.LocalTelemetryRepository
import com.example.cathousemerge.data.SaveRepository
import com.example.cathousemerge.data.SettingsRepository
import com.example.cathousemerge.game.ContentParser
import com.example.cathousemerge.game.GameAction
import com.example.cathousemerge.game.GameContent
import com.example.cathousemerge.game.GameEffect
import com.example.cathousemerge.game.GameEngine
import com.example.cathousemerge.game.GameSettings
import com.example.cathousemerge.game.GameState
import com.example.cathousemerge.game.MAX_ENERGY
import com.example.cathousemerge.game.SoundCues
import com.example.cathousemerge.game.TelemetryEvent
import com.example.cathousemerge.game.TelemetryMapper
import com.example.cathousemerge.game.TelemetrySummary
import com.example.cathousemerge.game.awayMessage
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GameUiState(
    val content: GameContent? = null,
    val game: GameState? = null,
    val settings: GameSettings = GameSettings(),
    val message: String? = null,
    val messageId: Long = 0,
    val messageEffect: GameEffect? = null,
    val discovery: String? = null,
    val discoveryId: Long = 0,
    val error: String? = null,
)

@OptIn(FlowPreview::class)
class GameViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableUi = MutableStateFlow(GameUiState())
    val ui = mutableUi.asStateFlow()
    private val mutableEffects = MutableSharedFlow<GameEffect>(extraBufferCapacity = 8)
    val effects = mutableEffects.asSharedFlow()
    private val settingsRepository = SettingsRepository(application)
    val analytics: GameAnalytics = LocalTelemetryRepository(application)
    /** Lives as long as the game state so music keeps playing across configuration changes. */
    val audio = GameAudio(application)
    private var engine: GameEngine? = null
    private var repository: SaveRepository? = null
    private var sessionId: String = UUID.randomUUID().toString().take(8)
    private var sessionStartedAt: Long? = null
    private var dayStartedAt: Long = System.currentTimeMillis()
    private var dayEnergySpent: Int = 0

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings -> mutableUi.update { it.copy(settings = settings) } }
        }
        viewModelScope.launch {
            try {
                val content = withContext(Dispatchers.IO) {
                    ContentParser.parse { filename -> application.assets.open("content/$filename").bufferedReader().use { it.readText() } }
                }
                val gameEngine = GameEngine(content)
                val saveRepository = SaveRepository(application, content)
                val loaded = withContext(Dispatchers.IO) { saveRepository.load() }
                val now = System.currentTimeMillis()
                val backfilled = gameEngine.withDiscoveryBackfill(loaded.state ?: gameEngine.newGame(now))
                val game = gameEngine.recoverEnergy(backfilled, now)
                engine = gameEngine
                repository = saveRepository
                dayStartedAt = now
                mutableUi.update { it.copy(content = content, game = game) }
                if (loaded.state == null) {
                    recordEvent(
                        name = "day_start",
                        day = game.day,
                        params = mapOf(
                            "room" to content.day(game.day).room,
                            "energy_after" to game.energy.toString(),
                        ),
                    )
                }
                if (loaded.recoveredFromDamage) showMessage("存档读取失败，已保留原文件并开启新旅程")
            } catch (error: Exception) {
                mutableUi.update { it.copy(error = error.message ?: "游戏内容加载失败") }
            }
        }
        viewModelScope.launch {
            ui.map { it.game }.filterNotNull().distinctUntilChanged().debounce(350).collect {
                withContext(Dispatchers.IO) { flushSave() }
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(1_000)
                refreshEnergy()
            }
        }
    }

    fun dispatch(action: GameAction) {
        val state = mutableUi.value.game ?: return
        val gameEngine = engine ?: return
        val now = System.currentTimeMillis()
        val result = gameEngine.reduce(state, action, now)
        updateGame(result.state)
        val dayDurationSec = ((now - dayStartedAt) / 1000L).coerceAtLeast(0L)
        val events = TelemetryMapper.forAction(
            engine = gameEngine,
            action = action,
            before = state,
            result = result,
            now = now,
            sessionId = sessionId,
            dayDurationSec = dayDurationSec,
            dayEnergySpent = dayEnergySpent,
        )
        if (action is GameAction.Spawn && result.effect == GameEffect.SPAWN) {
            dayEnergySpent++
        } else if (action is GameAction.NextDay && result.effect == GameEffect.DAY) {
            dayStartedAt = now
            dayEnergySpent = 0
        }
        if (events.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) { analytics.recordAll(events) }
        }
        val cues = SoundCues.forAction(gameEngine, action, state, result)
        cues.sfx.forEach(audio::play)
        cues.sting?.let(audio::playSting)
        if (!(action is GameAction.Deliver && result.effect == null)) {
            result.message?.let { showMessage(it, result.effect) }
        }
        result.discovered?.let { itemId ->
            mutableUi.update { it.copy(discovery = itemId, discoveryId = it.discoveryId + 1) }
        }
        result.effect?.let(mutableEffects::tryEmit)
    }

    fun changeSettings(settings: GameSettings) {
        mutableUi.update { it.copy(settings = settings) }
        viewModelScope.launch {
            try {
                settingsRepository.save(settings)
            } catch (error: Exception) {
                showMessage("设置暂时无法保存")
            }
        }
    }

    fun reset() {
        val prevDay = mutableUi.value.game?.day ?: 1
        val now = System.currentTimeMillis()
        val state = engine?.newGame(now) ?: return
        dayStartedAt = now
        dayEnergySpent = 0
        updateGame(state)
        flushSave()
        recordEvent("game_reset", day = prevDay, params = mapOf("from_day" to prevDay.toString()))
        mutableUi.update { it.copy(message = null, messageId = it.messageId + 1, messageEffect = null) }
    }

    override fun onCleared() {
        audio.release()
        super.onCleared()
    }

    fun clearMessage() { mutableUi.update { it.copy(message = null, messageEffect = null) } }

    fun clearDiscovery() { mutableUi.update { it.copy(discovery = null) } }

    private var pausedAt: Long? = null

    fun markPaused() {
        pausedAt = System.currentTimeMillis()
    }

    fun refreshEnergy() {
        val now = System.currentTimeMillis()
        val awayStart = pausedAt
        pausedAt = null
        val state = mutableUi.value.game ?: return
        if (state.energy >= MAX_ENERGY) return
        val recovered = engine?.recoverEnergy(state, now) ?: return
        val gained = recovered.energy - state.energy
        updateGame(recovered)
        if (awayStart != null) {
            if (gained > 0) {
                val awayMin = ((now - awayStart) / 60_000L).coerceAtLeast(1L)
                recordEvent(
                    "away_return",
                    day = recovered.day,
                    params = mapOf(
                        "away_min" to awayMin.toString(),
                        "energy_recovered" to gained.toString(),
                    ),
                )
            }
            awayMessage(gained, now - awayStart, recovered.energy >= MAX_ENERGY)?.let { showMessage(it) }
        }
    }

    fun trackScreen(screen: String) {
        recordEvent("screen_view", params = mapOf("screen" to screen))
    }

    fun trackDialogueFinish(sceneId: String, skipped: Boolean, durationMs: Long) {
        val durationSec = (durationMs.coerceAtLeast(0L) / 1000L)
        recordEvent(
            "dialogue_finish",
            params = mapOf(
                "scene_id" to sceneId,
                "skipped" to skipped.toString(),
                "duration_sec" to durationSec.toString(),
            ),
        )
    }

    fun onSessionStart() {
        sessionId = UUID.randomUUID().toString().take(8)
        sessionStartedAt = System.currentTimeMillis()
        recordEvent("session_start")
    }

    fun onSessionEnd() {
        val started = sessionStartedAt ?: return
        val sessionSec = ((System.currentTimeMillis() - started) / 1000L).coerceAtLeast(0L)
        sessionStartedAt = null
        recordEvent("session_end", params = mapOf("session_sec" to sessionSec.toString()))
    }

    fun telemetrySummary(): TelemetrySummary = analytics.summary()

    fun exportTelemetry(): String = analytics.exportJsonl()

    fun clearTelemetry() {
        viewModelScope.launch(Dispatchers.IO) { analytics.clear() }
    }

    fun telemetryFilePath(): String = analytics.filePath()

    private fun recordEvent(
        name: String,
        day: Int = mutableUi.value.game?.day ?: 1,
        params: Map<String, String> = emptyMap(),
    ) {
        val event = TelemetryEvent(
            name = name,
            ts = System.currentTimeMillis(),
            sessionId = sessionId,
            day = day,
            params = params,
        )
        viewModelScope.launch(Dispatchers.IO) { analytics.record(event) }
    }

    fun flushSave() {
        val state = mutableUi.value.game ?: return
        try {
            // Read the newest state inside the serialized IO write to avoid an older queued write.
            repository?.saveLatest { mutableUi.value.game ?: state }
        } catch (error: Exception) {
            showMessage("保存失败，请检查设备剩余空间")
        }
    }

    private fun updateGame(state: GameState) {
        if (state == mutableUi.value.game) return
        mutableUi.update { it.copy(game = state) }
    }

    private fun showMessage(message: String, effect: GameEffect? = null) {
        mutableUi.update { it.copy(message = message, messageId = it.messageId + 1, messageEffect = effect) }
    }
}

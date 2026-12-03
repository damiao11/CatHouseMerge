package com.example.cathousemerge

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.cathousemerge.audio.GameAudio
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
import com.example.cathousemerge.game.awayMessage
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
    /** Lives as long as the game state so music keeps playing across configuration changes. */
    val audio = GameAudio(application)
    private var engine: GameEngine? = null
    private var repository: SaveRepository? = null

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
                mutableUi.update { it.copy(content = content, game = game) }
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
        val result = gameEngine.reduce(state, action)
        updateGame(result.state)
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
        val state = engine?.newGame(System.currentTimeMillis()) ?: return
        updateGame(state)
        flushSave()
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
            awayMessage(gained, now - awayStart, recovered.energy >= MAX_ENERGY)?.let { showMessage(it) }
        }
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

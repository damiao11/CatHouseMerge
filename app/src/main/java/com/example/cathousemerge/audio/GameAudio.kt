package com.example.cathousemerge.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.staticCompositionLocalOf
import com.example.cathousemerge.game.Ambience
import com.example.cathousemerge.game.MusicTrack
import com.example.cathousemerge.game.Sfx
import com.example.cathousemerge.game.Sting
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the UI talks to. Previews and screen tests get [None], so they stay silent. */
interface GameAudioSink {
    fun play(sfx: Sfx)
    fun setScene(music: MusicTrack?, ambience: Ambience?, ducked: Boolean)

    object None : GameAudioSink {
        override fun play(sfx: Sfx) = Unit
        override fun setScene(music: MusicTrack?, ambience: Ambience?, ducked: Boolean) = Unit
    }
}

val LocalGameAudio = staticCompositionLocalOf<GameAudioSink> { GameAudioSink.None }

/**
 * Plays the shipped audio (docs/15): SoundPool for short effects, one MediaPlayer each for the
 * music loop, the ambience loop and a one-shot sting. Every call is made on the main thread, and
 * no failure here is allowed to stop the game: a missing decoder just means silence.
 */
class GameAudio(context: Context) : GameAudioSink {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = app.getSystemService(AudioManager::class.java)

    private val pool: SoundPool? = runCatching {
        SoundPool.Builder().setMaxStreams(MAX_STREAMS).setAudioAttributes(attributes(AudioAttributes.CONTENT_TYPE_SONIFICATION)).build()
    }.onFailure { Log.w(TAG, "SoundPool unavailable, effects muted", it) }.getOrNull()
    private val sampleIds = ConcurrentHashMap<Sfx, Int>()
    private val loadedSamples = ConcurrentHashMap.newKeySet<Int>()
    private val lastPlayedAt = LongArray(Sfx.entries.size)

    private var sfxVolume = 0.7f
    private var musicVolume = 0.7f
    private var foreground = false
    private var focusLost = false
    private var focusHeld = false

    private val music = LoopChannel("music")
    private val ambience = LoopChannel("ambience")
    private var stingPlayer: MediaPlayer? = null
    private val dialogueDuck = Level(1f)
    private val stingDuck = Level(1f)
    private val focusDuck = Level(1f)
    private var ducked = false

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes(AudioAttributes.CONTENT_TYPE_MUSIC))
        .setOnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    focusLost = false
                    focusDuck.animateTo(1f, RESTORE_MS)
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> focusDuck.animateTo(0.3f, DUCK_MS)
                AudioManager.AUDIOFOCUS_LOSS -> {
                    focusLost = true
                    focusHeld = false
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> focusLost = true
            }
            refreshPlayback()
        }
        .build()

    init {
        pool?.setOnLoadCompleteListener { _, sampleId, status -> if (status == 0) loadedSamples += sampleId }
        if (pool != null) scope.launch(Dispatchers.IO) {
            // Decoding is serial and can take a few seconds on slow devices; the title screen covers it,
            // and the sounds heard first and most often go to the front of the queue.
            (LOAD_FIRST + Sfx.entries.filterNot { it in LOAD_FIRST }).forEach { sfx ->
                runCatching { app.assets.openFd(asset(sfx.file)).use { pool.load(it, 1) } }
                    .onSuccess { sampleIds[sfx] = it }
                    .onFailure { Log.w(TAG, "Missing ${sfx.file}", it) }
            }
        }
    }

    /** Effects that finished decoding; exposed for the device test. */
    internal val loadedEffectCount: Int get() = Sfx.entries.count { sfx -> sampleIds[sfx]?.let { it in loadedSamples } == true }
    internal val currentMusic: String? get() = music.file
    internal val currentAmbience: String? get() = ambience.file
    internal val isMusicPlaying: Boolean get() = runCatching { music.player?.isPlaying == true }.getOrDefault(false)

    override fun play(sfx: Sfx) {
        if (!foreground || sfxVolume <= 0f) return
        val pool = pool ?: return
        val sample = sampleIds[sfx]?.takeIf { it in loadedSamples } ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastPlayedAt[sfx.ordinal] < REPEAT_GUARD_MS) return
        lastPlayedAt[sfx.ordinal] = now
        // ±3% pitch so a run of identical merges does not sound mechanical (docs/15 §2).
        val rate = if (sfx == Sfx.TEXT_BLIP) 1f else 0.97f + Random.nextFloat() * 0.06f
        val gain = loudness(sfxVolume)
        pool.play(sample, gain, gain, if (sfx == Sfx.TEXT_BLIP) 0 else 1, 0, rate)
    }

    override fun setScene(music: MusicTrack?, ambience: Ambience?, ducked: Boolean) {
        this.music.switchTo(music?.file)
        this.ambience.switchTo(ambience?.file)
        if (ducked != this.ducked) {
            this.ducked = ducked
            // Dialogue: -6 dB within 200 ms, back within 400 ms.
            dialogueDuck.animateTo(if (ducked) 0.5f else 1f, if (ducked) DUCK_MS else RESTORE_MS)
        }
    }

    fun playSting(sting: Sting) {
        if (!canPlayMusic()) return
        scope.launch {
            val player = openPlayer(sting.file, loop = false) ?: return@launch
            stingPlayer?.release()
            stingPlayer = player
            player.setOnCompletionListener {
                it.release()
                if (stingPlayer === it) {
                    stingPlayer = null
                    stingDuck.animateTo(1f, 600)
                }
            }
            stingDuck.animateTo(0.25f, 150)
            player.setVolume(loudness(musicVolume), loudness(musicVolume))
            runCatching { player.start() }
        }
    }

    fun setVolumes(music: Float, sfx: Float) {
        val nextMusic = music.coerceIn(0f, 1f)
        val nextSfx = sfx.coerceIn(0f, 1f)
        if (nextMusic == musicVolume && nextSfx == sfxVolume) return
        val musicTurnedOn = musicVolume <= 0f && nextMusic > 0f
        musicVolume = nextMusic
        sfxVolume = nextSfx
        applyMusicVolume()
        refreshPlayback(claimFocus = musicTurnedOn)
    }

    fun setForeground(foreground: Boolean) {
        this.foreground = foreground
        if (foreground) {
            pool?.autoResume()
        } else {
            pool?.autoPause()
        }
        refreshPlayback(claimFocus = foreground)
    }

    fun release() {
        scope.cancel()
        music.releaseNow()
        ambience.releaseNow()
        stingPlayer?.release()
        stingPlayer = null
        pool?.release()
        abandonFocus()
    }

    private fun canPlayMusic(): Boolean = foreground && !focusLost && musicVolume > 0f

    /**
     * Focus is only claimed when the game comes to the front or music is switched back on, never
     * on a routine refresh, so music another app started afterwards is not interrupted.
     */
    private fun refreshPlayback(claimFocus: Boolean = false) {
        if (claimFocus && foreground && musicVolume > 0f && !focusHeld) requestFocus()
        if ((!foreground || musicVolume <= 0f) && focusHeld) abandonFocus()
        val play = canPlayMusic()
        music.setPlaying(play)
        ambience.setPlaying(play)
        stingPlayer?.let { player ->
            runCatching { if (play) player.start() else if (player.isPlaying) player.pause() }
        }
    }

    private fun requestFocus() {
        val granted = runCatching { audioManager?.requestAudioFocus(focusRequest) }.getOrNull()
        focusHeld = granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        focusLost = !focusHeld && granted != null
    }

    private fun abandonFocus() {
        runCatching { audioManager?.abandonAudioFocusRequest(focusRequest) }
        focusHeld = false
    }

    private fun applyMusicVolume() {
        music.applyVolume()
        ambience.applyVolume()
        stingPlayer?.let { runCatching { it.setVolume(loudness(musicVolume), loudness(musicVolume)) } }
    }

    /** Prepares off the main thread; a cancelled caller still releases what was opened. */
    private suspend fun openPlayer(file: String, loop: Boolean): MediaPlayer? {
        var created: MediaPlayer? = null
        try {
            withContext(NonCancellable + Dispatchers.IO) { created = createPlayer(file, loop) }
        } catch (cancelled: CancellationException) {
            created?.release()
            throw cancelled
        }
        return created
    }

    private fun createPlayer(file: String, loop: Boolean): MediaPlayer? = runCatching {
        MediaPlayer().apply {
            setAudioAttributes(attributes(AudioAttributes.CONTENT_TYPE_MUSIC))
            app.assets.openFd(asset(file)).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            isLooping = loop
            prepare()
        }
    }.onFailure { Log.w(TAG, "Cannot open $file", it) }.getOrNull()

    /** One looping MediaPlayer that crossfades (300 ms out, 300 ms in) whenever its file changes. */
    private inner class LoopChannel(private val name: String) {
        var file: String? = null
            private set
        var player: MediaPlayer? = null
            private set
        private var level = 0f
        private var job: Job? = null

        fun switchTo(next: String?) {
            if (next == file) return
            file = next
            job?.cancel()
            job = scope.launch {
                player?.let { fade(0f) }
                player?.release()
                player = null
                if (next == null) return@launch
                val created = openPlayer(next, loop = true) ?: return@launch
                if (!isActive || file != next) {
                    created.release()
                    return@launch
                }
                player = created
                level = 0f
                applyVolume()
                setPlaying(canPlayMusic())
                fade(1f)
            }
        }

        fun setPlaying(play: Boolean) {
            val player = player ?: return
            runCatching { if (play && !player.isPlaying) player.start() else if (!play && player.isPlaying) player.pause() }
                .onFailure { Log.w(TAG, "$name playback state", it) }
        }

        fun applyVolume() {
            val gain = loudness(musicVolume) * dialogueDuck.value * stingDuck.value * focusDuck.value * level
            player?.let { runCatching { it.setVolume(gain, gain) } }
        }

        fun releaseNow() {
            job?.cancel()
            player?.release()
            player = null
        }

        private suspend fun fade(target: Float) {
            val start = level
            val steps = max(1, (CROSSFADE_MS / FRAME_MS).toInt())
            for (step in 1..steps) {
                level = start + (target - start) * step / steps
                applyVolume()
                delay(FRAME_MS)
            }
        }
    }

    /** A 0..1 multiplier on the music bus that eases to a new value and re-applies the volume. */
    private inner class Level(initial: Float) {
        var value = initial
            private set
        private var job: Job? = null

        fun animateTo(target: Float, durationMs: Long) {
            job?.cancel()
            job = scope.launch {
                val start = value
                val steps = max(1, (durationMs / FRAME_MS).toInt())
                for (step in 1..steps) {
                    value = start + (target - start) * step / steps
                    applyMusicVolume()
                    delay(FRAME_MS)
                }
            }
        }
    }

    private companion object {
        const val TAG = "GameAudio"
        const val MAX_STREAMS = 8
        const val REPEAT_GUARD_MS = 60L
        const val CROSSFADE_MS = 300L
        const val DUCK_MS = 200L
        const val RESTORE_MS = 400L
        const val FRAME_MS = 16L

        val LOAD_FIRST = listOf(
            Sfx.UI_TAP, Sfx.UI_BACK, Sfx.DIALOG_OPEN, Sfx.TEXT_BLIP, Sfx.CAT_ORANGE, Sfx.BUBBLE_PLACE,
            Sfx.GEN_TAP_WOOD, Sfx.ITEM_PICK, Sfx.ITEM_DROP, Sfx.MERGE_LOW, Sfx.MERGE_MID, Sfx.MERGE_INVALID,
        )

        fun asset(file: String) = "audio/$file"

        fun attributes(contentType: Int): AudioAttributes =
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(contentType).build()

        /** Sliders are linear; ears are not. A squared curve keeps the lower half of the slider useful. */
        fun loudness(volume: Float): Float = volume * volume
    }
}

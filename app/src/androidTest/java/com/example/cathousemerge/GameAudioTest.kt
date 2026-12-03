package com.example.cathousemerge

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.cathousemerge.audio.GameAudio
import com.example.cathousemerge.game.Ambience
import com.example.cathousemerge.game.GameSettings
import com.example.cathousemerge.game.MusicTrack
import com.example.cathousemerge.game.Sfx
import com.example.cathousemerge.ui.CatTheme
import com.example.cathousemerge.ui.SettingsScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GameAudioTest {
    @get:Rule val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    /**
     * SoundPool decodes and MediaPlayer prepares on platform threads in real time, outside the
     * Compose clock, so this polls the real clock instead of advancing a virtual one.
     */
    private fun waitFor(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (!onMain(condition)) {
            check(SystemClock.uptimeMillis() < deadline) { "等待超时：$what" }
            SystemClock.sleep(50)
        }
    }

    @Test
    fun packagedAudioDecodesAndMusicFollowsSceneAndVolume() {
        val audio = onMain { GameAudio(ApplicationProvider.getApplicationContext()) }
        try {
            onMain {
                audio.setForeground(true)
                audio.setVolumes(music = 0.05f, sfx = 0.05f)
                audio.setScene(MusicTrack.DAY, Ambience.RAIN, ducked = false)
            }
            // The emulator's software codec needs ~0.5 s per clip, so the full set gets a generous budget.
            val started = SystemClock.uptimeMillis()
            waitFor("全部音效解码", timeoutMs = 60_000) { audio.loadedEffectCount == Sfx.entries.size }
            android.util.Log.i("GameAudioTest", "all effects decoded in ${SystemClock.uptimeMillis() - started} ms")
            waitFor("白天音乐开始播放") { audio.isMusicPlaying }
            assertEquals(MusicTrack.DAY.file, onMain { audio.currentMusic })
            assertEquals(Ambience.RAIN.file, onMain { audio.currentAmbience })

            onMain { audio.setScene(MusicTrack.NIGHT, null, ducked = true) }
            assertEquals(MusicTrack.NIGHT.file, onMain { audio.currentMusic })
            assertEquals(null, onMain { audio.currentAmbience })
            waitFor("夜晚音乐交叉淡入") { audio.isMusicPlaying }

            // Music at zero pauses the loop instead of playing it silently; going to the background does too.
            onMain { audio.setVolumes(music = 0f, sfx = 0.05f) }
            assertFalse(onMain { audio.isMusicPlaying })
            onMain { audio.setVolumes(music = 0.05f, sfx = 0.05f) }
            waitFor("恢复音量后继续播放") { audio.isMusicPlaying }
            onMain { audio.setForeground(false) }
            assertFalse(onMain { audio.isMusicPlaying })
        } finally {
            onMain { audio.release() }
        }
    }

    @Test
    fun settingsKeepSeparateMusicAndEffectVolumes() {
        var settings by mutableStateOf(GameSettings(musicVolume = 0.7f, soundVolume = 0.7f, reducedMotion = true))
        compose.setContent { CatTheme { SettingsScreen(settings, { settings = it }, {}, {}) } }
        compose.onNodeWithTag("music_volume").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("sound_volume").assertIsDisplayed()

        compose.onNodeWithTag("music_volume").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        compose.waitForIdle()
        assertEquals(0f, settings.musicVolume)
        assertEquals(0.7f, settings.soundVolume)
        compose.onNodeWithText("关闭").assertIsDisplayed()
        assertTrue(settings.soundVolume > 0f)
    }
}

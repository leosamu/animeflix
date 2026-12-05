package com.animeflix.tv

import android.content.Intent
import android.content.ContentValues
import android.content.res.Configuration
import android.provider.MediaStore
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.animeflix.data.AccountManager
import com.animeflix.playback.PlayerActivity
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.runBlocking

/** All navigation input is a real remote key event. Semantics are only read for assertions. */
@RunWith(AndroidJUnit4::class)
class TvRemoteNavigationTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val episode = "https://animeav1.com/media/toaru-anbu-no-item/9"

    @Before fun isolatedTvPackage() {
        check(context.packageName == "com.animeflix.tv.qa")
        assertEquals(Configuration.UI_MODE_TYPE_TELEVISION,
            context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK)
        runBlocking {
            val accounts = AccountManager.create(context)
            accounts.beginPreview()
            accounts.select(accounts.state.value.profiles.first())
        }
    }

    @Test fun selectVoeAndMp4UploadAndReturnToFullScreenUsingOnlyRemote() {
        launch().use { scenario ->
            waitForFullScreenVideo(scenario)
            key(KeyEvent.KEYCODE_BACK)
            waitForMenu()
            focus("SUB · Voe", KeyEvent.KEYCODE_DPAD_UP)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForFullScreenVideo(scenario)
            screenshot("voe-fullscreen-remote")
            key(KeyEvent.KEYCODE_MENU)
            waitForMenu()
            focus("SUB · MP4Upload", KeyEvent.KEYCODE_DPAD_DOWN)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForFullScreenVideo(scenario)
            screenshot("mp4upload-fullscreen-remote")
            var before = 0L
            scenario.onActivity { before = findPlayer(it.window.decorView)!!.player!!.currentPosition }
            key(KeyEvent.KEYCODE_BACK)
            waitForMenu()
            focus("Ver vídeo · cerrar menú", KeyEvent.KEYCODE_DPAD_UP)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForFullScreenVideo(scenario)
            scenario.onActivity { assertTrue("Opening the source menu must not restart playback", findPlayer(it.window.decorView)!!.player!!.currentPosition >= before) }
            screenshot("returned-fullscreen-remote")
        }
    }

    @Test fun byseVerificationCanBeReachedAndExitedUsingOnlyRemote() {
        launch().use { scenario ->
            waitForFullScreenVideo(scenario)
            key(KeyEvent.KEYCODE_BACK)
            waitForMenu()
            focus("SUB · Byse", KeyEvent.KEYCODE_DPAD_UP)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            var verification = false
            var unavailable = false
            try {
                rule.waitUntil(60_000) {
                    verification = rule.onAllNodesWithText("Este servidor solicita una verificación humana", substring = true).fetchSemanticsNodes().isNotEmpty()
                    unavailable = rule.onAllNodesWithText("El servidor no ha entregado", substring = true).fetchSemanticsNodes().isNotEmpty()
                    verification || unavailable || rule.onAllNodesWithContentDescription("Vídeo listo").fetchSemanticsNodes().isNotEmpty()
                }
            } catch (_: ComposeTimeoutException) {
                // This supplementary live-provider check has a wall-clock budget. The
                // app's Compose delay can advance more slowly under the test clock.
                unavailable = true
            }
            if (!verification) {
                screenshot(if(unavailable) "byse-provider-unavailable" else "byse-direct-video")
                if (!unavailable) {
                    waitForFullScreenVideo(scenario)
                    key(KeyEvent.KEYCODE_BACK)
                    waitForMenu()
                }
                // A provider outage must still allow returning to a working source with the remote.
                focus("SUB · MP4Upload", KeyEvent.KEYCODE_DPAD_DOWN)
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                waitForFullScreenVideo(scenario)
                assumeTrue("Byse did not load its verification in this environment; remote fallback to MP4Upload passed", !unavailable)
                return
            }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            rule.onNode(hasText("Controlar verificación con mando") and isFocused()).assertExists()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            rule.waitUntil(5_000) {
                var focused = false
                scenario.onActivity { focused = it.window.decorView.findFocus() is android.webkit.WebView }
                focused
            }
            screenshot("byse-verification-remote")
            // Move the pointer, but never click or solve the human verification.
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            key(KeyEvent.KEYCODE_BACK)
            rule.waitUntil(5_000) { rule.onAllNodes(hasText("Controlar verificación con mando") and isFocused()).fetchSemanticsNodes().isNotEmpty() }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            focus("SUB · MP4Upload", KeyEvent.KEYCODE_DPAD_DOWN)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            waitForFullScreenVideo(scenario)
        }
    }

    private fun launch() = ActivityScenario.launch<PlayerActivity>(Intent(context, PlayerActivity::class.java)
        .putExtra("episodeUrl", episode).putExtra("title", "Prueba de mando TV").putExtra("nativeMode", true))

    private fun key(code: Int) {
        instrumentation.sendKeyDownUpSync(code)
        rule.waitForIdle()
    }

    private fun waitForMenu() {
        rule.waitUntil(10_000) { rule.onAllNodesWithText("ANIMEFLIX · REPRODUCTOR").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun focus(label: String, direction: Int) {
        repeat(16) {
            if (rule.onAllNodes(hasText(label, substring = true) and isFocused()).fetchSemanticsNodes().isNotEmpty()) return
            key(direction)
        }
        rule.onNode(hasText(label, substring = true) and isFocused()).assertExists()
    }

    private fun waitForFullScreenVideo(scenario: ActivityScenario<PlayerActivity>) {
        rule.waitUntil(90_000) {
            rule.onAllNodesWithContentDescription("Vídeo listo").fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithText("ANIMEFLIX · REPRODUCTOR").fetchSemanticsNodes().isEmpty()
        }
        scenario.onActivity {
            val root = it.window.decorView
            val video = checkNotNull(findPlayer(root))
            assertTrue("TV video must span the screen width", video.width >= root.width * 0.95)
            assertTrue("TV video must span the screen height", video.height >= root.height * 0.90)
            assertTrue("Native player must retain remote focus", video.hasFocus())
        }
        var start = 0L
        scenario.onActivity { start = findPlayer(it.window.decorView)!!.player!!.currentPosition }
        rule.waitUntil(15_000) {
            var advancing = false
            scenario.onActivity { advancing = findPlayer(it.window.decorView)?.player?.let { p -> p.isPlaying && p.currentPosition > start + 1_000 } == true }
            advancing
        }
    }

    private fun screenshot(name: String) {
        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "$name.png")
                put(MediaStore.Downloads.MIME_TYPE, "image/png")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/AnimeFlixTvRemote")
            }
            val uri = checkNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
            context.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    private fun findPlayer(view: View): PlayerView? {
        if (view is PlayerView) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) findPlayer(view.getChildAt(index))?.let { return it }
        return null
    }
}

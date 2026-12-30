package com.chaosparty.app.record

import android.Manifest
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.chaosparty.app.R
import com.chaosparty.app.core.design.ChaosBackground
import com.chaosparty.app.core.design.ChaosTheme
import com.chaosparty.app.domain.model.AgeTier
import com.chaosparty.app.features.charades.CharadesContent
import com.chaosparty.app.features.charades.record.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Fake camera: writes a small file, records what the overlay showed, and finishes when asked. */
class FakeCamera(private val overlay: ClipOverlayHolder) : ClipBackend {
    override val hasFrontCamera = true
    var listener: ClipBackend.Listener? = null
    var file: File? = null
    var withAudio = false
    var stops = 0
    val overlaysSeen = mutableListOf<ClipOverlay>()
    override fun start(file: File, withAudio: Boolean, listener: ClipBackend.Listener) {
        this.file = file; this.withAudio = withAudio; this.listener = listener
        file.parentFile?.mkdirs(); file.writeBytes(ByteArray(2 * 1024 * 1024))
    }
    override fun stop() { stops++; listener?.onFinished(RecordingResult(true, 63_000, file!!.length(), withAudio)) }
    fun frame() { overlaysSeen += overlay.value }
}

/** Screenshots go to app/build/screens so they can be checked by eye. */
fun saveShot(bmp: Bitmap, name: String) {
    val dir = File("build/screens").apply { mkdirs() }
    File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class RecordUiBase {
    @get:Rule val rule = createComposeRule()
    var camera: FakeCamera? = null
    val app: Application get() = ApplicationProvider.getApplicationContext()

    @Before fun grant() { shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO) }

    fun launch() {
        rule.mainClock.autoAdvance = false
        rule.setContent { ChaosTheme { CharadesContent(AgeTier.KIDS, onBack = {}, clipBackend = { o -> FakeCamera(o).also { camera = it } }) } }
        rule.mainClock.advanceTimeBy(500)
    }

    fun shot(name: String) = saveShot(rule.onRoot().captureToImage().asAndroidBitmap(), name)

    /** Opt in, start, let the camera start, and run into the play phase. */
    fun startRecordedRound() {
        rule.onNodeWithText("Record this round").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("START").performClick()
        rule.mainClock.advanceTimeBy(500)
        camera!!.listener!!.onStarted()
        rule.mainClock.advanceTimeBy(1_000)
        camera!!.frame()
        rule.mainClock.advanceTimeBy(2_700)
        camera!!.frame()
    }
}

@Config(qualifiers = "w360dp-h640dp-port")
class RecordRoundUiPhoneTest : RecordUiBase() {
    @Test fun `opt in, record a round, then replay save share and delete the clip`() {
        launch()
        shot("phone-360x640-1-pick-off")
        startRecordedRound()
        assertTrue(camera!!.withAudio)
        rule.onNodeWithContentDescription("Recording. Tap to stop and discard").assertExists()
        // The clip overlay follows the screen: countdown first, then the live word.
        assertEquals(3, camera!!.overlaysSeen.first().countdown)
        val live = camera!!.overlaysSeen.last()
        assertNull(live.countdown)
        assertTrue(live.word.isNotBlank())
        rule.onNodeWithText(live.word).assertExists()

        rule.onNodeWithText("Got it ✅").performClick() // taps go through the badge-free area
        rule.mainClock.advanceTimeBy(800)
        camera!!.frame()
        assertEquals(1, camera!!.overlaysSeen.last().correct)

        rule.mainClock.advanceTimeBy(61_000)
        rule.waitForIdle()
        assertEquals(1, camera!!.stops)
        rule.onNodeWithText("Time's up!").assertExists()
        rule.onNodeWithText("Share").assertExists()
        rule.onNodeWithText("Save").assertExists()
        rule.onNodeWithContentDescription("Play clip").assertExists()
        rule.onNodeWithText("Record next round").assertExists()
        shot("phone-360x640-3-done-clip")

        rule.onNodeWithText("Share").performClick()
        rule.mainClock.advanceTimeBy(100)
        val chooser = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION") val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals("video/mp4", send.type)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)

        val file = camera!!.file!!
        assertTrue(file.exists())
        rule.onNodeWithText("Delete").performClick()
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Delete this clip?").assertExists()
        shot("phone-360x640-4-delete-confirm")
        rule.onAllNodesWithText("Delete").onLast().performClick()
        rule.mainClock.advanceTimeBy(300)
        assertFalse(file.exists())
        rule.onNodeWithText("Share").assertDoesNotExist()
    }

    @Test fun `opt-in switch shows the privacy note and turns on`() {
        launch()
        rule.onNodeWithText(app.getString(R.string.record_privacy_note), substring = true).assertExists()
        rule.onNodeWithText("Record this round").performClick()
        rule.mainClock.advanceTimeBy(300)
        shot("phone-360x640-2-pick-on")
        rule.onNodeWithText("START").performClick()
        rule.mainClock.advanceTimeBy(500)
        assertNotNull("opting in starts the camera with the round", camera!!.file)
    }

    @Test fun `stopping from the REC badge discards the clip and the round goes on`() {
        launch()
        startRecordedRound()
        rule.onNodeWithContentDescription("Recording. Tap to stop and discard").performClick()
        rule.mainClock.advanceTimeBy(300)
        assertEquals(1, camera!!.stops)
        assertFalse(camera!!.file!!.exists())
        rule.onNodeWithContentDescription("Recording. Tap to stop and discard").assertDoesNotExist()
        rule.onNodeWithText("Got it ✅").assertExists() // still playing
        rule.mainClock.advanceTimeBy(61_000)
        rule.onNodeWithText("Time's up!").assertExists()
        rule.onNodeWithText(app.getString(RoundRecorder.Notice.CANCELLED.messageRes())).assertExists()
    }

    @Test fun `without opting in the camera is never touched`() {
        launch()
        rule.onNodeWithText("START").performClick()
        rule.mainClock.advanceTimeBy(70_000)
        assertNull(camera!!.file)
        rule.onNodeWithText("Time's up!").assertExists()
        rule.onNodeWithText("Share").assertDoesNotExist()
    }

    @Test fun `denied camera explains that rounds play without recording`() {
        rule.setContent {
            ChaosTheme { ChaosBackground { RecordOptIn(RoundRecorder.State(notice = RoundRecorder.Notice.PERMISSION_DENIED), {}, {}) } }
        }
        rule.onNodeWithText(app.getString(RoundRecorder.Notice.PERMISSION_DENIED.messageRes())).assertExists()
        rule.onNodeWithText("Settings").assertExists()
        shot("phone-360x640-5-denied")
    }
}

@Config(qualifiers = "w640dp-h360dp-land")
class RecordRoundUiPhoneLandscapeTest : RecordUiBase() {
    @Test fun `play screen shows the REC badge clear of the timer and word`() {
        launch()
        startRecordedRound()
        rule.onNodeWithContentDescription("Recording. Tap to stop and discard").assertIsDisplayed()
        shot("phone-640x360-play-rec")
    }
}

@Config(qualifiers = "w768dp-h1024dp-port")
class RecordRoundUiTabletTest : RecordUiBase() {
    @Test fun `tablet pick and done screens`() {
        launch()
        rule.onNodeWithText("Record this round").performClick()
        rule.mainClock.advanceTimeBy(300)
        shot("tablet-768x1024-1-pick-on")
        rule.onNodeWithText("START").performClick()
        rule.mainClock.advanceTimeBy(500)
        camera!!.listener!!.onStarted()
        rule.mainClock.advanceTimeBy(70_000)
        rule.onNodeWithText("Share").assertExists()
        shot("tablet-768x1024-2-done-clip")
    }
}

@Config(qualifiers = "w1024dp-h768dp-land")
class RecordRoundUiTabletLandscapeTest : RecordUiBase() {
    @Test fun `tablet play screen with REC badge`() {
        launch()
        startRecordedRound()
        rule.onNodeWithContentDescription("Recording. Tap to stop and discard").assertIsDisplayed()
        shot("tablet-1024x768-play-rec")
    }
}

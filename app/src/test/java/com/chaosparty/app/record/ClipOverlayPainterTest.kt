package com.chaosparty.app.record

import android.graphics.*
import androidx.test.core.app.ApplicationProvider
import com.chaosparty.app.features.charades.record.ClipOverlay
import com.chaosparty.app.features.charades.record.ClipOverlayLabels
import com.chaosparty.app.features.charades.record.ClipOverlayPainter
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClipOverlayPainterTest {
    private val live = ClipOverlay(deck = "Desi Food", word = "Masala Dosa", secondsLeft = 42, correct = 3, passed = 1,
        labels = ClipOverlayLabels.from(ApplicationProvider.getApplicationContext()))

    /** Draws the overlay over a stand-in "camera" picture, like the video encoder sees it. */
    private fun render(w: Int, h: Int, rotation: Int, o: ClipOverlay, camera: Boolean = true): Bitmap {
        val overlay = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        ClipOverlayPainter.draw(Canvas(overlay), w, h, rotation, o)
        if (!camera) return overlay
        val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(frame).apply {
            drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF35577A.toInt(), 0xFF7A5A35.toInt(), Shader.TileMode.CLAMP) })
            drawBitmap(overlay, 0f, 0f, null)
        }
        return frame
    }

    private fun rotate(b: Bitmap, degrees: Int) = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(degrees.toFloat()) }, false)

    private fun opaque(b: Bitmap, x0: Float, y0: Float, x1: Float, y1: Float): Int {
        var n = 0
        for (x in (b.width * x0).toInt() until (b.width * x1).toInt() step 4) for (y in (b.height * y0).toInt() until (b.height * y1).toInt() step 4)
            if (Color.alpha(b.getPixel(x, y)) > 0) n++
        return n
    }

    @Test fun `landscape frame puts the word low and leaves the middle clear for faces`() {
        val b = render(1280, 720, 0, live, camera = false)
        saveShot(render(1280, 720, 0, live), "overlay-1280x720-live")
        assertTrue("word band", opaque(b, 0.25f, 0.65f, 0.75f, 0.9f) > 500)
        assertTrue("timer top right", opaque(b, 0.8f, 0f, 1f, 0.15f) > 50)
        assertTrue("brand top left", opaque(b, 0f, 0f, 0.3f, 0.15f) > 50)
        assertEquals("faces area stays clear", 0, opaque(b, 0.2f, 0.25f, 0.8f, 0.55f))
    }

    @Test fun `a sideways sensor buffer still comes out upright after the player rotates it`() {
        val upright = render(1280, 720, 0, live, camera = false)
        for (rotation in listOf(90, 270)) {
            val sensor = render(720, 1280, rotation, live, camera = false)
            val shown = rotate(sensor, rotation)
            assertEquals(1280, shown.width)
            var diff = 0L; var count = 0
            for (x in 0 until 1280 step 3) for (y in 0 until 720 step 3) {
                diff += abs(Color.alpha(shown.getPixel(x, y)) - Color.alpha(upright.getPixel(x, y))); count++
            }
            assertTrue("rotation $rotation mean alpha diff ${diff / count}", diff / count < 6)
        }
        saveShot(rotate(render(720, 1280, 90, live), 90), "overlay-sensor90-rotated-back")
    }

    @Test fun `countdown, flashes and the end card each draw`() {
        saveShot(render(1280, 720, 0, live.copy(countdown = 2)), "overlay-countdown")
        saveShot(render(1280, 720, 0, live.copy(flash = true)), "overlay-correct")
        saveShot(render(1280, 720, 0, live.copy(secondsLeft = 4, word = "Thiruvananthapuram Central Railway Station Express")), "overlay-long-word-last-seconds")
        saveShot(render(1280, 720, 0, live.copy(finished = true)), "overlay-finished")
        val correct = render(1280, 720, 0, live.copy(flash = true), camera = false)
        val edge = correct.getPixel(5, 360)
        assertTrue("green border on a correct guess", Color.green(edge) > 200 && Color.red(edge) < 120)
        val clean = render(1280, 720, 0, live, camera = false)
        assertEquals(0, Color.alpha(clean.getPixel(5, 360)))
    }

    @Test fun `each frame starts clean so old words never ghost`() {
        val b = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        ClipOverlayPainter.draw(c, 1280, 720, 0, live.copy(word = "WWWWWWWWWWWW"))
        ClipOverlayPainter.draw(c, 1280, 720, 0, live.copy(word = "i"))
        assertEquals(0, Color.alpha(b.getPixel((1280 * 0.3f).toInt(), (720 * 0.76f).toInt())))
    }
}

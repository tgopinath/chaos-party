package com.chaosparty.app.features.charades.record

import android.content.Context
import android.graphics.*
import com.chaosparty.app.R

/**
 * Translated text the painter draws into the video. Resolved once from [Context] on the UI side
 * (see [from]) because the painter runs on the camera's draw thread with no Compose or resources.
 */
data class ClipOverlayLabels(
    val brand: String = "",
    val correct: String = "",
    val pass: String = "",
    val getReady: String = "",
    /** "Time's up! N correct" for a score. */
    val finished: (Int) -> String = { "" },
) {
    companion object {
        fun from(context: Context): ClipOverlayLabels {
            val res = context.applicationContext.resources
            return ClipOverlayLabels(
                brand = res.getString(R.string.app_name),
                correct = res.getString(R.string.clip_overlay_correct),
                pass = res.getString(R.string.clip_overlay_pass),
                getReady = res.getString(R.string.clip_overlay_get_ready),
                finished = { n -> res.getQuantityString(R.plurals.clip_overlay_finished, n, n) },
            )
        }
    }
}

/** What the recorded clip shows on top of the camera picture, so it makes sense on its own when shared. */
data class ClipOverlay(
    val deck: String = "",
    /** 3-2-1 before the round, or null once it's playing. */
    val countdown: Int? = null,
    val word: String = "",
    val secondsLeft: Int = 0,
    val correct: Int = 0,
    val passed: Int = 0,
    /** true = just got one, false = just passed, null = neither. */
    val flash: Boolean? = null,
    val finished: Boolean = false,
    val labels: ClipOverlayLabels = ClipOverlayLabels(),
)

/** Thread-safe hand-off from the Compose screen to the camera's draw thread. */
class ClipOverlayHolder {
    @Volatile var value: ClipOverlay = ClipOverlay()
}

/**
 * Paints [ClipOverlay] onto a video frame. [rotationDegrees] is the clockwise rotation a player applies to show
 * the frame upright, so text is drawn turned the other way and comes out level in the saved video.
 */
object ClipOverlayPainter {
    private const val GREEN = 0xFF4ADE80.toInt()
    private const val ORANGE = 0xFFFF9F43.toInt()
    private const val PINK = 0xFFFF4FA3.toInt()
    private const val RED = 0xFFF87171.toInt()
    private const val SCRIM = 0x99100D1C.toInt()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }

    fun draw(canvas: Canvas, bufferWidth: Int, bufferHeight: Int, rotationDegrees: Int, o: ClipOverlay) {
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val sideways = rotationDegrees % 180 != 0
        val w = (if (sideways) bufferHeight else bufferWidth).toFloat()
        val h = (if (sideways) bufferWidth else bufferHeight).toFloat()
        canvas.save()
        canvas.translate(bufferWidth / 2f, bufferHeight / 2f)
        canvas.rotate(-rotationDegrees.toFloat())
        canvas.translate(-w / 2f, -h / 2f)
        paint(canvas, w, h, o)
        canvas.restore()
    }

    private fun paint(c: Canvas, w: Float, h: Float, o: ClipOverlay) = synchronized(this) {
        val u = minOf(w, h) / 100f // 1% of the short side
        val pad = 4 * u

        // Flash border: green for a correct guess, orange for a pass.
        o.flash?.let { ok ->
            fill.style = Paint.Style.STROKE; fill.strokeWidth = 2.4f * u; fill.color = if (ok) GREEN else ORANGE
            c.drawRect(1.2f * u, 1.2f * u, w - 1.2f * u, h - 1.2f * u, fill)
            fill.style = Paint.Style.FILL
        }

        // Top-left: brand + deck.
        val l = o.labels
        pill(c, "🎉 ${l.brand}" + if (o.deck.isNotBlank()) " · ${o.deck}" else "", pad, pad, 4.2f * u, Color.WHITE, alignRight = false, maxWidth = w * 0.62f)

        // Top-right: timer, red in the last five seconds.
        if (o.countdown == null && !o.finished) {
            val m = o.secondsLeft / 60; val s = o.secondsLeft % 60
            pill(c, "⏱ $m:${s.toString().padStart(2, '0')}", w - pad, pad, 5.6f * u, if (o.secondsLeft <= 5) RED else Color.WHITE, alignRight = true)
        }

        // Bottom-right: score.
        pill(c, "✅ ${o.correct}   ⏭ ${o.passed}", w - pad, h - pad - 9f * u, 5f * u, Color.WHITE, alignRight = true)

        // Lower third: the card (word / countdown / result), leaving faces in the middle visible.
        val (big, color) = when {
            o.countdown != null -> "${o.countdown}" to PINK
            o.finished -> l.finished(o.correct) to Color.WHITE
            o.flash == true -> l.correct to GREEN
            o.flash == false -> l.pass to ORANGE
            else -> o.word to Color.WHITE
        }
        if (big.isNotBlank()) {
            text.textSize = if (o.countdown != null) 22f * u else 10f * u
            text.textAlign = Paint.Align.CENTER
            val label = ellipsize(big, w - 12 * pad)
            val tw = text.measureText(label)
            val baseline = if (o.countdown != null) h * 0.5f + text.textSize * 0.35f else h * 0.78f
            val top = baseline + text.ascent() - 2 * u
            val bottom = baseline + text.descent() + 2 * u
            fill.color = SCRIM
            c.drawRoundRect(RectF(w / 2 - tw / 2 - 4 * u, top, w / 2 + tw / 2 + 4 * u, bottom), 4 * u, 4 * u, fill)
            text.color = color
            c.drawText(label, w / 2, baseline, text)
            if (o.countdown != null) {
                text.textSize = 5f * u; text.color = Color.WHITE
                c.drawText(l.getReady, w / 2, top - 3 * u, text)
            }
        }
    }

    private fun pill(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, alignRight: Boolean, maxWidth: Float = Float.MAX_VALUE) {
        text.textSize = size
        text.textAlign = Paint.Align.LEFT
        val label = ellipsize(s, maxWidth - size * 1.4f)
        val tw = text.measureText(label)
        val padX = size * 0.7f; val padY = size * 0.4f
        val left = if (alignRight) x - tw - 2 * padX else x
        val rect = RectF(left, y, left + tw + 2 * padX, y + size + 2 * padY)
        fill.color = SCRIM
        c.drawRoundRect(rect, rect.height() / 2, rect.height() / 2, fill)
        text.color = color
        c.drawText(label, left + padX, y + padY + size * 0.85f, text)
    }

    private fun ellipsize(s: String, max: Float): String {
        var t = s
        while (text.measureText(t) > max && t.length > 2) t = t.dropLast(2) + "…"
        return t
    }
}

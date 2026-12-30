package com.chaosparty.app.core.util

import android.content.Context
import android.content.Intent
import android.graphics.*
import androidx.core.content.FileProvider
import com.chaosparty.app.R
import java.io.File
import java.io.FileOutputStream

data class ShareCard(
    val headline: String,
    val name: String,
    val emoji: String,
    val subtitle: String,
    val lines: List<String>,
    /** Bottom tagline, already localized (R.string.tagline). */
    val footer: String = "",
)

/** Renders branded result cards to PNG and opens the native share sheet. No permissions needed. */
object ShareCards {
    private const val W = 1080
    private const val H = 1350

    fun render(card: ShareCard): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawPaint(Paint().apply {
            shader = LinearGradient(0f, 0f, W.toFloat(), H.toFloat(), intArrayOf(0xFF100D1C.toInt(), 0xFF2A1652.toInt(), 0xFF4A1238.toInt()), null, Shader.TileMode.CLAMP)
        })
        val blob = Paint(Paint.ANTI_ALIAS_FLAG)
        blob.shader = RadialGradient(W * 0.85f, H * 0.15f, 420f, 0x668B5CF6, 0x008B5CF6, Shader.TileMode.CLAMP); c.drawCircle(W * 0.85f, H * 0.15f, 420f, blob)
        blob.shader = RadialGradient(W * 0.1f, H * 0.85f, 380f, 0x55FF4FA3, 0x00FF4FA3, Shader.TileMode.CLAMP); c.drawCircle(W * 0.1f, H * 0.85f, 380f, blob)
        val confetti = intArrayOf(0xFF8B5CF6.toInt(), 0xFFFF4FA3.toInt(), 0xFFFF9F43.toInt(), 0xFFFFD166.toInt(), 0xFF35D6E8.toInt())
        val rnd = java.util.Random(card.name.hashCode().toLong())
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(40) { dot.color = confetti[it % confetti.size]; c.drawRoundRect(RectF(rnd.nextInt(W).toFloat(), rnd.nextInt(H).toFloat(), 0f, 0f).apply { right = left + 26; bottom = top + 14 }, 4f, 4f, dot) }

        fun text(t: String, size: Float, y: Float, color: Int = Color.WHITE, bold: Boolean = true, gradient: Boolean = false) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; textAlign = Paint.Align.CENTER; this.color = color
                typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
                if (gradient) shader = LinearGradient(W * 0.2f, 0f, W * 0.8f, 0f, intArrayOf(0xFFFFD166.toInt(), 0xFFFF9F43.toInt(), 0xFFFF4FA3.toInt()), null, Shader.TileMode.CLAMP)
            }
            var s = t
            while (p.measureText(s) > W - 120 && s.length > 4) s = s.dropLast(2) + "…"
            c.drawText(s, W / 2f, y, p)
        }
        text("🎉 CHAOS PARTY", 52f, 130f, 0xFFA8A1B8.toInt())
        text(card.headline, 92f, 290f, gradient = true)
        text(card.emoji, 260f, 600f)
        text(card.name, 120f, 780f)
        text(card.subtitle, 56f, 870f, 0xFFFFD166.toInt())
        card.lines.take(5).forEachIndexed { i, l -> text(l, 46f, 990f + i * 64f, 0xFFE9E5F5.toInt(), bold = false) }
        if (card.footer.isNotBlank()) text(card.footer, 40f, H - 70f, 0xFFA8A1B8.toInt(), bold = false)
        return bmp
    }

    fun share(context: Context, card: ShareCard, message: String, chooserTitle: String = context.getString(R.string.share_result)) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, "chaos-party-result.png")
        FileOutputStream(file).use { render(card).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, message)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }

    fun shareText(context: Context, text: String, title: String = context.getString(R.string.share_title)) {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }, title))
    }
}

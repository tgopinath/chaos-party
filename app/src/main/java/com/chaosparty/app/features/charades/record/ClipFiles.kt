package com.chaosparty.app.features.charades.record

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.chaosparty.app.R
import java.text.DateFormat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Clips live in the app's private cache (never backed up, never uploaded) until the player saves or shares one. */
class CacheClipStore(private val dir: File) : ClipStore {
    override fun newFile(): File {
        dir.mkdirs()
        return File(dir, "round-${System.currentTimeMillis()}.mp4")
    }

    override fun delete(file: File) { file.delete() }

    /** Clears clips left behind by a crash or a killed process. */
    fun clearAll() { dir.listFiles()?.forEach { it.delete() } }

    companion object {
        fun dir(context: Context) = File(context.cacheDir, "clips")
    }
}

object ClipFiles {
    const val MIME = "video/mp4"
    /** Gallery folder name (brand, not translated). */
    const val ALBUM = "Chaos Party"

    /** Human-readable title the gallery shows, in the phone's language (the file name stays ASCII). */
    fun title(context: Context, clip: Clip): String = context.getString(
        R.string.clip_saved_title,
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(clip.file.lastModified())),
    )

    fun displayName(clip: Clip): String =
        "chaos-party-charades-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(clip.file.lastModified())) + ".mp4"

    /** Android 10+: copies into Movies/Chaos Party with no storage permission. Returns null on older versions or failure. */
    fun saveToGallery(context: Context, clip: Clip): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName(clip))
            put(MediaStore.Video.Media.TITLE, title(context, clip))
            put(MediaStore.Video.Media.MIME_TYPE, MIME)
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$ALBUM")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: return null
        return try {
            resolver.openOutputStream(uri)!!.use { out -> clip.file.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }

    /** Android 8–9: writes to a file the player picked with the system "Save as" screen (no storage permission). */
    fun copyTo(context: Context, clip: Clip, target: Uri): Boolean = runCatching {
        context.contentResolver.openOutputStream(target)!!.use { out -> clip.file.inputStream().use { it.copyTo(out) } }
    }.isSuccess

    fun shareIntent(context: Context, clip: Clip): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", clip.file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, context.getString(R.string.clip_share_text))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, context.getString(R.string.clip_share_chooser))
    }

    fun sizeLabel(context: Context, bytes: Long): String = when {
        bytes >= 1024 * 1024 -> context.getString(R.string.clip_size_mb, bytes / (1024.0 * 1024.0))
        else -> context.getString(R.string.clip_size_kb, (bytes / 1024).coerceAtLeast(1).toInt())
    }

    fun durationLabel(ms: Long): String { val s = (ms / 1000).toInt(); return "${s / 60}:${(s % 60).toString().padStart(2, '0')}" }
}

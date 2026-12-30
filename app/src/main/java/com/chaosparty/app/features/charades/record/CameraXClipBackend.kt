package com.chaosparty.app.features.charades.record

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraSelector
import androidx.camera.core.UseCaseGroup
import androidx.camera.effects.OverlayEffect
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.AudioStats
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File

/**
 * Front camera + mic via CameraX. Records straight to an MP4 (H.264 video, AAC audio), which plays on Android,
 * iOS and in messaging apps. [ClipOverlayPainter] draws the card, timer and score into every frame through
 * an [OverlayEffect], so the overlay is burned into the file. 720p at ~2.5 Mbit/s keeps a 90 s round near 30 MB.
 */
class CameraXClipBackend(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val overlay: ClipOverlayHolder,
    /** Display rotation (Surface.ROTATION_*) at the moment recording starts. */
    private val rotation: () -> Int,
) : ClipBackend {
    override val hasFrontCamera: Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT)

    private val main = ContextCompat.getMainExecutor(context)
    private var provider: ProcessCameraProvider? = null
    private var recording: Recording? = null
    private var effect: OverlayEffect? = null
    private var drawThread: HandlerThread? = null

    override fun start(file: File, withAudio: Boolean, listener: ClipBackend.Listener) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get().also { provider = it }
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)))
                    .setTargetVideoEncodingBitRate(VIDEO_BITRATE)
                    .build()
                val capture = VideoCapture.Builder(recorder).setTargetRotation(rotation()).build()

                val thread = HandlerThread("clip-overlay").apply { start() }.also { drawThread = it }
                val fx = OverlayEffect(CameraEffect.VIDEO_CAPTURE, 0, Handler(thread.looper)) { Log.w(TAG, "overlay error", it) }
                fx.setOnDrawListener { frame ->
                    ClipOverlayPainter.draw(frame.overlayCanvas, frame.size.width, frame.size.height, frame.rotationDegrees, overlay.value)
                    true
                }
                effect = fx

                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA,
                    UseCaseGroup.Builder().addUseCase(capture).addEffect(fx).build(),
                )

                val output = FileOutputOptions.Builder(file)
                    .setDurationLimitMillis(MAX_DURATION_MS)
                    .setFileSizeLimit(MAX_BYTES)
                    .build()
                val micOk = withAudio && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                val pending = recorder.prepareRecording(context, output).let { if (micOk) it.withAudioEnabled() else it }
                var sawAudio = false
                recording = pending.start(main) { e ->
                    when (e) {
                        is VideoRecordEvent.Start -> listener.onStarted()
                        is VideoRecordEvent.Status -> if (e.recordingStats.audioStats.audioState == AudioStats.AUDIO_STATE_ACTIVE) sawAudio = true
                        is VideoRecordEvent.Finalize -> {
                            val ok = (!e.hasError() || e.error in RECOVERABLE) && file.length() > 0
                            if (e.hasError()) Log.w(TAG, "recording finalized with error ${e.error}", e.cause)
                            val stats = e.recordingStats
                            teardown()
                            listener.onFinished(RecordingResult(ok, stats.recordedDurationNanos / 1_000_000, file.length(), micOk && sawAudio))
                        }
                        else -> Unit
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "could not start recording", t)
                teardown()
                listener.onFinished(RecordingResult(ok = false, durationMs = 0, sizeBytes = 0, hasAudio = false))
            }
        }, main)
    }

    override fun stop() {
        recording?.stop()
        recording = null
    }

    private fun teardown() {
        recording = null
        runCatching { provider?.unbindAll() }
        effect?.close(); effect = null
        drawThread?.quitSafely(); drawThread = null
    }

    companion object {
        private const val TAG = "ClipRecorder"
        const val VIDEO_BITRATE = 2_500_000
        const val MAX_DURATION_MS = 3L * 60 * 1000
        const val MAX_BYTES = 80L * 1024 * 1024
        private val RECOVERABLE = setOf(
            VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE,
            VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED,
            VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED,
        )

        /** Landscape rotation for a round: the screen is forced to landscape, but the display may not have turned yet. */
        fun landscape(displayRotation: Int?): Int = when (displayRotation) {
            Surface.ROTATION_90, Surface.ROTATION_270 -> displayRotation
            else -> Surface.ROTATION_90
        }
    }
}

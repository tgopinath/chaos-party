package com.chaosparty.app.features.charades.record

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/** A finished round clip. It lives in the app's private cache until the player saves or shares it. */
data class Clip(val file: File, val durationMs: Long, val sizeBytes: Long, val hasAudio: Boolean)

/** What the camera layer reports when a recording ends, whether it finished cleanly or not. */
data class RecordingResult(val ok: Boolean, val durationMs: Long, val sizeBytes: Long, val hasAudio: Boolean)

/** The camera + encoder. [CameraXClipBackend] on devices, a fake in tests. */
interface ClipBackend {
    val hasFrontCamera: Boolean

    /** Starts recording to [file]. Must call [Listener.onStarted] or [Listener.onFinished] (on failure) later, on the main thread. */
    fun start(file: File, withAudio: Boolean, listener: Listener)

    /** Asks an active recording to finish. [Listener.onFinished] follows once the file is closed. */
    fun stop()

    interface Listener {
        fun onStarted()
        fun onFinished(result: RecordingResult)
    }
}

/** Where clip files go. */
interface ClipStore {
    fun newFile(): File
    fun delete(file: File)
}

/**
 * Per-round, opt-in recording for Tilt Charades.
 *
 * - Opting in is for one round only: starting a round consumes it, so each player decides for themselves.
 * - A round always plays on. No camera, a denied permission or a camera error just means no clip, with a [Notice].
 * - Starting a round deletes the previous round's clip unless it was saved or shared elsewhere first;
 *   [release] (leaving the screen) deletes it too. Nothing is uploaded anywhere.
 */
class RoundRecorder(
    private val backend: ClipBackend,
    private val store: ClipStore,
    private val minDurationMs: Long = 1_000,
) {
    enum class Phase { IDLE, AWAITING_PERMISSION, STARTING, RECORDING, FINISHING }

    /** Why the last round has no clip, or a caveat about it. */
    enum class Notice { PERMISSION_DENIED, NO_MIC, NO_CAMERA, FAILED, CANCELLED, TOO_SHORT }

    data class State(
        val optedIn: Boolean = false,
        val withAudio: Boolean = false,
        val phase: Phase = Phase.IDLE,
        val clip: Clip? = null,
        val notice: Notice? = null,
    ) {
        /** The red REC badge shows while this is true. */
        val live: Boolean get() = phase == Phase.STARTING || phase == Phase.RECORDING
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var session = 0
    private var file: File? = null
    private var stopWhenStarted = false
    private var cancelled = false
    private var released = false

    /** The "Record this round" switch. Turning it on asks for permission when the camera isn't granted yet. */
    fun setOptIn(on: Boolean, cameraGranted: Boolean, micGranted: Boolean) {
        val s = _state.value
        if (released || s.phase != Phase.IDLE) return
        when {
            !on -> _state.value = s.copy(optedIn = false, notice = null)
            !backend.hasFrontCamera -> _state.value = s.copy(optedIn = false, notice = Notice.NO_CAMERA)
            cameraGranted -> _state.value = s.copy(optedIn = true, withAudio = micGranted, notice = if (micGranted) null else Notice.NO_MIC)
            else -> _state.value = s.copy(phase = Phase.AWAITING_PERMISSION, notice = null)
        }
    }

    /** The answer to the permission prompt started for [Phase.AWAITING_PERMISSION]. */
    fun onPermissionResult(cameraGranted: Boolean, micGranted: Boolean) {
        val s = _state.value
        if (s.phase != Phase.AWAITING_PERMISSION) return
        _state.value = if (cameraGranted) {
            s.copy(phase = Phase.IDLE, optedIn = true, withAudio = micGranted, notice = if (micGranted) null else Notice.NO_MIC)
        } else {
            s.copy(phase = Phase.IDLE, optedIn = false, notice = Notice.PERMISSION_DENIED)
        }
    }

    /** A round is starting: drops the last unsaved clip and starts recording if this round opted in. */
    fun roundStarted() {
        if (released) return
        val s = _state.value
        if (s.phase != Phase.IDLE) return
        s.clip?.let { store.delete(it.file) }
        if (!s.optedIn) {
            _state.value = s.copy(clip = null, notice = s.notice.takeIf { it == Notice.PERMISSION_DENIED || it == Notice.NO_CAMERA })
            return
        }
        val token = ++session
        stopWhenStarted = false
        cancelled = false
        val f = store.newFile().also { file = it }
        _state.value = s.copy(optedIn = false, phase = Phase.STARTING, clip = null, notice = null)
        try {
            backend.start(f, s.withAudio, object : ClipBackend.Listener {
                override fun onStarted() = started(token)
                override fun onFinished(result: RecordingResult) = finished(token, f, result)
            })
        } catch (e: Exception) {
            finished(token, f, RecordingResult(ok = false, durationMs = 0, sizeBytes = 0, hasAudio = false))
        }
    }

    /** The round is over (time up, deck finished or the player backed out). */
    fun roundEnded() {
        when (_state.value.phase) {
            Phase.STARTING -> { stopWhenStarted = true; _state.update { it.copy(phase = Phase.FINISHING) } }
            Phase.RECORDING -> { _state.update { it.copy(phase = Phase.FINISHING) }; backend.stop() }
            else -> Unit
        }
    }

    /** Stop recording this round and throw the footage away. The round itself carries on. */
    fun cancel() {
        val phase = _state.value.phase
        if (phase != Phase.STARTING && phase != Phase.RECORDING && phase != Phase.FINISHING) return
        cancelled = true
        _state.update { it.copy(phase = Phase.FINISHING, notice = Notice.CANCELLED) }
        if (phase == Phase.RECORDING) backend.stop() else stopWhenStarted = true
    }

    /** Deletes the current clip from the device. */
    fun deleteClip() {
        val clip = _state.value.clip ?: return
        store.delete(clip.file)
        _state.update { it.copy(clip = null) }
    }

    /** Leaving the screen: stop any recording and delete what isn't saved. Later callbacks only clean up. */
    fun release() {
        if (released) return
        val s = _state.value
        released = true
        s.clip?.let { store.delete(it.file) }
        when (s.phase) {
            Phase.RECORDING -> { cancelled = true; backend.stop() }
            Phase.STARTING -> { cancelled = true; stopWhenStarted = true }
            Phase.FINISHING -> cancelled = true
            else -> Unit
        }
        _state.value = State()
    }

    private fun started(token: Int) {
        if (token != session) return
        if (stopWhenStarted) { backend.stop(); return }
        if (_state.value.phase == Phase.STARTING) _state.update { it.copy(phase = Phase.RECORDING) }
    }

    private fun finished(token: Int, f: File, result: RecordingResult) {
        if (token != session || released) { store.delete(f); return }
        file = null
        val notice = when {
            cancelled -> Notice.CANCELLED
            !result.ok -> Notice.FAILED
            result.durationMs < minDurationMs -> Notice.TOO_SHORT
            else -> null
        }
        if (notice != null) {
            store.delete(f)
            _state.update { it.copy(phase = Phase.IDLE, clip = null, notice = notice) }
        } else {
            val clip = Clip(f, result.durationMs, result.sizeBytes, result.hasAudio)
            _state.update { it.copy(phase = Phase.IDLE, clip = clip, notice = null) }
        }
    }
}

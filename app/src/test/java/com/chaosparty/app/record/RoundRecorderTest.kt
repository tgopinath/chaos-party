package com.chaosparty.app.record

import com.chaosparty.app.features.charades.record.ClipBackend
import com.chaosparty.app.features.charades.record.ClipStore
import com.chaosparty.app.features.charades.record.RecordingResult
import com.chaosparty.app.features.charades.record.RoundRecorder
import com.chaosparty.app.features.charades.record.RoundRecorder.Notice
import com.chaosparty.app.features.charades.record.RoundRecorder.Phase
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RoundRecorderTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeBackend(override val hasFrontCamera: Boolean = true, val failOnStart: Boolean = false) : ClipBackend {
        var listener: ClipBackend.Listener? = null
        var file: File? = null
        var withAudio: Boolean? = null
        var starts = 0
        var stops = 0
        override fun start(file: File, withAudio: Boolean, listener: ClipBackend.Listener) {
            if (failOnStart) throw IllegalStateException("camera busy")
            starts++; this.file = file; this.withAudio = withAudio; this.listener = listener
            file.writeBytes(ByteArray(64))
        }
        override fun stop() { stops++ }
        fun started() = listener!!.onStarted()
        fun finish(ok: Boolean = true, durationMs: Long = 30_000) =
            listener!!.onFinished(RecordingResult(ok, durationMs, file!!.length(), withAudio == true))
    }

    private inner class FakeStore : ClipStore {
        var n = 0
        val deleted = mutableListOf<File>()
        override fun newFile() = File(tmp.root, "clip-${n++}.mp4")
        override fun delete(file: File) { deleted += file; file.delete() }
    }

    private val backend = FakeBackend()
    private val store = FakeStore()
    private val rec = RoundRecorder(backend, store)
    private val s get() = rec.state.value

    private fun recordOneRound(durationMs: Long = 30_000) {
        rec.setOptIn(true, cameraGranted = true, micGranted = true)
        rec.roundStarted(); backend.started()
        rec.roundEnded(); backend.finish(durationMs = durationMs)
    }

    @Test fun `off by default, so a round plays without touching the camera`() {
        rec.roundStarted(); rec.roundEnded()
        assertEquals(0, backend.starts)
        assertEquals(Phase.IDLE, s.phase)
        assertNull(s.clip)
    }

    @Test fun `opted in with permissions records the round and keeps the clip`() {
        rec.setOptIn(true, cameraGranted = true, micGranted = true)
        assertTrue(s.optedIn)
        rec.roundStarted()
        assertEquals(Phase.STARTING, s.phase); assertTrue(s.live)
        backend.started()
        assertEquals(Phase.RECORDING, s.phase); assertTrue(s.live)
        assertEquals(true, backend.withAudio)
        rec.roundEnded()
        assertEquals(Phase.FINISHING, s.phase); assertFalse(s.live)
        assertEquals(1, backend.stops)
        backend.finish(durationMs = 42_000)
        assertEquals(Phase.IDLE, s.phase)
        val clip = s.clip!!
        assertEquals(42_000, clip.durationMs)
        assertTrue(clip.file.exists())
        assertTrue(clip.hasAudio)
        assertNull(s.notice)
    }

    @Test fun `opting in is for one round only`() {
        recordOneRound()
        assertFalse(s.optedIn)
        rec.roundStarted()
        assertEquals(1, backend.starts)
    }

    @Test fun `missing camera permission asks first, and a denial leaves the round unrecorded`() {
        rec.setOptIn(true, cameraGranted = false, micGranted = false)
        assertEquals(Phase.AWAITING_PERMISSION, s.phase)
        assertFalse(s.optedIn)
        rec.onPermissionResult(cameraGranted = false, micGranted = false)
        assertEquals(Phase.IDLE, s.phase)
        assertFalse(s.optedIn)
        assertEquals(Notice.PERMISSION_DENIED, s.notice)
        rec.roundStarted(); rec.roundEnded()
        assertEquals(0, backend.starts)
        assertEquals(Notice.PERMISSION_DENIED, s.notice)
    }

    @Test fun `camera granted but mic denied records without sound`() {
        rec.setOptIn(true, cameraGranted = false, micGranted = false)
        rec.onPermissionResult(cameraGranted = true, micGranted = false)
        assertTrue(s.optedIn)
        assertEquals(Notice.NO_MIC, s.notice)
        rec.roundStarted(); backend.started()
        assertEquals(false, backend.withAudio)
    }

    @Test fun `a phone without a front camera never opts in`() {
        val r = RoundRecorder(FakeBackend(hasFrontCamera = false), store)
        r.setOptIn(true, cameraGranted = true, micGranted = true)
        assertFalse(r.state.value.optedIn)
        assertEquals(Notice.NO_CAMERA, r.state.value.notice)
    }

    @Test fun `cancel mid-round stops and deletes the footage, the round carries on`() {
        rec.setOptIn(true, true, true)
        rec.roundStarted(); backend.started()
        val f = backend.file!!
        rec.cancel()
        assertFalse(s.live)
        assertEquals(1, backend.stops)
        assertEquals(Notice.CANCELLED, s.notice)
        rec.roundEnded() // the round finishing later must not stop twice
        assertEquals(1, backend.stops)
        backend.finish()
        assertNull(s.clip)
        assertFalse(f.exists())
        assertEquals(Notice.CANCELLED, s.notice)
    }

    @Test fun `a round that ends before the camera starts stops as soon as it does`() {
        rec.setOptIn(true, true, true)
        rec.roundStarted()
        rec.roundEnded()
        assertEquals(0, backend.stops)
        backend.started()
        assertEquals(1, backend.stops)
        assertEquals(Phase.FINISHING, s.phase)
        backend.finish(durationMs = 5_000)
        assertNotNull(s.clip)
    }

    @Test fun `camera errors end in no clip and a notice`() {
        rec.setOptIn(true, true, true)
        rec.roundStarted(); backend.started()
        val f = backend.file!!
        backend.finish(ok = false)
        assertEquals(Phase.IDLE, s.phase)
        assertNull(s.clip)
        assertEquals(Notice.FAILED, s.notice)
        assertFalse(f.exists())
    }

    @Test fun `a backend that throws on start leaves the round playable`() {
        val r = RoundRecorder(FakeBackend(failOnStart = true), store)
        r.setOptIn(true, true, true)
        r.roundStarted()
        assertEquals(Phase.IDLE, r.state.value.phase)
        assertEquals(Notice.FAILED, r.state.value.notice)
    }

    @Test fun `clips under a second are dropped`() {
        recordOneRound(durationMs = 400)
        assertNull(s.clip)
        assertEquals(Notice.TOO_SHORT, s.notice)
    }

    @Test fun `the next round deletes the previous unsaved clip`() {
        recordOneRound()
        val old = s.clip!!.file
        rec.roundStarted()
        assertFalse(old.exists())
        assertNull(s.clip)
    }

    @Test fun `delete removes the clip from the device`() {
        recordOneRound()
        val f = s.clip!!.file
        rec.deleteClip()
        assertNull(s.clip)
        assertFalse(f.exists())
    }

    @Test fun `leaving the screen mid-recording stops it and deletes the file when it closes`() {
        rec.setOptIn(true, true, true)
        rec.roundStarted(); backend.started()
        val f = backend.file!!
        rec.release()
        assertEquals(1, backend.stops)
        assertEquals(RoundRecorder.State(), s)
        backend.finish()
        assertFalse(f.exists())
        assertNull(s.clip)
        rec.setOptIn(true, true, true) // released recorders ignore everything
        rec.roundStarted()
        assertEquals(1, backend.starts)
    }

    @Test fun `leaving the screen deletes an unsaved clip`() {
        recordOneRound()
        val f = s.clip!!.file
        rec.release()
        assertFalse(f.exists())
    }

    @Test fun `the switch can't change while a round is recording`() {
        rec.setOptIn(true, true, true)
        rec.roundStarted(); backend.started()
        rec.setOptIn(true, true, true)
        assertFalse(s.optedIn)
        assertEquals(Phase.RECORDING, s.phase)
    }

    @Test fun `stale callbacks from an earlier recording are ignored and cleaned up`() {
        rec.setOptIn(true, true, true)
        rec.roundStarted(); backend.started()
        val first = backend.listener!!
        val firstFile = backend.file!!
        rec.cancel()
        first.onFinished(RecordingResult(true, 10_000, 10, true))
        rec.setOptIn(true, true, true)
        rec.roundStarted(); backend.started()
        first.onFinished(RecordingResult(true, 10_000, 10, true)) // late duplicate from the first recording
        assertEquals(Phase.RECORDING, s.phase)
        assertFalse(firstFile.exists())
    }
}

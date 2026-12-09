package com.chaosparty.app.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import com.chaosparty.app.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

enum class Sfx(val res: Int) {
    CLICK(R.raw.click), TICK(R.raw.tick), GO(R.raw.go), CORRECT(R.raw.correct), WRONG(R.raw.wrong),
    SPIN(R.raw.spin), WIN(R.raw.win), REVEAL(R.raw.reveal),
}

/** Short effects via SoundPool, looping background music via MediaPlayer. */
@Singleton
class SoundManager @Inject constructor(@ApplicationContext private val context: Context) {
    private val pool = SoundPool.Builder()
        .setMaxStreams(6)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .build()
    private val ids = mutableMapOf<Sfx, Int>()
    private val loaded = mutableSetOf<Int>()
    private var music: MediaPlayer? = null

    @Volatile var effectsEnabled = true
    @Volatile var musicEnabled = false
        set(v) { field = v; if (v) startMusic() else stopMusic() }
    private var foreground = true

    init {
        pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) synchronized(loaded) { loaded += id } }
        Sfx.entries.forEach { ids[it] = pool.load(context, it.res, 1) }
    }

    fun play(sfx: Sfx, volume: Float = 0.8f, rate: Float = 1f) {
        if (!effectsEnabled) return
        val id = ids[sfx] ?: return
        if (synchronized(loaded) { id in loaded }) pool.play(id, volume, volume, 1, 0, rate)
    }

    fun onForeground(isForeground: Boolean) {
        foreground = isForeground
        if (isForeground && musicEnabled) startMusic() else pauseMusic()
    }

    private fun startMusic() {
        if (!foreground) return
        val m = music ?: MediaPlayer.create(context, R.raw.music_loop)?.apply { isLooping = true; setVolume(0.25f, 0.25f) }.also { music = it }
        if (m != null && !m.isPlaying) m.start()
    }
    private fun pauseMusic() { music?.takeIf { it.isPlaying }?.pause() }
    private fun stopMusic() { music?.release(); music = null }
}

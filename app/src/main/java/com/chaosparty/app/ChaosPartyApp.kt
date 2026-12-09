package com.chaosparty.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.chaosparty.app.core.audio.Haptics
import com.chaosparty.app.core.audio.SoundManager
import com.chaosparty.app.data.content.ContentSeeder
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.monetization.BillingManager
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class ChaosPartyApp : Application() {
    @Inject lateinit var seeder: ContentSeeder
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var sound: SoundManager
    @Inject lateinit var haptics: Haptics
    @Inject lateinit var billing: BillingManager

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        appScope.launch { seeder.seedIfNeeded() }
        appScope.launch {
            settings.settings.collect {
                sound.effectsEnabled = it.soundEffects
                sound.musicEnabled = it.music
                haptics.enabled = it.haptics
            }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = sound.onForeground(true)
            override fun onStop(owner: LifecycleOwner) = sound.onForeground(false)
        })
        billing.connect()
    }
}

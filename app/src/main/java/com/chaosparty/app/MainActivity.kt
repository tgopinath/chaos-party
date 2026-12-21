package com.chaosparty.app

import android.content.Context
import android.os.Bundle
import com.chaosparty.app.core.locale.AppLocale
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Haptics
import com.chaosparty.app.core.audio.Sfx
import com.chaosparty.app.core.audio.SoundManager
import com.chaosparty.app.core.design.ChaosTheme
import com.chaosparty.app.core.design.Feedback
import com.chaosparty.app.core.design.LocalFeedback
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.data.prefs.ThemeMode
import com.chaosparty.app.data.prefs.AppSettings
import com.chaosparty.app.navigation.ChaosNavHost
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var sound: SoundManager
    @Inject lateinit var haptics: Haptics
    @Inject lateinit var settings: SettingsRepository

    private val feedback = object : Feedback {
        override fun sfx(sfx: Sfx) = sound.play(sfx)
        override fun haptic(kind: HapticKind) = haptics.perform(kind)
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            val appSettings by settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            val dark = when (appSettings.theme) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            ChaosTheme(dark = dark) {
                CompositionLocalProvider(LocalFeedback provides feedback) {
                    ChaosNavHost()
                }
            }
        }
    }
}

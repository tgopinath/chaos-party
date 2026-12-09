package com.chaosparty.app.features.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chaosparty.app.data.prefs.SettingsRepository
import com.chaosparty.app.data.repository.AchievementRepository
import com.chaosparty.app.domain.rules.AchievementDef
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import javax.inject.Inject

@HiltViewModel
class AppViewModel @Inject constructor(
    settings: SettingsRepository,
    achievements: AchievementRepository,
) : ViewModel() {
    /** null while loading, so the splash can wait for the real value. */
    val onboardingDone: StateFlow<Boolean?> = settings.settings.map { it.onboardingDone }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val unlocks: SharedFlow<AchievementDef> = achievements.unlockEvents
}

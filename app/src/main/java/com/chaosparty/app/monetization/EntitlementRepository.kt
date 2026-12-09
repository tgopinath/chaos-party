package com.chaosparty.app.monetization

import com.chaosparty.app.BuildConfig
import com.chaosparty.app.data.prefs.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import javax.inject.Inject
import javax.inject.Singleton

/** Single source of truth for "is this user premium?". */
@Singleton
class EntitlementRepository @Inject constructor(
    private val settings: SettingsRepository,
    private val billing: BillingManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val debugOverride = MutableStateFlow(false)

    /** Cached value is used offline; Play's answer wins whenever it arrives. */
    val isPremium: StateFlow<Boolean> = combine(settings.premiumCached, billing.owned, debugOverride) { cached, owned, debug ->
        debug || (owned ?: cached)
    }.stateIn(scope, SharingStarted.Eagerly, false)

    /** Debug builds only: lets QA test premium gating without a Play purchase. */
    fun setDebugPremium(on: Boolean) { if (BuildConfig.DEBUG) debugOverride.value = on }
    val debugPremium: StateFlow<Boolean> = debugOverride
}

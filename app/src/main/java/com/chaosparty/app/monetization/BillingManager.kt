package com.chaosparty.app.monetization

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.*
import com.chaosparty.app.data.prefs.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

sealed interface BillingStatus {
    data object Connecting : BillingStatus
    data object Ready : BillingStatus
    data class Unavailable(val message: String) : BillingStatus
}

/**
 * Google Play Billing for the one-time "Chaos Party Premium" unlock.
 * Entitlement is derived from Play's purchase list on every connect, so reinstalling
 * or switching phones restores premium automatically ("Restore purchases" re-queries).
 */
@Singleton
class BillingManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) : PurchasesUpdatedListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _status = MutableStateFlow<BillingStatus>(BillingStatus.Connecting)
    val status: StateFlow<BillingStatus> = _status.asStateFlow()
    private val _price = MutableStateFlow<String?>(null)
    val price: StateFlow<String?> = _price.asStateFlow()
    private val _owned = MutableStateFlow<Boolean?>(null)
    /** null until Play answers; then the source of truth for premium. */
    val owned: StateFlow<Boolean?> = _owned.asStateFlow()

    private var details: ProductDetails? = null

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    fun connect() {
        if (client.isReady) { refresh(); return }
        _status.value = BillingStatus.Connecting
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    _status.value = BillingStatus.Ready
                    refresh()
                } else _status.value = BillingStatus.Unavailable(result.debugMessage.ifBlank { "Google Play billing is unavailable." })
            }
            override fun onBillingServiceDisconnected() {
                _status.value = BillingStatus.Unavailable("Disconnected from Google Play.")
            }
        })
    }

    /** Re-queries Play for owned purchases (used by "Restore purchases"). */
    fun refresh() {
        if (!client.isReady) { connect(); return }
        val productParams = QueryProductDetailsParams.newBuilder().setProductList(
            listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(PREMIUM_ID).setProductType(BillingClient.ProductType.INAPP).build())
        ).build()
        client.queryProductDetailsAsync(productParams) { result, list ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                details = list.productDetailsList.firstOrNull()
                _price.value = details?.oneTimePurchaseOfferDetails?.formattedPrice
            }
        }
        client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        ) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) handle(purchases, fromQuery = true)
        }
    }

    fun launchPurchase(activity: Activity): String? {
        val d = details ?: return "Premium isn't available right now. Check your connection and try again."
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(
            listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build())
        ).build()
        val r = client.launchBillingFlow(activity, params)
        return if (r.responseCode == BillingClient.BillingResponseCode.OK) null else r.debugMessage.ifBlank { "Couldn't start the purchase." }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) handle(purchases, fromQuery = false)
        else if (result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) refresh()
    }

    private fun handle(purchases: List<Purchase>, fromQuery: Boolean) {
        val premium = purchases.filter { PREMIUM_ID in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED }
        premium.filter { !it.isAcknowledged }.forEach { p ->
            client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { }
        }
        val owns = premium.isNotEmpty()
        // A purchase-update callback only ever grants; a full query is authoritative (handles refunds).
        if (fromQuery || owns) {
            _owned.value = owns
            scope.launch { settings.setPremiumCached(owns) }
        }
    }

    companion object {
        const val PREMIUM_ID = "chaos_party_premium"
    }
}

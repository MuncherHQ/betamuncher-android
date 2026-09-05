package com.betamuncher.app.donation

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.consumePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import com.betamuncher.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Play Store tip jar: one-time, **consumable** in-app products.
 *
 * Consumable rather than a subscription or a non-consumable, because a tip is a repeatable
 * gesture, not an entitlement. Nothing in the app reads purchase state — a tip unlocks nothing
 * (ADR-0012) — so each purchase is consumed immediately, which both lets the user tip again and
 * avoids Play cancelling an unconsumed, unacknowledged purchase after three days.
 *
 * Lives in `app/src/play` so the F-Droid flavor never links Play Billing. Do not move this into
 * `:core`.
 */
@Singleton
class PlayDonationManager internal constructor(
    private val createBillingClient: (PurchasesUpdatedListener) -> BillingClient,
    private val productIds: List<String>,
    private val scope: CoroutineScope,
) : DonationManager,
    PurchasesUpdatedListener {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        createBillingClient = { listener ->
            BillingClient.newBuilder(context)
                .setListener(listener)
                .enablePendingPurchases(
                    PendingPurchasesParams.newBuilder().enableOneTimeProducts().build(),
                )
                .build()
        },
        productIds = BuildConfig.DONATION_PRODUCT_IDS.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    )

    private val _tiers = MutableStateFlow<List<DonationTier>>(emptyList())

    // Products are queried on first collection rather than at construction: an injected singleton
    // must not open a Play connection during app startup, and Settings is the only screen that
    // reads this.
    override val tiers: Flow<List<DonationTier>> = _tiers.asStateFlow()
        .onStart { ensureConnectedAndLoaded() }

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 1)
    override val messages: Flow<String> = _messages.asSharedFlow()

    /**
     * Always empty. Play's Payments policy exempts only *tax-exempt* donations, so linking out to
     * GitHub Sponsors or Ko-fi from this build is an anti-steering violation — the tip jar above is
     * this flavor's only funding route. The URLs are not merely unused here, they are absent from
     * the variant: `DonationLinks` lives in `app/src/fdroid`. See ADR-0014.
     */
    override val externalLinks: List<DonationLink> = emptyList()

    private var billingClient: BillingClient? = null
    private var productDetails: Map<String, ProductDetails> = emptyMap()
    private var reconnectJob: Job? = null
    private val connectionMutex = Mutex()
    private val refreshMutex = Mutex()
    private val consumingTokens = mutableSetOf<String>()
    private val consumedTokens = mutableSetOf<String>()

    override suspend fun donate(activity: Activity, tierId: String) {
        val client = billingClient ?: return
        val details = productDetails[tierId] ?: return
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .build(),
                ),
            )
            .build()
        val result = client.launchBillingFlow(activity, params)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            onPurchasesUpdated(result, null)
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK ->
                purchases?.forEach { purchase -> scope.launch { consume(purchase) } }

            BillingClient.BillingResponseCode.USER_CANCELED -> Unit

            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch {
                // A previous tip can still be owned when its callback or consumption was lost.
                _messages.emit("Restoring your previous tip. Please try again once it completes.")
                ensureConnectedAndLoaded()
            }

            else -> scope.launch {
                _messages.emit(
                    result.debugMessage.takeIf { it.isNotBlank() }
                        ?: "Could not complete that (${result.responseCode})",
                )
            }
        }
    }

    /**
     * Callbacks and purchase queries can report the same token. Process it once at a time, and
     * thank the user only after Play confirms consumption. Outstanding purchases are queried on
     * every connection/Settings visit, so a process death does not lose the retry obligation.
     */
    private suspend fun consume(purchase: Purchase) {
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return
        if (purchase.products.none { it in productIds }) return
        val client = billingClient ?: return
        val token = purchase.purchaseToken
        if (token in consumedTokens || !consumingTokens.add(token)) return
        try {
            for (attempt in 0 until MAX_CONSUME_ATTEMPTS) {
                if (attempt > 0) delay(RECONNECT_DELAY_MS * (1L shl (attempt - 1)))
                val connectionResult = connect()
                val result = if (connectionResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    client.consumePurchase(
                        ConsumeParams.newBuilder().setPurchaseToken(token).build(),
                    ).billingResult
                } else {
                    connectionResult
                }
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    consumedTokens.add(token)
                    _messages.emit("Thank you for supporting BetaMuncher")
                    return
                }
                if (result.responseCode !in RETRYABLE_RESPONSE_CODES) break
            }
            _messages.emit("Your tip could not be finalized. Reopen Settings to retry.")
        } finally {
            consumingTokens.remove(token)
        }
    }

    private suspend fun ensureConnectedAndLoaded() {
        if (productIds.isEmpty()) return
        if (billingClient == null) {
            billingClient = createBillingClient(this)
        }
        if (!refreshBilling()) scheduleReconnect()
    }

    private suspend fun refreshBilling(): Boolean = refreshMutex.withLock {
        if (connect().responseCode != BillingClient.BillingResponseCode.OK) {
            _tiers.value = emptyList()
            productDetails = emptyMap()
            return@withLock false
        }
        val recovered = recoverPurchases()
        loadProducts()
        recovered
    }

    private suspend fun recoverPurchases(): Boolean {
        val client = billingClient ?: return false
        val result = client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
        )
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) return false
        result.purchasesList.forEach { purchase -> scope.launch { consume(purchase) } }
        return true
    }

    private suspend fun connect(): BillingResult = connectionMutex.withLock {
        val client = checkNotNull(billingClient)
        suspendCancellableCoroutine { cont ->
            if (client.isReady) {
                cont.resume(BillingResult.newBuilder().setResponseCode(BillingClient.BillingResponseCode.OK).build())
                return@suspendCancellableCoroutine
            }
            client.startConnection(
                object : BillingClientStateListener {
                    override fun onBillingSetupFinished(result: BillingResult) {
                        if (cont.isActive) cont.resume(result)
                    }

                    override fun onBillingServiceDisconnected() {
                        scope.launch { scheduleReconnect() }
                    }
                },
            )
        }
    }

    private fun scheduleReconnect() {
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            for (attempt in 1..MAX_RECONNECT_ATTEMPTS) {
                delay(RECONNECT_DELAY_MS * attempt)
                if (refreshBilling()) return@launch
            }
            _messages.emit("Could not restore Play purchases. Reopen Settings to retry.")
        }
    }

    /**
     * Leaves [_tiers] empty on any failure — no Play Store, no network, products not yet created
     * in the console. Settings hides the in-app section when the list is empty.
     */
    private suspend fun loadProducts() {
        val client = billingClient ?: return
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                productIds.map { id ->
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(id)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                },
            )
            .build()

        val (result, details) = client.queryProductDetails(params)
        if (result.responseCode != BillingClient.BillingResponseCode.OK || details == null) {
            _tiers.value = emptyList()
            productDetails = emptyMap()
            return
        }

        productDetails = details.associateBy { it.productId }
        // Ordered by the configured product id list, so the console controls tier order rather
        // than whatever order Play happens to return.
        _tiers.value = productIds.mapNotNull { id ->
            val product = productDetails[id] ?: return@mapNotNull null
            val price = product.oneTimePurchaseOfferDetails?.formattedPrice ?: return@mapNotNull null
            DonationTier(id = id, name = product.name, price = price)
        }
    }

    private companion object {
        const val MAX_RECONNECT_ATTEMPTS = 5
        const val MAX_CONSUME_ATTEMPTS = 3
        const val RECONNECT_DELAY_MS = 1_000L
        val RETRYABLE_RESPONSE_CODES = setOf(
            BillingClient.BillingResponseCode.SERVICE_DISCONNECTED,
            BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
            BillingClient.BillingResponseCode.NETWORK_ERROR,
            BillingClient.BillingResponseCode.ERROR,
        )
    }
}

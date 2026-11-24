package app.pensel.core.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import app.pensel.core.model.SettingsStore
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume

/** What the Pro sheet shows (decision 0011). */
data class ProState(
    /** Pro features are open: bought, or the developer switch in debug builds. */
    val unlocked: Boolean = false,
    /** The purchase is paid for but not complete yet (a pending payment method). */
    val pending: Boolean = false,
    /** Play's localised price, or null while it is unknown (offline, Play unavailable). */
    val price: String? = null,
    /** Debug builds only: Pro is on through the developer switch, not a purchase. */
    val developerUnlock: Boolean = false,
)

/**
 * Pensel Pro: one non-consumable in-app product, bought once through Google Play (decision 0011).
 *
 * The last known answer is kept in settings, so Pro stays unlocked offline and from the first frame; Play's answer
 * replaces it as soon as Play replies. Only a definite "not owned" from Play locks Pro again (a refund); errors never do.
 */
class ProManager(
    context: Context,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    /** Allows [setDeveloperUnlock]: true only in debug builds. */
    private val developerBuild: Boolean,
) {
    private val _state = MutableStateFlow(ProState())
    val state: StateFlow<ProState> = _state

    private val _unlocked = MutableStateFlow(false)
    /** Whether Pro features are open; what the rest of the app gates on. */
    val unlocked: StateFlow<Boolean> = _unlocked

    private var owned = false
    private var developerUnlock = false
    private var details: ProductDetails? = null
    private val connectMutex = Mutex()

    private val client = BillingClient.newBuilder(context.applicationContext)
        .setListener { result, purchases -> scope.launch { onPurchasesUpdated(result, purchases) } }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    /** Reads the saved answer, then asks Play. Call once at start. */
    fun start() {
        scope.launch {
            owned = settings.get(KeyOwned) == "true"
            developerUnlock = developerBuild && settings.get(KeyDeveloper) == "true"
            publish()
            refresh()
        }
    }

    /** Asks Play again (app start, the Pro sheet opening, "Restore purchase"). Returns whether Pro is owned. */
    suspend fun refresh(): Boolean {
        if (!connect()) return owned
        val purchases = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(ProductType.INAPP).build())
        if (purchases.billingResult.responseCode == BillingResponseCode.OK) {
            handle(purchases.purchasesList, definite = true)
        } else {
            Log.w(Tag, "purchases: ${purchases.billingResult.debugMessage}")
        }
        if (details == null) loadDetails()
        return owned
    }

    /** Opens Play's purchase sheet. The outcome arrives in [state]. Returns false if Play could not show it. */
    suspend fun purchase(activity: Activity): Boolean {
        if (!connect()) return false
        val product = details ?: loadDetails() ?: return false
        val offerToken = product.oneTimePurchaseOfferDetailsList?.firstOrNull()?.offerToken
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(
            listOf(
                BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(product)
                    .apply { offerToken?.let(::setOfferToken) }
                    .build(),
            ),
        ).build()
        val result = client.launchBillingFlow(activity, params)
        if (result.responseCode != BillingResponseCode.OK) Log.w(Tag, "purchase flow: ${result.responseCode} ${result.debugMessage}")
        return result.responseCode == BillingResponseCode.OK
    }

    /** Debug builds: turn Pro on or off without buying, to try the Pro features. Ignored in release builds. */
    fun setDeveloperUnlock(on: Boolean) {
        if (!developerBuild) return
        developerUnlock = on
        publish()
        scope.launch { settings.put(KeyDeveloper, if (on) "true" else null) }
    }

    private suspend fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingResponseCode.OK -> handle(purchases.orEmpty(), definite = false)
            BillingResponseCode.ITEM_ALREADY_OWNED -> refresh()
            BillingResponseCode.USER_CANCELED -> Unit
            else -> Log.w(Tag, "purchase: ${result.responseCode} ${result.debugMessage}")
        }
    }

    /**
     * Applies Play's purchases. [definite]: the list is everything the user owns (a query), so an empty list means
     * Pro is not owned; a purchase update only lists what changed.
     */
    private suspend fun handle(purchases: List<Purchase>, definite: Boolean) {
        val pro = purchases.filter { ProductId in it.products }
        val bought = pro.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        for (p in bought) if (!p.isAcknowledged) acknowledge(p)
        val pending = pro.any { it.purchaseState == Purchase.PurchaseState.PENDING }
        val nowOwned = ProEntitlement.owned(previous = owned, boughtNow = bought.isNotEmpty(), definite = definite)
        if (nowOwned != owned) {
            owned = nowOwned
            settings.put(KeyOwned, if (owned) "true" else null)
        }
        _state.value = _state.value.copy(pending = pending && !owned)
        publish()
    }

    /** Play refunds a purchase that is not acknowledged within three days. */
    private suspend fun acknowledge(p: Purchase) {
        val r = client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build())
        if (r.responseCode != BillingResponseCode.OK) Log.w(Tag, "acknowledge: ${r.responseCode} ${r.debugMessage}")
    }

    private suspend fun loadDetails(): ProductDetails? {
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(ProductId).setProductType(ProductType.INAPP).build()),
        ).build()
        val result = client.queryProductDetails(params)
        if (result.billingResult.responseCode != BillingResponseCode.OK) {
            Log.w(Tag, "product: ${result.billingResult.responseCode} ${result.billingResult.debugMessage}")
            return null
        }
        details = result.productDetailsList?.firstOrNull { it.productId == ProductId }
        val price = details?.oneTimePurchaseOfferDetailsList?.firstOrNull()?.formattedPrice
        _state.value = _state.value.copy(price = price)
        return details
    }

    private suspend fun connect(): Boolean = connectMutex.withLock {
        if (client.isReady) return@withLock true
        suspendCancellableCoroutine { cont ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode != BillingResponseCode.OK) Log.w(Tag, "setup: ${result.responseCode} ${result.debugMessage}")
                    if (cont.isActive) cont.resume(result.responseCode == BillingResponseCode.OK)
                }

                override fun onBillingServiceDisconnected() {
                    if (cont.isActive) cont.resume(false)
                }
            })
        }
    }

    private fun publish() {
        val unlocked = owned || developerUnlock
        _state.value = _state.value.copy(unlocked = unlocked, developerUnlock = developerUnlock && !owned)
        _unlocked.value = unlocked
    }

    companion object {
        /** The one-time product in Play Console (decision 0011). */
        const val ProductId = "pensel_pro"
        private const val Tag = "PenselPro"
        private const val KeyOwned = "pro_owned"
        private const val KeyDeveloper = "pro_developer"
    }
}

/** The ownership rule, kept apart for tests: a purchase unlocks; only a full query can lock again. */
internal object ProEntitlement {
    fun owned(previous: Boolean, boughtNow: Boolean, definite: Boolean): Boolean = when {
        boughtNow -> true
        definite -> false
        else -> previous
    }
}

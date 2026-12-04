@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.bqsqwad.ai.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.BillingClient.ProductType
import com.bqsqwad.ai.core.NativeFeatureRegistry
import com.bqsqwad.ai.core.PlayBillingClient
import com.bqsqwad.ai.core.BrandCopy
import com.bqsqwad.ai.core.WorkspaceApiClient
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.temporal.ChronoUnit

private data class PlayCatalogEntry(val planId:String,val productId:String,val basePlanId:String?,val productType:String,val enabled:Boolean,val priceUsd:Double?,val billingPeriod:String?)
private data class LivePlan(val id:String,val name:String,val module:String,val features:List<String>,val limits:Map<String,String>,val price:Map<String,String> = emptyMap(),val priceNgn:Map<String,String> = emptyMap(),val productId:String? = null,val basePlans:List<String> = emptyList(),val trialDays:Int = 0,val trialEligible:Boolean = false,val offerId:String? = null,val paymentChannel:String = "play",val playEligible:Boolean = false,val contactSales:Boolean = false,val popular:Boolean = false,val sortOrder:Int = 0)
private fun isBusinessPlan(plan: LivePlan): Boolean =
    plan.module.equals("business", ignoreCase = true) && businessPlanTierOrder(plan) < 100

private fun businessPlanTierOrder(plan: LivePlan): Int {
    val key = (plan.id + " " + plan.name).lowercase(java.util.Locale.ROOT).filter { it.isLetterOrDigit() }
    return when {
        key.contains("bizstarter") || key.contains("businessstarter") -> 0
        key.contains("bizbasic") || key.contains("businessbasic") -> 1
        key.contains("bizstandard") || key.contains("businessstandard") -> 2
        key.contains("bizprofessional") || key.contains("businessprofessional") || key.contains("professionalbusiness") -> 3
        key.contains("bizbusiness") || key.contains("businessadvanced") -> 4
        key.contains("bizenterprise") || key.contains("businessenterprise") -> 5
        else -> 100
    }
}

private data class CatalogFeature(val id:String,val name:String,val description:String,val group:String,val comingSoon:Boolean)
private data class FeatureBinding(val planId:String,val featureId:String,val state:String,val quota:String?)
private data class PublicContactOption(val name:String,val module:String,val billingPeriod:String,val price:String,val features:List<String>,val limits:Map<String,String>)
private data class ContactSelection(val planId:String,val planName:String,val billingPeriod:String,val features:List<String>)
private data class UserEntitlement(val id:String,val planId:String,val productId:String,val product:String,val basePlanId:String?,val state:String,val renewalState:String,val endDate:String?)

internal fun orderCanonicalCreditPackIds(ids: Iterable<String>): List<String> {
    val available = ids.toSet()
    return listOf(
        "creditaddon25", "addon_credits_25", "addon-credits-25",
        "creditaddon50", "addon_credits_50", "addon-credits-50",
        "creditaddon100", "addon_credits_100", "addon-credits-100", "credit100",
        "creditaddon200", "addon_credits_200", "addon-credits-200", "credit250",
        "creditaddon500", "addon_credits_500", "addon-credits-500", "credit500",
        "credit1000"
    ).filter { it in available }
}

internal fun catalogCategoryHeaderIndex(totalItemCount: Int, trailingItemCount: Int, planCount: Int): Int =
    (totalItemCount - trailingItemCount - planCount - 1).coerceAtLeast(0)

/** A Play product is purchasable only when its currently returned offer matches
 * the selected billing period. ProductDetails existing by itself is insufficient:
 * Google Play can return a subscription product without the requested base plan.
 */
internal fun hasSelectedPlayPurchaseOffer(
    productType: String,
    selectedBasePlanId: String?,
    availableBasePlanIds: Iterable<String>,
    hasOneTimeOffer: Boolean
): Boolean = when (productType) {
    ProductType.SUBS -> !selectedBasePlanId.isNullOrBlank() &&
        availableBasePlanIds.any {
            it.equals(selectedBasePlanId, ignoreCase = true) ||
            (selectedBasePlanId.equals("weekly", ignoreCase = true) && it.equals("weakly", ignoreCase = true)) ||
            (selectedBasePlanId.equals("weakly", ignoreCase = true) && it.equals("weekly", ignoreCase = true))
        }
    ProductType.INAPP -> hasOneTimeOffer
    else -> false
}

private fun String.equalsAnyCatalogModule(modules: Set<String>): Boolean =
    modules.any { equals(it, ignoreCase = true) }

@Composable
fun ProductCatalogScreen(onBack:()->Unit, initialSection: String = "all") {
    val context=androidx.compose.ui.platform.LocalContext.current
    val activity=context as? Activity
    var signedIn by remember { mutableStateOf(com.google.firebase.auth.FirebaseAuth.getInstance().currentUser != null) }
    DisposableEffect(Unit) {
        val auth = com.google.firebase.auth.FirebaseAuth.getInstance()
        val listener = com.google.firebase.auth.FirebaseAuth.AuthStateListener { signedIn = it.currentUser != null }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }
    val scope=rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var catalogRefreshNonce by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var storeNotice by remember { mutableStateOf<String?>(null) }
    var offline by remember { mutableStateOf(false) }
    var plans by remember { mutableStateOf(emptyList<LivePlan>()) }
    var planSearch by remember { mutableStateOf("") }
    var selectedCategory by remember(initialSection) { mutableStateOf(when { initialSection.equals("credits", ignoreCase = true) -> "credits"; initialSection.equals("business", ignoreCase = true) -> "business"; initialSection.equals("truthguard", ignoreCase = true) -> "credits"; else -> "all" }) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = 0)
    var catalog by remember { mutableStateOf(emptyList<PlayCatalogEntry>()) }
    var features by remember { mutableStateOf(emptyList<CatalogFeature>()) }
    var bindings by remember { mutableStateOf(emptyList<FeatureBinding>()) }
    var playProducts by remember { mutableStateOf(emptyList<ProductDetails>()) }
    var billing by remember { mutableStateOf<PlayBillingClient?>(null) }
    var status by remember { mutableStateOf("") }
    var entitlement by remember { mutableStateOf<JSONObject?>(null) }
    var entitlements by remember { mutableStateOf(emptyList<UserEntitlement>()) }
    var contactPlan by remember { mutableStateOf<ContactSelection?>(null) }
    var salesNotice by remember { mutableStateOf<String?>(null) }
    var contactOptions by remember { mutableStateOf(emptyList<PublicContactOption>()) }
    var playManagement by remember { mutableStateOf<JSONObject?>(null) }
    var credits by remember { mutableStateOf<JSONObject?>(null) }

    fun load() {
        loading = true
        catalogRefreshNonce += 1
        // A previous unauthenticated catalog query cannot fetch Play mappings.
        // Retry on refresh so signing in does not require leaving this screen.
        billing?.refreshCatalog()
        error = null
        val cachedCatalog = context.getSharedPreferences("bq_product_catalog", Context.MODE_PRIVATE)
            .getString("catalog", null)
        val cachedSnapshot = cachedCatalog?.takeIf { it.isNotBlank() }?.let {
            runCatching { JSONObject(it) }.getOrNull()
        }
        val hasCachedCatalog = cachedSnapshot != null && parsePlans(cachedSnapshot).isNotEmpty()
        if (cachedSnapshot != null && hasCachedCatalog) {
            plans = parsePlans(cachedSnapshot)
            catalog = parseCatalog(cachedSnapshot)
            features = parseFeatures(cachedSnapshot)
            bindings = parseBindings(cachedSnapshot)
            contactOptions = parseContactOptions(cachedSnapshot)
            offline = true
            loading = false // Show cached catalog immediately with zero delay
        } else {
            offline = false
            loading = true
        }
        scope.launch {
            try {
                val api=WorkspaceApiClient()
                // Load the catalog and account state concurrently so plan display is not
                // blocked by slower balance, entitlement, or contact-status requests.
                val liveTask = async { api.nativeCatalog() }
                val creditsTask = if (signedIn) async { runCatching { api.credits() }.getOrNull() } else null
                val entitlementTask = if (signedIn) async { runCatching { api.entitlement() }.getOrNull() } else null
                val entitlementsTask = if (signedIn) async { runCatching { parseUserEntitlements(api.entitlements()) }.getOrDefault(emptyList()) } else null
                val playManagementTask = if (signedIn) async { runCatching { api.playSubscriptionManagement() }.getOrNull() } else null
                val salesNoticeTask = if (signedIn) async {
                    runCatching {
                        val a=api.contactSalesStatus().optJSONArray("requests")
                        val rows=a?.let { (0 until it.length()).mapNotNull { i -> it.optJSONObject(i) } } ?: emptyList()
                        val contacted=rows.firstOrNull { it.optString("status")=="contacted" }
                        val seen=rows.firstOrNull { it.optString("status")=="seen" }
                        contacted?.let { "Sales has contacted you about "+it.optString("planName").ifBlank{"your request"}+". Check your email." }
                            ?: seen?.let { "Your Contact Sales request for "+it.optString("planName").ifBlank{"your request"}+" has been seen by our sales team." }
                    }.getOrNull()
                } else null
                val live=liveTask.await()
                val livePlans = parsePlans(live)
                val catalogWarnings = live.optJSONObject("catalogStatus")?.optJSONArray("warnings")
                    ?.let { warnings -> List(warnings.length()) { index -> warnings.optString(index) }.filter { it.isNotBlank() } }
                    .orEmpty()
                if (livePlans.isEmpty() && hasCachedCatalog) {
                    // A transient/partial backend response must not erase the last valid
                    // BQ catalog or replace it with an empty screen.
                    offline = true
                    status = "The live catalog returned no plans. Showing the last synced BQ Sqwad AI catalog."
                } else {
                    offline = false
                    plans = livePlans
                    if (livePlans.isNotEmpty()) {
                        error = null
                    }
                    catalog = parseCatalog(live)
                    features = parseFeatures(live)
                    bindings = parseBindings(live)
                    contactOptions = parseContactOptions(live)
                    if (livePlans.isEmpty()) {
                        status = buildString {
                            append("The BQ Sqwad AI catalog endpoint returned zero visible plans.")
                            if (catalogWarnings.isNotEmpty()) append(" Catalog data warnings: ").append(catalogWarnings.joinToString(", "))
                            append(" Please refresh the catalog or try again later. No sample prices have been shown.")
                        }
                    }
                    context.getSharedPreferences("bq_product_catalog",Context.MODE_PRIVATE).edit()
                        .putString("catalog",live.toString()).apply()
                }
                if (signedIn) {
                    credits = creditsTask?.await()
                    entitlement = entitlementTask?.await()
                    entitlements = entitlementsTask?.await().orEmpty()
                    playManagement = playManagementTask?.await()
                    salesNotice = salesNoticeTask?.await()
                } else {
                    credits = null
                    entitlement = null
                    entitlements = emptyList()
                    playManagement = null
                    salesNotice = null
                }
            } catch(t:Throwable) {
                if (plans.isNotEmpty() || hasCachedCatalog) {
                    offline = true
                    error = null
                    status = "Showing cached catalog. Tap refresh to update."
                } else {
                    error = safeUserFacingIssue(t, "Could not load plans. Please retry.")
                }
            } finally {
                loading = false
            }
        }
    }

    DisposableEffect(activity) {
        if(activity!=null){
            val manager=PlayBillingClient(activity, onPurchaseState={state->
                status = state.message
                when (state.status) {
                    "catalog_loaded" -> {
                        playProducts = billing?.availableProducts().orEmpty()
                        storeNotice = null
                        error = null
                        loading = false
                    }
                    "catalog_failed" -> {
                        val safe = BrandCopy.checkout(state.message)
                        storeNotice = safe
                        if (plans.isNotEmpty()) {
                            error = null
                        }
                        // Play store errors must never hide the native catalog of plans
                    }
                    "success" -> load()
                }
            })
            billing=manager; manager.start()
            onDispose{manager.close()}
        } else onDispose{}
    }
    LaunchedEffect(billing, catalogRefreshNonce) {
        repeat(30) {
            val manager = billing
            if (manager?.hasCompletedCatalogQuery() == true) {
                playProducts = manager.availableProducts()
                if (playProducts.isNotEmpty()) {
                    storeNotice = null
                } else {
                    storeNotice = "Checkout is reconnecting. Prices will appear in a moment."
                }
                if (plans.isNotEmpty()) {
                    error = null
                }
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(400)
        }
        val manager = billing
        playProducts = manager?.availableProducts().orEmpty()
        if (playProducts.isEmpty()) {
            storeNotice = "Checkout is reconnecting. Prices will appear in a moment."
        }
        if (plans.isNotEmpty()) {
            error = null
        }
    }
    LaunchedEffect(signedIn){load()}
    // Catalog and account state load once when this screen opens or the
    // authentication state changes. Checkout success explicitly refreshes them;
    // avoid polling credits and entitlements every 15 seconds while the user
    // is simply browsing the catalog.
    LaunchedEffect(signedIn) {
        if (!signedIn) {
            credits = null
            entitlements = emptyList()
        }
    }

    // Customer plans come only from the live/cached server catalog. Add-ons and
    // capability-only products stay out of the general plan browser until configured.
    // Consumer feature plans (Companion, Learning, TruthGuard, Life Mathis,
    // Frontier) are retired: those features run on the shared credit balance.
    // Business add-ons are only offered from the Business AI section.
    val retiredConsumerModules = setOf("companion", "learning", "truthguard", "truth-guard", "frontier", "life-mathis", "lifemathis", "lifematters")
    val businessAddonModules = setOf("business-addon", "business-addons")
    val customerPlanModules = plans.filter { plan ->
        val module = plan.module.lowercase(java.util.Locale.ROOT)
        module !in setOf("learning-capability") &&
            !module.contains("capability") &&
            module !in retiredConsumerModules &&
            module !in businessAddonModules
    }
    val creditPackOrder = orderCanonicalCreditPackIds(customerPlanModules.map { it.id })
    val creditPacks = customerPlanModules.filter { it.id in creditPackOrder }
        .sortedBy { creditPackOrder.indexOf(it.id) }
    val nonCreditCustomerPlans = customerPlanModules.filter { it.module.lowercase(java.util.Locale.ROOT) != "credits" }
    // Deprecated consumer feature plans migrated to unified credit billing
    val categorySpecs = listOf(
        Triple("business", "Business AI", setOf("business")),
        Triple("organization", "Organization Studio", setOf("organization", "organization-studio")),
        Triple("data-analysis", "Data Analyst", setOf("data-analysis", "data-analyst"))
    ).filter { spec -> nonCreditCustomerPlans.any { it.module.equalsAnyCatalogModule(spec.third) } }
    val normalizedSearch = planSearch.trim().lowercase(java.util.Locale.ROOT)
    val compactSearch = normalizedSearch.filter { it.isLetterOrDigit() }
    val filteredCustomerPlans = nonCreditCustomerPlans.filter { plan ->
        val categoryMatch = selectedCategory == "all" ||
            categorySpecs.firstOrNull { it.first == selectedCategory }?.third?.contains(plan.module.lowercase(java.util.Locale.ROOT)) == true
        val searchText = (plan.id + " " + plan.name + " " + plan.module)
            .lowercase(java.util.Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        val compactText = searchText.filter { it.isLetterOrDigit() }
        categoryMatch && (normalizedSearch.isBlank() || searchText.contains(normalizedSearch) || compactText.contains(compactSearch))
    }.sortedWith(
        compareBy<LivePlan> {
            when {
                selectedCategory == "truthguard" && (it.price.containsKey("free") || it.paymentChannel.equals("free", ignoreCase = true) || it.id.contains("free", ignoreCase = true)) -> 0
                selectedCategory == "truthguard" -> 1
                it.module.equals("business", ignoreCase = true) || it.module.equals("business-ai", ignoreCase = true) -> businessPlanTierOrder(it)
                else -> it.sortOrder
            }
        }.thenBy {
            if (it.module.equals("business", ignoreCase = true) || it.module.equals("business-ai", ignoreCase = true)) it.sortOrder
            else 0
        }.thenBy { it.name.lowercase(java.util.Locale.ROOT) }
    )

    val showScrollToTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 1 }
    }

    Scaffold(
        topBar={
            TopAppBar(
                title={Column{Text("Plans & Credits",maxLines=1,fontWeight=FontWeight.Bold);Text("BQ Sqwad AI catalog",style=MaterialTheme.typography.labelSmall)}},
                navigationIcon={IconButton(onClick=onBack){Icon(Icons.Default.ArrowBack,contentDescription="Back")}},
                actions={IconButton(onClick={ load() }){Icon(Icons.Default.Refresh,contentDescription="Refresh products")}}
            )
        },
        floatingActionButton={
            if (showScrollToTop) {
                FloatingActionButton(
                    onClick = { scope.launch { listState.animateScrollToItem(0) } },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(bottom = 16.dp)
                ) {
                    Icon(Icons.Default.ExpandLess, contentDescription = "Scroll to top")
                }
            }
        }
    ){padding->
        LaunchedEffect(initialSection, loading, error) {
            if (!loading && error == null && initialSection.equals("credits", ignoreCase = true)) {
                kotlinx.coroutines.delay(50)
                if (listState.layoutInfo.totalItemsCount > 1) listState.animateScrollToItem(1)
            }
        }
        // Smooth scrolling is triggered only on initial load for direct sections or explicit category taps,
        // allowing free bidirectional scrolling without forced lock or snapping up/down.
        LaunchedEffect(initialSection) {
            if (initialSection != "all" && initialSection != "credits" && initialSection.isNotBlank()) {
                kotlinx.coroutines.delay(100)
                if (listState.layoutInfo.totalItemsCount > 2) {
                    listState.scrollToItem(0)
                }
            }
        }
        when{
            loading && plans.isEmpty()->ProductLoading(Modifier.padding(padding))
            error!=null && plans.isEmpty()->ProductError(Modifier.padding(padding), error ?: "Could not load plans. Please retry.", ::load)
            else->LazyColumn(state=listState, modifier=Modifier.fillMaxSize().padding(padding).padding(horizontal=16.dp),contentPadding=PaddingValues(top=16.dp,bottom=32.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                storeNotice?.let { notice -> item { Card(Modifier.fillMaxWidth(), colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.secondaryContainer)) { Row(Modifier.padding(12.dp), verticalAlignment=Alignment.CenterVertically) { Text(notice, Modifier.weight(1f), style=MaterialTheme.typography.bodySmall); TextButton(onClick={ storeNotice = null; billing?.refreshCatalog() }) { Text("Retry") } } } }
                }
                credits?.let { balance ->
                    item {
                        Card(Modifier.fillMaxWidth(), shape=RoundedCornerShape(18.dp), colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer)) {
                            Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                Text("Available credit balance", style=MaterialTheme.typography.titleMedium, fontWeight=FontWeight.Bold, color=MaterialTheme.colorScheme.onPrimaryContainer)
                                val unlimited = balance.optBoolean("adminUnlimited", false)
                                val available = balance.optDouble("available", balance.optDouble("balance", 0.0))
                                val balanceText = if (unlimited) "Unlimited" else String.format(java.util.Locale.US, "%,.2f", available).trimEnd('0').trimEnd('.')
                                Text(if (unlimited) balanceText else "$balanceText credits", style=MaterialTheme.typography.headlineMedium, fontWeight=FontWeight.Bold, color=MaterialTheme.colorScheme.onPrimaryContainer)
                                Text("Your balance updates from your account. Feature usage is charged automatically at the configured BQ Sqwad AI rate.", style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                    }
                }
                item {
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("Credit packs", style=MaterialTheme.typography.headlineSmall, fontWeight=FontWeight.Bold)
                        Text("Buy credits for eligible AI features. Prices are shown in your local currency.", color=MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("APP PURCHASES: eligible purchases on this screen use the app's secure checkout and are verified before credits are added. WEBSITE PURCHASES: purchases made on bqsqwadai.com are processed separately and are not charged through this app.", color=MaterialTheme.colorScheme.onSurfaceVariant, style=MaterialTheme.typography.bodySmall)
                    }
                }
                if (creditPacks.isEmpty()) {
                    item {
                        Card(Modifier.fillMaxWidth(), shape=RoundedCornerShape(18.dp)) {
                            Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                Text("Credit packs are loading, tap to retry", fontWeight=FontWeight.SemiBold)
                                Button(onClick=::load, modifier=Modifier.fillMaxWidth()) { Text("Retry credit packs") }
                            }
                        }
                    }
                } else {
                    items(creditPacks, key={ "credit-pack:" + it.id }) { plan ->
                        LivePlanCard(
                            plan,
                            catalog.filter { it.planId == plan.id && it.enabled },
                            playProducts,
                            billing,
                            onContact = { contactPlan = ContactSelection(plan.id, plan.name, "custom", plan.features) },
                            onStatus = { status = it },
                            onContinueFree = onBack
                        )
                    }
                }
                stickyHeader(key="catalog-categories") {
                    Surface(color=MaterialTheme.colorScheme.surface, tonalElevation=4.dp, modifier=Modifier.fillMaxWidth()) {
                        LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp), contentPadding=PaddingValues(vertical=8.dp)) {
                            item {
                                FilterChip(selected=selectedCategory=="credits", onClick={
                                    selectedCategory="credits"
                                    scope.launch { listState.animateScrollToItem(1) }
                                }, label={Text("Credits")})
                            }
                            item {
                                FilterChip(selected=selectedCategory=="all", onClick={
                                    selectedCategory="all"
                                    scope.launch { listState.animateScrollToItem(0) }
                                }, label={Text("All")})
                            }
                            items(categorySpecs, key={it.first}) { category ->
                                FilterChip(
                                    selected=selectedCategory==category.first,
                                    onClick={
                                        planSearch = ""
                                        selectedCategory = category.first
                                        scope.launch { listState.animateScrollToItem(0) }
                                    },
                                    colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Color(0xFF1565C0), selectedLabelColor=Color.White),
                                    label={Text(if(category.first=="business") "Business AI" else category.second, maxLines=1)}
                                )
                            }
                        }
                    }
                }
                if(offline)item{ProductNotice("Offline mode","Showing the last successfully synced catalog. Purchases are available when you're back online.")}
                item{Surface(shape=RoundedCornerShape(20.dp),tonalElevation=3.dp,modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){BqLogo(56.dp);Text("Your AI. One connected ecosystem.",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold);Text("Explore BQ Sqwad AI workspaces and compare plan options. Eligible purchases inside this Android app use secure in-app checkout and are verified before access or credits are granted. Website purchases are processed separately.",color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium);if(nonCreditCustomerPlans.isNotEmpty())Text("${nonCreditCustomerPlans.size} available plans",style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.primary)}}}
                if(plans.isEmpty()) item {
                    ProductNotice(
                        "No plans configured yet",
                        "No active plans are available right now. Please refresh this screen or try again later."
                    )
                }
                if(status.isNotBlank())item{Text(status,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                salesNotice?.let { notice -> item { ProductNotice("Sales update", notice) } }
                item {
                    OutlinedButton(
                        onClick = {
                            if (billing?.isReady() == true) {
                                billing?.restorePurchases()
                                status = "Checking your purchases and restoring verified access…"
                            } else {
                                billing?.refreshCatalog()
                                status = "Connecting to store billing… please retry in a moment."
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Restore purchases") }
                }

                if (playManagement?.optBoolean("hasSubscription", false) == true) {
                    item {
                        val autoRenew = playManagement?.optBoolean("autoRenewEnabled", false) == true
                        Surface(
                            shape=RoundedCornerShape(22.dp),
                            tonalElevation=4.dp,
                            modifier=Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(18.dp), verticalArrangement=Arrangement.spacedBy(10.dp)) {
                                Text("Your subscription", style=MaterialTheme.typography.titleLarge, fontWeight=FontWeight.Bold)
                                Text(
                                    if (autoRenew) "Auto-renewal is ON. Your subscription renews automatically unless you turn it off in your subscription settings."
                                    else "Auto-renewal is OFF. Access remains available until the current paid period ends.",
                                    color=if (autoRenew) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                                    fontWeight=FontWeight.SemiBold
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            val url = playManagement?.optString("managementUrl").orEmpty()
                                            if (url.isNotBlank()) {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                                status = "Your Play subscriptions page opened. Turn off auto-renewal there; your access remains until the paid period ends."
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Text(if (autoRenew) "Cancel renewal" else "Manage plan", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val url = playManagement?.optString("paymentMethodManagementUrl").orEmpty()
                                            if (url.isNotBlank()) context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                    ) { Text("Payment method", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) }
                                }
                                Text(
                                    if (autoRenew) "Turn off auto-renewal opens the Play subscriptions page. BQ Sqwad AI will refresh your verified access after the change." else "Auto-renewal is currently off. You can manage or resubscribe through the Play subscriptions page. BQ Sqwad AI will refresh your verified access after the change.",
                                    style=MaterialTheme.typography.bodySmall,
                                    color=MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (entitlements.isNotEmpty()) {
                    val expiring = entitlements.filter { daysUntil(it.endDate) in 0L..7L }
                    if (expiring.isNotEmpty()) item {
                        Surface(shape=RoundedCornerShape(18.dp), color=MaterialTheme.colorScheme.errorContainer, modifier=Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                Text("Plan expiry notice", fontWeight=FontWeight.Bold, color=MaterialTheme.colorScheme.onErrorContainer)
                                Text(if (expiring.size == 1) "A paid feature plan expires within 7 days." else expiring.size.toString() + " feature plans expire within 7 days.", color=MaterialTheme.colorScheme.onErrorContainer)
                                expiring.forEach { row ->
                                    val name = plans.firstOrNull { it.id == row.planId }?.name ?: row.product.ifBlank { row.planId }
                                    val days = daysUntil(row.endDate)
                                    Text(name + " • " + if (days <= 0) "expires today" else days.toString() + " days to expire", fontWeight=FontWeight.SemiBold, color=MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                    item {
                        Surface(shape=RoundedCornerShape(20.dp), tonalElevation=3.dp, modifier=Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(18.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
                                Text("Current plans", style=MaterialTheme.typography.titleLarge, fontWeight=FontWeight.Bold)
                                Text("Your verified feature access and renewal dates.", color=MaterialTheme.colorScheme.onSurfaceVariant)
                                entitlements.forEach { row ->
                                    val plan = plans.firstOrNull { it.id == row.planId }
                                    val days = daysUntil(row.endDate)
                                    val warning = days in 0L..7L
                                    Card(Modifier.fillMaxWidth(), colors=CardDefaults.cardColors(containerColor=if (warning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh), shape=RoundedCornerShape(16.dp)) {
                                        Column(Modifier.padding(14.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                            Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(plan?.name ?: row.product.ifBlank { row.planId.ifBlank { "Feature plan" } }, fontWeight=FontWeight.Bold)
                                                    Text(row.basePlanId?.replace('-', ' ')?.replaceFirstChar { it.uppercase() } ?: "Active access", style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                Text(row.state.replace('_',' ').replaceFirstChar{it.uppercase()}, style=MaterialTheme.typography.labelLarge, color=if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                            }
                                            row.endDate?.let { date ->
                                                val expiryText = when {
                                                    days < 0 -> "Expired"
                                                    days == 0L -> "Expires today"
                                                    days <= 7L -> days.toString() + " days to expire"
                                                    else -> "Renews / access until " + formatEntitlementDate(date)
                                                }
                                                Text(expiryText, fontWeight=if (warning) FontWeight.Bold else FontWeight.Medium, color=if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            if (days < 0 || row.state.equals("expired", ignoreCase = true)) {
                                                Text(
                                                    "This feature plan has finished. Renew or subscribe to regain access to advanced AI capabilities, higher token limits, and priority features.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                if (plan != null && plan.features.isNotEmpty()) {
                                                    Text("Advanced features included:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                                    plan.features.take(4).forEach { feat ->
                                                        Text("• $feat", style = MaterialTheme.typography.bodySmall)
                                                    }
                                                }
                                                val context = androidx.compose.ui.platform.LocalContext.current
                                                OutlinedButton(
                                                    onClick = {
                                                        val playSubsIntent = android.content.Intent(
                                                            android.content.Intent.ACTION_VIEW,
                                                            android.net.Uri.parse("https://play.google.com/store/account/subscriptions?package=" + context.packageName)
                                                        )
                                                        context.startActivity(playSubsIntent)
                                                    },
                                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                                ) {
                                                    Text("Manage Play subscription")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else entitlement?.let { ent ->
                    if (ent.optBoolean("exists", false)) item {
                        Surface(shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.surfaceContainerHigh,modifier=Modifier.fillMaxWidth()){
                            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                Text("Current plan",fontWeight=FontWeight.Bold)
                                Text(plans.firstOrNull { it.id == ent.optString("planId") }?.name?.ifBlank { null } ?: "Current plan")
                                Text(ent.optString("state").ifBlank{ent.optString("status").ifBlank{"Active"}}.replace('_',' ').replaceFirstChar{it.uppercase()},style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                                ent.optString("endDate").takeIf{it.isNotBlank()}?.let{Text("Access end: "+it.take(10),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                            }
                        }
                    }
                }
                if (plans.isNotEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                BqLogo(42.dp)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("BQ Sqwad AI plans", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                    Text("Clear options by workspace. Eligible feature usage is handled automatically.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    item { Text("Browse plans", style=MaterialTheme.typography.titleLarge, fontWeight=FontWeight.Bold) }
                    item {
                        OutlinedTextField(
                            value = planSearch,
                            onValueChange = { planSearch = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Search plans") },
                            placeholder = { Text("Business, TruthGuard, Learning…") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }
                        )
                    }
                    if (filteredCustomerPlans.isEmpty()) {
                        item {
                            Text(
                                if (customerPlanModules.isEmpty()) "No live plans are configured yet. Refresh the catalog to check again."
                                else "No plans match your search. Try another name or category.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    } else {
                        val moduleTitles = categorySpecs.associate { it.first to it.second }
                        val categoryForModule: (String) -> String = { module ->
                            categorySpecs.firstOrNull { spec -> module.lowercase(java.util.Locale.ROOT) in spec.third }?.first
                                ?: "other"
                        }
                        filteredCustomerPlans.groupBy { categoryForModule(it.module) }
                            .toList()
                            .sortedWith(compareBy<Pair<String, List<LivePlan>>> {
                                categorySpecs.indexOfFirst { spec -> spec.first == it.first }.let { index -> if (index < 0) Int.MAX_VALUE else index }
                            }.thenBy { it.first })
                            .forEach { (categoryKey, categoryPlans) ->
                                item(key = "category:" + categoryKey) {
                                    Text(
                                        moduleTitles[categoryKey] ?: "Other plans",
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                categoryPlans.sortedWith(compareBy<LivePlan> { if (it.module.equals("business", ignoreCase = true) || it.module.equals("business-ai", ignoreCase = true)) businessPlanTierOrder(it) else it.sortOrder }.thenBy { it.name.lowercase(java.util.Locale.ROOT) }).forEach { plan ->
                                    item(key = "plan:" + plan.id) {
                                        LivePlanCard(
                                            plan,
                                            catalog.filter { it.planId == plan.id && it.enabled },
                                            playProducts,
                                            billing,
                                            onContact = { contactPlan = ContactSelection(plan.id, plan.name, "custom", plan.features) },
                                            onStatus = { status = it },
                                            onContinueFree = onBack
                                        )
                                    }
                                }
                            }
                    }
                }
                // Customer catalog intentionally contains plans, credits, and Contact Sales only.
                // Google Play's product/base-plan projection is intentionally not rendered
                // as a second catalog. It is an internal checkout mapping only. Users see
                // the BQ Sqwad AI catalog above; Play details are queried only to resolve
                // the selected product/base plan and launch secure checkout.
                if(contactOptions.isNotEmpty()){
                    item{Text("Contact Sales",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
                    items(contactOptions,key={it.name+":"+it.billingPeriod}){option->
                        Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){
                            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                Text(option.name,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                                Text(option.billingPeriod.replaceFirstChar{it.uppercase()}+" • Contact Sales",color=MaterialTheme.colorScheme.onSurfaceVariant)
                                Button(onClick={contactPlan=ContactSelection("",option.name,option.billingPeriod,option.features)},modifier=Modifier.fillMaxWidth()){Text("Contact Sales")}
                            }
                        }
                    }
                }
            }
        }
    }
    contactPlan?.let { selection ->
        ContactSalesDialog(selection.planId, selection.planName, selection.features, selection.billingPeriod, onDismiss = { contactPlan = null }) { notice ->
            salesNotice = notice
            contactPlan = null
        }
    }
}

@Composable
private fun humanizePlanLimit(key: String): String {
    val known = mapOf(
        "aiMessagesPerMonth" to "AI messages per month",
        "storageGb" to "Storage (GB)",
        "storageTb" to "Storage (TB)",
        "teamMembers" to "Team members",
        "socialChannels" to "Social channels",
        "trainingUploads" to "Training uploads",
        "assistants" to "Assistants",
        "everything" to "Included capacity",
        "conversationsPerMonth" to "Conversations per month"
    )
    return known[key] ?: key
        .replace(Regex("([a-z0-9])([A-Z])")) { match -> match.groupValues[1] + " " + match.groupValues[2] }
        .replace('_', ' ')
        .replaceFirstChar { it.uppercase() }
}

@Composable
private fun LivePlanCard(
    plan: LivePlan,
    playEntries: List<PlayCatalogEntry>,
    playProducts: List<ProductDetails>,
    billing: PlayBillingClient?,
    onContact: () -> Unit,
    onStatus: (String) -> Unit,
    onContinueFree: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // Google Play caps the price of a single product per country, so only
    // Business Starter offers a yearly base plan. Every higher Business tier is
    // Monthly only, even if an older server catalog still lists a yearly entry.
    val yearlyAllowed = !isBusinessPlan(plan) || businessPlanTierOrder(plan) == 0
    val supportedPeriods = (if (plan.playEligible) {
        playEntries.mapNotNull { it.billingPeriod?.takeIf { period -> period in setOf("monthly", "yearly", "term") } }
            .distinct()
    } else {
        plan.price.keys.filter { it in setOf("monthly", "yearly", "term") }
    }).filter { it != "yearly" || yearlyAllowed }
    var selectedPeriod by remember(plan.id) { mutableStateOf("") }
    LaunchedEffect(plan.id, supportedPeriods) {
        if (selectedPeriod !in supportedPeriods) {
            selectedPeriod = supportedPeriods.firstOrNull { it == "monthly" }
                ?: supportedPeriods.firstOrNull { it == "yearly" }
                ?: supportedPeriods.firstOrNull().orEmpty()
        }
    }
    // Prefer a one-time INAPP mapping for credit packs. Some existing catalog
    // configurations may still map the unchanged credit IDs as subscriptions.
    // In that case fall back to the configured base plan so checkout is not silently
    // disabled. This preserves all existing product/base-plan IDs and does not
    // convert a subscription into a consumable product.
    val isCreditPack = plan.module.equals("credits", ignoreCase = true)
    val isOneTimeAddOn = plan.id.startsWith("addon-credits-")
    val selectedEntry = if (isCreditPack) {
        playEntries.firstOrNull { it.productType == ProductType.INAPP }
            ?: playEntries.firstOrNull {
                it.basePlanId.equals(selectedPeriod, true) ||
                it.billingPeriod.equals(selectedPeriod, true) ||
                (selectedPeriod.equals("weekly", true) && it.basePlanId.equals("weakly", true))
            }
    } else {
        playEntries.firstOrNull {
            it.basePlanId.equals(selectedPeriod, true) ||
            it.billingPeriod.equals(selectedPeriod, true) ||
            (selectedPeriod.equals("weekly", true) && it.basePlanId.equals("weakly", true))
        }
    }
    val selectedProduct = selectedEntry?.let { entry -> playProducts.firstOrNull { it.productId == entry.productId } }
    val selectedProductHasOffer = selectedEntry != null && selectedProduct != null &&
        hasSelectedPlayPurchaseOffer(
            productType = selectedEntry.productType,
            selectedBasePlanId = selectedEntry.basePlanId,
            availableBasePlanIds = selectedProduct.subscriptionOfferDetails.orEmpty().map { it.basePlanId },
            hasOneTimeOffer = !selectedProduct.oneTimePurchaseOfferDetailsList.isNullOrEmpty()
        )
    val isFreePlan = plan.price.containsKey("free") || plan.paymentChannel == "free"
    val isContactSales = plan.contactSales || plan.paymentChannel == "contact_sales"
    // Do not use PackageManager installer metadata as a purchase gate. Installer
    // attribution can be absent or stale (for example after restore/device migration),
    // and it does not establish whether Google Play Billing is currently available.
    // BillingClient connectivity plus a live Play ProductDetails result are the
    // operational checks; the backend remains authoritative when verifying purchase tokens.
    val playBillingReady = billing?.isReady() == true
    val canPurchase = plan.playEligible && selectedEntry != null && selectedProductHasOffer && playBillingReady
    val purchaseBlockReason = when {
        com.google.firebase.auth.FirebaseAuth.getInstance().currentUser == null && !isFreePlan && !isContactSales -> "Sign in to buy this plan."
        isFreePlan || isContactSales || canPurchase -> null
        plan.paymentChannel == "website" -> "This option isn't available in the app."
        !plan.playEligible -> "This plan is not enabled for in-app purchase yet."
        !playBillingReady -> "In-app checkout is unavailable right now. Check that the store app is enabled, you're online, and try again."
        selectedEntry == null -> "This option isn't available right now."
        selectedProduct == null -> "This product isn't available for the current app or account. Refresh and try again."
        !selectedProductHasOffer -> "The selected billing period is not currently available. Refresh the catalog or contact support."
        else -> "This plan cannot be purchased in the app right now."
    }
    val moduleLabel = when (plan.module) {
        "business" -> "Business AI"
        "business-addon" -> "Business add-on"
        "learning" , "learning-capability" -> "Learning Studio"
        "learning-exam-addon" -> "Learning Studio exam add-on"
        "truthguard" -> "TruthGuard AI"
        "life-mathis" -> "Life Mathis"
        "companion" -> "AI Companion"
        "organization" -> "Organization AI / Studio"
        "frontier" -> "Frontier Lab"
        "data-analysis" -> "Data Analysis"
        "credits" -> "Credits & Top-ups"
        else -> "BQ Sqwad AI"
    }
    val storePriceText = selectedEntry?.let { entry ->
        when (entry.productType) {
            ProductType.SUBS -> selectedProduct?.subscriptionOfferDetails
                ?.firstOrNull { offer -> entry.basePlanId.isNullOrBlank() || offer.basePlanId == entry.basePlanId }
                ?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
            ProductType.INAPP -> selectedProduct?.oneTimePurchaseOfferDetailsList?.firstOrNull()?.formattedPrice
            else -> null
        }
    }
    // Never relabel the fallback USD catalog amounts as Naira. Use Play's localized
    // formatted price first, then an explicitly configured priceNgn value from the server.
    val displayPrices = if (plan.playEligible && supportedPeriods.isNotEmpty()) {
        plan.priceNgn.entries.filter { it.key in supportedPeriods }
    } else {
        plan.priceNgn.entries
    }
    val fallbackUsd = selectedEntry?.priceUsd?.let { String.format(java.util.Locale.US, "$%,.2f", it) }
        ?: plan.price[selectedPeriod]?.let { if (it.startsWith("$")) it else "\$$it" }
        ?: plan.price.values.firstOrNull()?.let { if (it.startsWith("$")) it else "\$$it" }
        ?: "\$0.00"
    val priceText = when {
        isContactSales -> "Contact Sales"
        isFreePlan -> "Free"
        plan.playEligible && !storePriceText.isNullOrBlank() && selectedEntry?.productType == ProductType.SUBS ->
            (selectedPeriod.replaceFirstChar { it.uppercase() } + ": " + storePriceText)
        plan.playEligible && !storePriceText.isNullOrBlank() -> storePriceText
        plan.playEligible && selectedEntry?.productType == ProductType.SUBS ->
            (selectedPeriod.replaceFirstChar { it.uppercase() } + ": " + fallbackUsd)
        plan.playEligible -> fallbackUsd
        else -> displayPrices.joinToString(" • ") { (period, value) ->
            val numeric = value.toDoubleOrNull()
            val shown = numeric?.let { String.format(java.util.Locale.US, "₦%,.2f", it) }
                ?: value.takeIf { it.contains("₦") }
                ?: fallbackUsd
            period.replaceFirstChar { it.uppercase() } + ": " + shown
        }.ifBlank { fallbackUsd }
    }
    val truthGuard = plan.module.equals("truthguard", ignoreCase = true)
    val tierContainer = when (plan.id) {
        "truthguardfree" -> MaterialTheme.colorScheme.surfaceVariant
        "tgplus" -> MaterialTheme.colorScheme.primaryContainer
        "tgpro" -> MaterialTheme.colorScheme.secondaryContainer
        "tgteam" -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val tierLabel = when (plan.id) {
        "truthguardfree" -> "STARTER"
        "tgplus" -> "PLUS"
        "tgpro" -> "PRO"
        "tgteam" -> "TEAM"
        else -> null
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = if (plan.popular) 4.dp else 1.dp),
        border = if (plan.popular) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement=Arrangement.spacedBy(7.dp)) {
            if (truthGuard) {
                Surface(
                    color=tierContainer,
                    shape=RoundedCornerShape(16.dp),
                    modifier=Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement=Arrangement.SpaceBetween,
                        verticalAlignment=Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("TruthGuard AI", style=MaterialTheme.typography.labelLarge, fontWeight=FontWeight.Bold)
                            Text(
                                when(plan.id) {
                                    "truthguardfree" -> "Essential claim checks"
                                    "tgplus" -> "Live evidence intelligence"
                                    "tgpro" -> "Deep verification suite"
                                    "tgteam" -> "Collaborative verification"
                                    else -> "Evidence-first verification"
                                },
                                style=MaterialTheme.typography.bodySmall
                            )
                        }
                        tierLabel?.let { Text(it, style=MaterialTheme.typography.labelMedium, fontWeight=FontWeight.Bold) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(plan.name.ifBlank{"Plan"}, style=MaterialTheme.typography.titleLarge, fontWeight=FontWeight.Bold)
                    Text(moduleLabel, style=MaterialTheme.typography.labelMedium, color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if(plan.popular) BqStatusBadge("POPULAR")
            }
            if (supportedPeriods.size > 1) {
                LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    items(supportedPeriods) { period ->
                        FilterChip(selected=selectedPeriod == period, onClick={selectedPeriod=period}, label={Text(period.replaceFirstChar{it.uppercase()})})
                    }
                }
            }
            Text(priceText, style=MaterialTheme.typography.titleMedium, fontWeight=FontWeight.Bold, color=MaterialTheme.colorScheme.primary)
            if (isOneTimeAddOn) {
                Text("One-time purchase • no automatic renewal • buy again whenever you need more credits", style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val context = androidx.compose.ui.platform.LocalContext.current
            if(plan.trialEligible && plan.trialDays > 0) {
                Text(plan.trialDays.toString()+"-day free trial", fontWeight=FontWeight.SemiBold)
                Text("Eligible accounts can start a free trial. You can manage or cancel your subscription at any time in your store subscriptions settings.", style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (plan.features.isNotEmpty()) {
                Text("Included in this plan", style=MaterialTheme.typography.labelLarge, fontWeight=FontWeight.Bold)
                plan.features.forEach {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else {
                Text(
                    "Feature details are not configured for this item yet. Confirm availability with BQ Sqwad AI support before purchasing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (plan.limits.isNotEmpty()) {
                Text("Plan capacity", style=MaterialTheme.typography.labelLarge, fontWeight=FontWeight.Bold)
                plan.limits.forEach { (key, value) ->
                    Text(
                        humanizePlanLimit(key) + ": " + value,
                        style=MaterialTheme.typography.bodySmall,
                        color=MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (isFreePlan) {
                Text("Included at no cost with your account.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(
                    onClick = onContinueFree,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 10.dp)
                ) {
                    Text("Continue on Free plan", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelMedium)
                }
            } else if (plan.paymentChannel == "website" || (!canPurchase && !isContactSales)) {
                Text(
                    purchaseBlockReason ?: "This option isn't available in the app right now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                purchaseBlockReason?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Button(
                    onClick = {
                        when {
                            isContactSales -> onContact()
                            canPurchase -> {
                                val mgr = billing; val product = selectedProduct; val entry = selectedEntry
                                if (mgr == null || product == null || entry == null) {
                                    onStatus("Checkout is not ready yet. Please retry in a moment.")
                                } else {
                                onStatus("Confirming this option…")
                                mgr.refreshProductThen(product.productId, entry.productType) { fresh ->
                                    if (!fresh) {
                                        onStatus(BrandCopy.checkout("This option couldn't be confirmed right now. Please refresh and try again."))
                                    } else {
                                        val result = mgr.launchPurchase(product.productId, entry.basePlanId)
                                        // launchPurchase reports its own status when it returns null.
                                        if (result != null) {
                                            if (result.responseCode == com.android.billingclient.api.BillingClient.BillingResponseCode.OK) {
                                                onStatus("Opening secure checkout…")
                                            } else if (result.responseCode != com.android.billingclient.api.BillingClient.BillingResponseCode.USER_CANCELED) {
                                                onStatus(
                                                    BrandCopy.checkout(result.debugMessage.takeIf { it.isNotBlank() }
                                                        ?: "Checkout couldn't be completed. Please try again.")
                                                )
                                            }
                                        }
                                    }
                                }
                                }
                            }
                            else -> onStatus(purchaseBlockReason ?: "This plan is not currently purchasable on this device.")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    val icon = when {
                        isContactSales -> Icons.Default.Email
                        isOneTimeAddOn && canPurchase -> Icons.Default.ShoppingCart
                        canPurchase -> Icons.Default.Bolt
                        else -> null
                    }
                    if (icon != null) {
                        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        when {
                            isContactSales -> "Contact Sales"
                            isOneTimeAddOn && canPurchase -> "Buy Add-on"
                            canPurchase -> "Get ${plan.name.ifBlank { "Plan" }}"
                            plan.playEligible && selectedEntry == null -> "Unavailable — not mapped"
                            plan.playEligible && selectedProduct == null -> "Unavailable — missing"
                            plan.playEligible && !selectedProductHasOffer -> "Unavailable — no offer"
                            plan.playEligible && billing?.isReady() != true -> "Checkout loading…"
                            plan.paymentChannel == "website" -> "Not available in-app"
                            else -> "Not available in-app"
                        },
                        maxLines = 1,
                        softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}


private fun parseUserEntitlements(body:JSONObject):List<UserEntitlement> {
    val a=body.optJSONArray("items")?:JSONArray()
    return (0 until a.length()).mapNotNull { i ->
        val x=a.optJSONObject(i) ?: return@mapNotNull null
        UserEntitlement(x.optString("id"),x.optString("planId"),x.optString("productId"),x.optString("product"),x.optString("basePlanId").ifBlank{null},x.optString("state"),x.optString("renewalState"),x.optString("endDate").ifBlank{null})
    }.filter { it.planId.isNotBlank() || it.productId.isNotBlank() }
}

private fun daysUntil(value:String?):Long {
    if(value.isNullOrBlank()) return Long.MAX_VALUE
    return runCatching { ChronoUnit.DAYS.between(Instant.now(), Instant.parse(value)) }.getOrDefault(Long.MAX_VALUE)
}

private fun formatEntitlementDate(value:String):String {
    return runCatching { java.time.ZonedDateTime.parse(value).toLocalDate().toString() }.getOrElse { value.take(10) }
}

private fun parseContactOptions(body:JSONObject):List<PublicContactOption>{
    val root=catalogPayload(body)
    val a=root.optJSONArray("publicContactSales")?:root.optJSONObject("catalog")?.optJSONArray("publicContactSales")?:JSONArray()
    return (0 until a.length()).mapNotNull { i ->
        val x=a.optJSONObject(i) ?: return@mapNotNull null
        val f=x.optJSONArray("features")?:JSONArray()
        val l=x.optJSONObject("limits")?:JSONObject()
        val limits=mutableMapOf<String,String>(); l.keys().forEach{k->limits[k]=l.optString(k)}
        PublicContactOption(x.optString("name"),x.optString("module"),x.optString("billingPeriod"),x.optString("price"),List(f.length()){n->f.optString(n)}.filter{it.isNotBlank()},limits)
    }.filter{it.name.isNotBlank()}
}

private fun catalogPayload(body: JSONObject): JSONObject {
    val wrapped = body.optJSONObject("data") ?: body.optJSONObject("result")
    return if (wrapped != null && (
        wrapped.has("plans") || wrapped.has("catalog") || wrapped.has("sections") ||
            wrapped.has("products") || wrapped.has("features") || wrapped.has("bindings")
    )) wrapped else body
}

private fun parseCatalog(body:JSONObject):List<PlayCatalogEntry>{
    val root = catalogPayload(body)
    val a=root.optJSONArray("products") ?: root.optJSONObject("catalog")?.optJSONArray("products") ?: JSONArray()
    val visiblePlanIds = parsePlans(root).map { it.id }.toSet()
    return (0 until a.length()).mapNotNull { i ->
        val p=a.optJSONObject(i) ?: return@mapNotNull null
        PlayCatalogEntry(
            p.optString("planId"),
            p.optString("productId"),
            p.optString("basePlanId").ifBlank{null},
            p.optString("productType"),
            p.optBoolean("enabled",false),
            if(p.has("priceUsd") && !p.isNull("priceUsd")) p.optDouble("priceUsd") else null,
            p.optString("billingPeriod").ifBlank{null}
        )
    }.filter{it.productId.isNotBlank() && it.planId in visiblePlanIds}
}

private fun parsePlans(body:JSONObject):List<LivePlan>{
    // Accept the native endpoint and older cached/wrapped catalog envelopes,
    // including API clients that wrap successful JSON responses in data/result.
    val root = catalogPayload(body)
    val nested = root.optJSONObject("catalog")
    val sections = root.optJSONObject("sections") ?: nested?.optJSONObject("sections")
    val sectionPlans = JSONArray().apply {
        val keys = sections?.keys()
        while (keys != null && keys.hasNext()) {
            val section = sections.optJSONArray(keys.next()) ?: continue
            for (index in 0 until section.length()) {
                section.optJSONObject(index)?.let { put(it) }
            }
        }
    }
    val a = root.optJSONArray("plans")
        ?: nested?.optJSONArray("plans")
        ?: sectionPlans
    return (0 until a.length()).mapNotNull { i -> val p=a.optJSONObject(i) ?: return@mapNotNull null; val f=p.optJSONArray("features")?:JSONArray();val l=p.optJSONObject("limits")?:JSONObject();val limits=mutableMapOf<String,String>();l.keys().forEach{key->limits[key]=l.optString(key)};LivePlan(
            p.optString("id"),
            p.optString("name"),
            p.optString("module"),
            List(f.length()){n->f.optString(n)}.filter{it.isNotBlank()},
            limits,
            run {
                val priceObject=p.optJSONObject("price") ?: JSONObject()
                val values=mutableMapOf<String,String>()
                priceObject.keys().forEach { key -> values[key]=priceObject.optString(key) }
                values
            },
            run {
                val priceObject=p.optJSONObject("priceNgn") ?: JSONObject()
                val values=mutableMapOf<String,String>()
                priceObject.keys().forEach { key -> values[key]=priceObject.optString(key) }
                values
            },
            p.optString("productId").ifBlank { null },
            run {
                val baseArray = p.optJSONArray("basePlans") ?: JSONArray()
                List(baseArray.length()) { n -> baseArray.optString(n) }.filter { it.isNotBlank() }
            },
            p.optInt("trialDays",0),
            p.optBoolean("trialEligible",false),
            p.optString("offerId").ifBlank{null},
            p.optString("paymentChannel").ifBlank{if(p.optBoolean("playEligible",false))"play" else "website"},
            p.optBoolean("playEligible",false),
            p.optBoolean("contactSales",false),
            p.optBoolean("popular",false),
            p.optInt("sortOrder",0)
        )}.filter { plan ->
            val canonicalCreditPack = plan.id.matches(Regex("credit(100|250|500|1000)")) ||
                plan.id.matches(Regex("addon-credits-(100|200|500)")) ||
                plan.name.matches(Regex("(?i)(100|200|250|500|1,000) credits")) ||
                plan.name.contains("credit add-on", ignoreCase = true)
            val searchable = (plan.id + " " + plan.name + " " + plan.module)
                .lowercase(java.util.Locale.ROOT)
                .replace(Regex("[^a-z0-9]+"), " ")
                .trim()
            val compact = searchable.replace(" ", "")
            val featureSpecificLiveCredit =
                (searchable.contains("live") && searchable.contains("credit")) ||
                Regex("\\bai live m\\b").containsMatchIn(searchable) ||
                compact.contains("ailivem")
            val anyNonCanonicalCreditPlan =
                Regex("(^| )credits?( |$)").containsMatchIn(searchable) && !canonicalCreditPack
            val hiddenCustomerAddon = false
            plan.id.isNotBlank() && !hiddenCustomerAddon && !featureSpecificLiveCredit && !anyNonCanonicalCreditPlan &&
                (!plan.module.equals("credits", ignoreCase = true) || canonicalCreditPack)
        }.sortedWith(compareBy<LivePlan> { it.sortOrder }.thenBy { it.name.lowercase(java.util.Locale.ROOT) })
}

@Composable
private fun ProductLoading(modifier: Modifier) {
    Column(
        modifier.fillMaxSize().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BqLogo(76.dp)
        Text("Loading BQ Sqwad AI plans", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        CircularProgressIndicator()
        Text(
            "Loading the BQ Sqwad AI catalog and live prices…",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        repeat(3) { Card(Modifier.fillMaxWidth().height(96.dp), shape = RoundedCornerShape(18.dp)) {} }
    }
}
@Composable private fun ProductError(modifier:Modifier,message:String,retry:()->Unit){Column(modifier.fillMaxSize().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){BqLogo(64.dp);Spacer(Modifier.height(16.dp));Text("Could not load plans",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text(message,color=MaterialTheme.colorScheme.onSurfaceVariant);Spacer(Modifier.height(16.dp));Button(onClick=retry){Text("Try again")}}}
@Composable private fun ProductNotice(title:String,body:String){Surface(color=MaterialTheme.colorScheme.surfaceContainerHigh,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){Text(title,fontWeight=FontWeight.SemiBold);Text(body,color=MaterialTheme.colorScheme.onSurfaceVariant)}}}

private fun parseFeatures(body:JSONObject):List<CatalogFeature>{
    val root=catalogPayload(body)
    val a=root.optJSONArray("features")?:root.optJSONObject("catalog")?.optJSONArray("features")?:JSONArray()
    return List(a.length()){i -> val x=a.getJSONObject(i); CatalogFeature(x.optString("id"),x.optString("name"),x.optString("description"),x.optString("group"),x.optBoolean("comingSoon",false))}.filter{it.id.isNotBlank()}
}
private fun parseBindings(body:JSONObject):List<FeatureBinding>{
    val root=catalogPayload(body)
    val a=root.optJSONArray("bindings")?:root.optJSONObject("catalog")?.optJSONArray("bindings")?:JSONArray()
    return List(a.length()){i -> val x=a.getJSONObject(i); FeatureBinding(x.optString("planId"),x.optString("featureId"),x.optString("state","unavailable"),if(x.isNull("quota"))null else x.optString("quota"))}.filter{it.featureId.isNotBlank()}
}

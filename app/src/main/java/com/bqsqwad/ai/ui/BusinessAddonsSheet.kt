package com.bqsqwad.ai.ui

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.ProductDetails
import com.bqsqwad.ai.core.PlayBillingClient
import com.bqsqwad.ai.core.WorkspaceApiClient
import kotlinx.coroutines.launch
import org.json.JSONObject

/** One purchasable Business add-on as returned by GET /business/addons. */
internal data class BusinessAddonRow(
    val id: String,
    val name: String,
    val description: String,
    val eligible: Boolean,
    val quantity: Int,
    val expiresAt: String?,
    val productId: String?,
    val basePlanId: String?,
    val productType: String
)

internal fun parseBusinessAddons(body: JSONObject): List<BusinessAddonRow> {
    val products = body.optJSONArray("products")
    val productByPlan = mutableMapOf<String, Pair<String, String?>>()
    if (products != null) for (i in 0 until products.length()) {
        val p = products.optJSONObject(i) ?: continue
        val planId = p.optString("planId")
        if (planId.isNotBlank() && planId !in productByPlan) {
            productByPlan[planId] = p.optString("productId") to p.optString("basePlanId").takeIf { it.isNotBlank() && it != "null" }
        }
    }
    val items = body.optJSONArray("items") ?: return emptyList()
    return (0 until items.length()).mapNotNull { i ->
        val row = items.optJSONObject(i) ?: return@mapNotNull null
        val id = row.optString("id").ifBlank { return@mapNotNull null }
        val product = productByPlan[id]
        BusinessAddonRow(
            id = id,
            name = row.optString("name").ifBlank { id },
            description = row.optString("description"),
            eligible = row.optBoolean("eligible", false),
            quantity = row.optInt("quantity", 0),
            expiresAt = row.optString("expiresAt").takeIf { it.isNotBlank() && it != "null" },
            productId = product?.first?.takeIf { it.isNotBlank() },
            basePlanId = product?.second,
            productType = row.optString("productType", "subs")
        )
    }
}

internal const val BUSINESS_ADDON_PLAN_REQUIRED =
    "An active Business subscription is required before adding workspace add-ons. Choose a Business plan first."

internal fun addonPrice(details: ProductDetails?, basePlanId: String?): String? {
    if (details == null) return null
    details.oneTimePurchaseOfferDetailsList?.firstOrNull()?.formattedPrice?.let { return it }
    val offers = details.subscriptionOfferDetails.orEmpty()
    val offer = offers.firstOrNull { basePlanId != null && it.basePlanId == basePlanId && it.offerId == null }
        ?: offers.firstOrNull { basePlanId != null && it.basePlanId == basePlanId }
        ?: offers.firstOrNull()
    return offer?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
}

/**
 * Business add-ons, bought from inside the Business workspace. Add-ons extend
 * the workspace's Business plan and are never shown in the public plan catalog.
 * Prices always come from Google Play; the server verifies the purchase and
 * confirms an active Business plan before the add-on is granted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BusinessAddonsSheet(
    workspaceId: String?,
    onDismiss: () -> Unit,
    onPurchased: () -> Unit = {},
    onChooseBusinessPlan: () -> Unit = {}
) {
    val activity = LocalContext.current as? Activity
    val api = remember { WorkspaceApiClient() }
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<BusinessAddonRow>>(emptyList()) }
    // Add-ons stay locked until the server confirms an active base Business plan.
    var accessGranted by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var purchasing by remember { mutableStateOf<String?>(null) }
    var priceNonce by remember { mutableIntStateOf(0) }
    var catalogReady by remember { mutableStateOf(false) }

    fun load() {
        loading = true
        scope.launch {
            runCatching { api.businessAddons(workspaceId) }
                .onSuccess { body ->
                    rows = parseBusinessAddons(body)
                    accessGranted = body.optBoolean("accessGranted", false)
                }
                .onFailure { status = safeUserFacingIssue(it, "Add-ons could not be loaded."); statusIsError = true }
            loading = false
        }
    }
    val latestPurchased by rememberUpdatedState(onPurchased)
    val billing = remember(activity, workspaceId) {
        activity?.let { act ->
            PlayBillingClient(act, onPurchaseState = { state ->
                act.runOnUiThread {
                    when (state.status) {
                        "catalog_loaded" -> { catalogReady = true; priceNonce++ }
                        "catalog_failed" -> { catalogReady = true; status = state.message; statusIsError = true }
                        "success" -> { purchasing = null; status = "Add-on active for this workspace."; statusIsError = false; load(); latestPurchased() }
                        "failed" -> { purchasing = null; status = state.message; statusIsError = true }
                        "cancelled" -> { purchasing = null; status = state.message; statusIsError = false }
                        "pending", "verifying" -> { status = state.message; statusIsError = false }
                        else -> Unit
                    }
                }
            }, verifyWorkspaceId = workspaceId)
        }
    }
    DisposableEffect(billing) { billing?.start(); onDispose { billing?.close() } }
    LaunchedEffect(workspaceId) { load() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Business add-ons", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "Add-ons extend this workspace's Business plan. Prices shown are in your local currency.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!accessGranted && !loading) {
                Card(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            BUSINESS_ADDON_PLAN_REQUIRED,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(
                            onClick = { onDismiss(); onChooseBusinessPlan() },
                            shape = RoundedCornerShape(8.dp)
                        ) { Text("Choose a Business plan", maxLines = 1) }
                    }
                }
            }
            if (loading) Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            rows.forEach { row ->
                val details = remember(priceNonce, billing, row.productId) { row.productId?.let { billing?.productDetails(it) } }
                val price = addonPrice(details, row.basePlanId)
                val owned = row.quantity > 0
                val ownedSubscription = owned && row.productType == "subs"
                val canBuy = accessGranted && billing != null && details != null && row.eligible && purchasing == null && row.productId != null && !ownedSubscription
                Card(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                ) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(row.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            if (row.description.isNotBlank()) Text(row.description, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (owned) Text(
                                "Active" + (if (row.quantity > 1) " · ${row.quantity} units" else "") + (row.expiresAt?.let { " · renews/ends ${it.take(10)}" } ?: ""),
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (!accessGranted) {
                                    status = BUSINESS_ADDON_PLAN_REQUIRED
                                    statusIsError = true
                                    return@Button
                                }
                                if (!canBuy) return@Button
                                purchasing = row.id
                                status = null
                                val productId = row.productId
                                val result = if (productId.isNullOrBlank()) null else billing?.launchPurchase(productId, row.basePlanId)
                                if (result == null || result.responseCode != BillingClient.BillingResponseCode.OK) purchasing = null
                            },
                            enabled = canBuy,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            when {
                                purchasing == row.id -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                ownedSubscription -> Text("Active", maxLines = 1)
                                price != null -> Text(price, maxLines = 1)
                                catalogReady -> Text("Unavailable")
                                else -> Text("Loading…")
                            }
                        }
                    }
                }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

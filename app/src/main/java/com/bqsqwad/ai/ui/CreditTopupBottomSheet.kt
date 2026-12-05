package com.bqsqwad.ai.ui

import android.app.Activity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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

data class CreditPackItem(
    val productId: String,
    val title: String,
    val credits: Int
)

/** One-time Google Play credit packs. Prices always come from Google Play. */
val APPROVED_CREDIT_PACKS = listOf(
    CreditPackItem("addon_credits_25", "Starter Boost · 25 Credits", 25),
    CreditPackItem("addon_credits_50", "Growth Pack · 50 Credits", 50),
    CreditPackItem("addon_credits_100", "Popular Pack · 100 Credits", 100),
    CreditPackItem("addon_credits_200", "Power Pack · 200 Credits", 200),
    CreditPackItem("addon_credits_500", "Pro Bulk · 500 Credits", 500)
)

internal fun creditPackProductDetails(client: PlayBillingClient?, productId: String): ProductDetails? =
    client?.productDetails(productId)
        ?: client?.productDetails(productId.replace("addon_credits_", "creditaddon"))

internal fun creditPackPrice(details: ProductDetails?): String? =
    details?.oneTimePurchaseOfferDetailsList?.firstOrNull()?.formattedPrice

/**
 * In-feature credit top-up. Purchases run through Google Play right here and
 * are verified by the BQ Sqwad AI server before credits are added, so the user
 * never leaves the feature they are using.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreditTopupBottomSheet(
    onDismiss: () -> Unit,
    userCredits: Double? = null,
    onPurchaseStarted: (String) -> Unit = {},
    onPurchaseProduct: (String) -> Unit = {},
    onPurchaseCompleted: () -> Unit = {}
) {
    val activity = LocalContext.current as? Activity
    var status by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var catalogReady by remember { mutableStateOf(false) }
    var purchasing by remember { mutableStateOf<String?>(null) }
    var priceNonce by remember { mutableIntStateOf(0) }
    val latestCompleted by rememberUpdatedState(onPurchaseCompleted)
    val billing = remember(activity) {
        activity?.let { act ->
            PlayBillingClient(act, onPurchaseState = { state ->
                act.runOnUiThread {
                    when (state.status) {
                        "catalog_loaded" -> { catalogReady = true; priceNonce++ }
                        "catalog_failed" -> { catalogReady = true; status = state.message; statusIsError = true }
                        "success" -> {
                            purchasing = null
                            status = "Credits added. Your new balance is ready."
                            statusIsError = false
                            latestCompleted()
                        }
                        "failed" -> { purchasing = null; status = state.message; statusIsError = true }
                        "cancelled" -> { purchasing = null; status = state.message; statusIsError = false }
                        "pending", "verifying" -> { status = state.message; statusIsError = false }
                        else -> Unit
                    }
                }
            })
        }
    }
    DisposableEffect(billing) {
        billing?.start()
        onDispose { billing?.close() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Top up credits", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                buildString {
                    append("Credits work across every BQ Sqwad AI feature.")
                    if (userCredits != null) append(" Current balance: ${"%.2f".format(userCredits)} credits.")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (billing == null) {
                Text("Purchases aren't available on this screen.", color = MaterialTheme.colorScheme.error)
            }
            APPROVED_CREDIT_PACKS.forEach { pack ->
                val details = remember(priceNonce, billing) { creditPackProductDetails(billing, pack.productId) }
                val price = creditPackPrice(details)
                val canBuy = billing != null && details != null && purchasing == null
                val buy = {
                    if (canBuy) {
                        purchasing = pack.productId
                        status = null
                        onPurchaseStarted(pack.productId)
                        onPurchaseProduct(pack.productId)
                        val result = details?.productId?.let { billing?.launchPurchase(it) }
                        // null means checkout could not open (a failure state was already
                        // reported); any non-OK code means the Play sheet is not showing.
                        if (result == null || result.responseCode != BillingClient.BillingResponseCode.OK) purchasing = null
                    }
                }
                Card(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = canBuy) { buy() },
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(pack.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("+${pack.credits} credits · one-time purchase", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                        }
                        Button(onClick = { buy() }, enabled = canBuy, shape = RoundedCornerShape(8.dp)) {
                            when {
                                purchasing == pack.productId -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                price != null -> Text(price)
                                catalogReady -> Text("Unavailable")
                                else -> Text("Loading…")
                            }
                        }
                    }
                }
            }
            status?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

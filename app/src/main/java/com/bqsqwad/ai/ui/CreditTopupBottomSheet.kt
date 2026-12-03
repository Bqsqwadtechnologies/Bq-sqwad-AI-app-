package com.bqsqwad.ai.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class CreditPackItem(
    val productId: String,
    val title: String,
    val credits: Int,
    val priceUsd: String
)

val APPROVED_CREDIT_PACKS = listOf(
    CreditPackItem("addon_credits_25", "Starter Boost · 25 Credits", 25, "$3.50"),
    CreditPackItem("addon_credits_50", "Growth Pack · 50 Credits", 50, "$6.00"),
    CreditPackItem("addon_credits_100", "Popular Pack · 100 Credits", 100, "$11.00"),
    CreditPackItem("addon_credits_200", "Power Pack · 200 Credits", 200, "$20.00"),
    CreditPackItem("addon_credits_500", "Pro Bulk · 500 Credits", 500, "$43.00")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreditTopupBottomSheet(
    onDismiss: () -> Unit,
    userCredits: Double = 0.0,
    onPurchaseStarted: (String) -> Unit = {},
    onPurchaseProduct: (String) -> Unit = onPurchaseStarted
) {
    val handlePurchase = { id: String ->
        onPurchaseStarted(id)
        onPurchaseProduct(id)
        onDismiss()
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
            Text(
                "Top Up Credits",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Add credits to continue using BQ-7-Star across all features. Current balance: ${"%.2f".format(userCredits)} credits.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            APPROVED_CREDIT_PACKS.forEach { pack ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { handlePurchase(pack.productId) },
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(pack.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("+${pack.credits} instant BQ credits", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                        }
                        Button(
                            onClick = { handlePurchase(pack.productId) },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(pack.priceUsd)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

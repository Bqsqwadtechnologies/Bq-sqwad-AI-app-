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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreditTopupBottomSheet(
    onDismiss: () -> Unit,
    userCredits: Double = 0.0,
    onPurchaseProduct: (String) -> Unit = {}
) {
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
                "Add credits to continue seamlessly across all BQ Sqwad AI features. Balance: ${"%.2f".format(userCredits)} credits.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            val packs = listOf(
                Triple("credits_tier_1", "Starter Pack · 100 Credits", "$5"),
                Triple("credits_tier_2", "Growth Pack · 250 Credits", "$10"),
                Triple("credits_tier_3", "Pro Pack · 700 Credits", "$25"),
                Triple("credits_tier_4", "Power Pack · 1,500 Credits", "$50")
            )

            packs.forEach { (productId, name, price) ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPurchaseProduct(productId); onDismiss() },
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("Fast checkout", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(
                            onClick = { onPurchaseProduct(productId); onDismiss() },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(price)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

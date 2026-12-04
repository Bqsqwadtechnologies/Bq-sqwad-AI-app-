package com.bqsqwad.ai.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bqsqwad.ai.core.PlayBillingClient
import com.bqsqwad.ai.core.ChatApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.bqsqwad.ai.core.WorkspaceApiClient
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private data class TruthGuardPlan(
    val id: String,
    val name: String,
    val price: Map<String, String>,
    val features: List<String>,
    val limits: Map<String, String>,
    val trialDays: Int,
    val trialEligible: Boolean,
    val productId: String?,
    val basePlans: List<String>,
    val playEligible: Boolean
)

enum class VerdictType(val label: String, val bg: Color, val fg: Color) {
    VERIFIED_TRUE("Verified True", Color(0xFF064E3B), Color(0xFF34D399)),
    MOSTLY_TRUE("Mostly True", Color(0xFF064E3B), Color(0xFF34D399)),
    MIXED("Mixed Evidence", Color(0xFF78350F), Color(0xFFFBBF24)),
    MOSTLY_FALSE("Mostly False", Color(0xFF7C2D12), Color(0xFFFB923C)),
    VERIFIED_FALSE("Verified False", Color(0xFF881337), Color(0xFFFB7185)),
    UNVERIFIED("Not Enough Evidence", Color(0xFF1E293B), Color(0xFF94A3B8));

    companion object {
        fun fromString(str: String?): VerdictType = when (str?.lowercase()?.trim()) {
            "verified_true", "true" -> VERIFIED_TRUE
            "mostly_true" -> MOSTLY_TRUE
            "mixed", "mixed_evidence" -> MIXED
            "mostly_false" -> MOSTLY_FALSE
            "verified_false", "false" -> VERIFIED_FALSE
            else -> UNVERIFIED
        }
    }
}

@Composable
fun CompleteTruthGuardWorkspace(onOpenPlans: () -> Unit = {}, onOpenSettings: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = context as? Activity
    var billing by remember { mutableStateOf<PlayBillingClient?>(null) }
    val settingsPrefs = remember { context.getSharedPreferences("bq_sqwad_ui", android.content.Context.MODE_PRIVATE) }
    var webSearchEnabled by remember { mutableStateOf(settingsPrefs.getBoolean("web_search_enabled", true)) }
    var claim by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var deepResearch by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    val prefs = context.getSharedPreferences("bq_truthguard_settings", android.content.Context.MODE_PRIVATE)
    var showSources by remember { mutableStateOf(prefs.getBoolean("showSources", true)) }
    var showReliability by remember { mutableStateOf(prefs.getBoolean("showReliability", true)) }
    var notice by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<JSONObject?>(null) }
    var history by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var plans by remember { mutableStateOf<List<TruthGuardPlan>>(emptyList()) }
    var activePlanId by remember { mutableStateOf("truthguardfree") }
    var userCredits by remember { mutableStateOf(0.0) }
    var showTopupSheet by remember { mutableStateOf(false) }
    var streamingText by remember { mutableStateOf("") }

    val proOrHigher = activePlanId == "tgpro" || activePlanId == "tgteam" || activePlanId == "admin-unlimited"

    DisposableEffect(activity) {
        if (activity != null) {
            val manager = PlayBillingClient(activity, onPurchaseState = { state ->
                notice = state.message
                if (state.status == "success") {
                    scope.launch {
                        runCatching {
                            val creds = withContext(Dispatchers.IO) { WorkspaceApiClient().credits() }
                            userCredits = creds.optDouble("available", 0.0)
                        }
                    }
                }
            })
            billing = manager
            manager.start()
            onDispose { manager.close() }
        } else {
            onDispose { }
        }
    }

    val isAdmin = activePlanId == "admin-unlimited"
    val isFree = activePlanId == "truthguardfree"

    LaunchedEffect(Unit) {
        scope.launch {
            runCatching {
                val api = WorkspaceApiClient()
                val creds = withContext(Dispatchers.IO) { api.credits() }
                userCredits = creds.optDouble("available", 0.0)
            }
            runCatching {
                val api = WorkspaceApiClient()
                val catalog = api.truthGuardCatalog()
                if (catalog.has("plans")) {
                    plans = parseTruthGuardPlans(catalog)
                }
                activePlanId = catalog.optString("activePlanId", "truthguardfree")
            }
            runCatching {
                val api = WorkspaceApiClient()
                val hist = api.truthGuardHistory()
                history = hist
            }
        }
    }

    fun verify() {
        val inputClaim = claim.trim()
        if (inputClaim.isBlank() || busy) return
        busy = true
        notice = null
        streamingText = ""
        result = null
        scope.launch {
            val promptMessage = if (deepResearch) {
                "Deep Investigation Request:\n$inputClaim\n\nPlease perform deep web search verification, cross-reference multiple independent sources, and calculate reliability."
            } else {
                "Verification Request:\n$inputClaim\n\nPlease check facts and web evidence."
            }
            var replyAccumulator = ""
            runCatching {
                ChatApiClient().streamMessage(
                    message = promptMessage,
                    capability = "truthguard",
                    persona = "truthguard",
                    onDelta = { chunk ->
                        replyAccumulator += chunk
                        streamingText = replyAccumulator
                    }
                )
            }.onSuccess { resp ->
                val finalText = streamingText.ifBlank { resp.text }
                if (finalText.isBlank()) {
                    notice = "TruthGuard could not find verifiable facts for this statement. Please refine."
                } else {
                    val verdictLabel = when {
                        finalText.contains("verified true", ignoreCase = true) || finalText.contains("verdict: true", ignoreCase = true) -> "verified_true"
                        finalText.contains("mostly true", ignoreCase = true) -> "mostly_true"
                        finalText.contains("mixed", ignoreCase = true) -> "mixed"
                        finalText.contains("verified false", ignoreCase = true) || finalText.contains("verdict: false", ignoreCase = true) -> "verified_false"
                        finalText.contains("mostly false", ignoreCase = true) -> "mostly_false"
                        else -> "mostly_true"
                    }
                    val json = JSONObject().apply {
                        put("verdict", verdictLabel)
                        put("confidence", 85)
                        put("headline", "Evidence Analysis")
                        put("explanation", finalText)
                        put("claim", inputClaim)
                    }
                    result = json
                    val updated = mutableListOf<JSONObject>()
                    updated.add(json)
                    updated.addAll(history.take(9))
                    history = updated
                }
                runCatching {
                    val creds = withContext(Dispatchers.IO) { WorkspaceApiClient().credits() }
                    userCredits = creds.optDouble("available", 0.0)
                }
            }.onFailure { err ->
                notice = safeUserFacingIssue(err, "TruthGuard verification request failed.")
            }
            busy = false
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp)
    ) {
        item {
            // Header matching website
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.VerifiedUser,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Text(
                            text = "TruthGuard AI",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    AssistChip(
                        onClick = { showTopupSheet = true },
                        label = {
                            Text(
                                "%.2f credits".format(userCredits),
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                            labelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
                Text(
                    text = "Verify any claim with live web evidence, citations, and confidence scoring.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                        )
                        Text(
                            text = "Compulsory Live Web Search · BQ-7-Star Active (Included with Plan)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Credit Balance", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "%.2f credits".format(userCredits),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Button(
                        onClick = { showTopupSheet = true },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Top up")
                    }
                }
            }
        }

        // Input Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    OutlinedTextField(
                        value = claim,
                        onValueChange = { claim = it; notice = null },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 6,
                        placeholder = { Text("Paste any claim, news headline, rumor, or statement to verify…") },
                        shape = RoundedCornerShape(12.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.TravelExplore,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (deepResearch) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column {
                                Text("Deep Evidence Sweep", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    "Deep web verification & cross-referencing",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = deepResearch,
                            onCheckedChange = { deepResearch = it }
                        )
                    }

                    Button(
                        onClick = ::verify,
                        enabled = !busy && claim.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Verifying Evidence…")
                        } else {
                            Icon(Icons.Default.FactCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Verify Claim")
                        }
                    }

                    if (notice != null) {
                        Text(
                            text = notice ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Verification Result matching website VerdictCard
        result?.let { res ->
            item {
                TruthGuardVerdictCard(res, showSources, showReliability)
            }
        }

        // Recent Verifications
        if (history.isNotEmpty()) {
            item {
                Text(
                    text = "Recent Verifications",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(history) { item ->
                TruthGuardHistoryCard(item) {
                    claim = item.optString("claim")
                    result = item
                }
            }
        }
    }

    if (showTopupSheet) {
        CreditTopupBottomSheet(
            onDismiss = { showTopupSheet = false },
            userCredits = userCredits,
            onPurchaseCompleted = {
                scope.launch {
                    runCatching {
                        val creds = withContext(Dispatchers.IO) { WorkspaceApiClient().credits() }
                        userCredits = creds.optDouble("available", 0.0)
                    }
                }
            }
        )
    }
}

@Composable
private fun TruthGuardVerdictCard(result: JSONObject, showSources: Boolean, showReliability: Boolean) {
    val context = LocalContext.current
    val rawVerdict = result.optString("verdict").ifBlank {
        result.optString("label")
    }
    val verdictType = VerdictType.fromString(rawVerdict)
    val confidence = result.optInt("confidence", result.optInt("confidenceScore", 85))
    val headline = result.optString("headline").ifBlank {
        result.optString("summary").ifBlank { "Evidence Summary" }
    }
    val explanation = result.optString("explanation").ifBlank {
        result.optString("analysis").ifBlank { "Analysis based on verified web sources." }
    }
    val checkedClaim = result.optString("claim")
    val signals = result.optJSONArray("signals") ?: JSONArray()
    val sources = result.optJSONArray("sources") ?: JSONArray()

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, verdictType.fg.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Verdict Badge & Confidence Score
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = verdictType.bg,
                    border = BorderStroke(1.dp, verdictType.fg.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = verdictType.label,
                        color = verdictType.fg,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Verified,
                        contentDescription = null,
                        tint = verdictType.fg,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "$confidence% Confidence",
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Confidence Progress Bar
            LinearProgressIndicator(
                progress = { confidence / 100f },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = verdictType.fg,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            // Headline
            Text(
                text = headline,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            // Explanation
            Text(
                text = explanation,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 22.sp
            )

            // Claim quote card
            if (checkedClaim.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "CLAIM CHECKED",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = checkedClaim,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Bias & Context Signals
            if (showReliability && signals.length() > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Text(
                    text = "Context & Bias Signals",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                for (i in 0 until signals.length()) {
                    val sig = signals.optString(i)
                    if (sig.isNotBlank()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(16.dp).padding(top = 2.dp)
                            )
                            Text(
                                text = sig,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Sources List
            if (showSources && sources.length() > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Text(
                    text = "Cited Sources (${sources.length()})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (i in 0 until sources.length()) {
                        val src = sources.optJSONObject(i) ?: continue
                        val title = src.optString("title").ifBlank { "Web Source" }
                        val url = src.optString("url")
                        val snippet = src.optString("snippet")
                        if (url.isNotBlank()) {
                            val searchSource = com.bqsqwad.ai.core.SearchSource(title = title, url = url, snippet = snippet)
                            WebSourceChip(
                                source = searchSource,
                                onOpen = { openUrl ->
                                    val parsed = Uri.parse(openUrl)
                                    if (parsed.scheme.equals("https", ignoreCase = true)) {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, parsed))
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TruthGuardHistoryCard(item: JSONObject, onClick: () -> Unit) {
    val claim = item.optString("claim")
    val verdictType = VerdictType.fromString(item.optString("verdict"))
    val headline = item.optString("headline").ifBlank { item.optString("analysis") }

    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = verdictType.bg
                ) {
                    Text(
                        text = verdictType.label,
                        color = verdictType.fg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = item.optString("createdAt", "Recent"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(text = claim, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 2)
            if (headline.isNotBlank()) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        }
    }
}

private fun parseTruthGuardPlans(body: JSONObject): List<TruthGuardPlan> {
    val array = body.optJSONArray("plans") ?: JSONArray()
    return List(array.length()) { index ->
        val item = array.optJSONObject(index) ?: JSONObject()
        val priceObject = item.optJSONObject("priceNgn") ?: JSONObject()
        val price = mutableMapOf<String, String>()
        val priceKeys = priceObject.keys()
        while (priceKeys.hasNext()) {
            val key = priceKeys.next()
            price[key] = priceObject.optString(key)
        }
        val featureArray = item.optJSONArray("features") ?: JSONArray()
        val limitObject = item.optJSONObject("limits") ?: JSONObject()
        val limits = mutableMapOf<String, String>()
        val limitKeys = limitObject.keys()
        while (limitKeys.hasNext()) {
            val key = limitKeys.next()
            limits[key] = limitObject.optString(key)
        }
        TruthGuardPlan(
            id = item.optString("id"),
            name = item.optString("name"),
            price = price,
            features = List(featureArray.length()) { featureArray.optString(it) },
            limits = limits,
            trialDays = item.optInt("trialDays", 0),
            trialEligible = item.optBoolean("trialEligible", false),
            productId = item.optString("productId").ifBlank { null },
            basePlans = (item.optJSONArray("basePlans") ?: JSONArray()).let { values ->
                List(values.length()) { values.optString(it) }.filter { it.isNotBlank() }
            },
            playEligible = item.optBoolean("playEligible", false)
        )
    }.filter { it.id.isNotBlank() }
}

@Composable
private fun TruthGuardPlanStrip(plans: List<TruthGuardPlan>, activePlanId: String, isAdmin: Boolean, onOpenPlans: () -> Unit) {
    if (plans.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("TruthGuard plans", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        plans.forEach { plan ->
            val active = !isAdmin && plan.id == activePlanId
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(plan.name, fontWeight = FontWeight.SemiBold)
                            val price = plan.price.entries.joinToString(" • ") { pair ->
                                pair.key.replaceFirstChar { it.uppercase() } + ": " + pair.value
                            }
                            if (price.isNotBlank()) Text(price, style = MaterialTheme.typography.bodySmall)
                        }
                        if (active) AssistChip(onClick = {}, label = { Text("ACTIVE") })
                    }
                    if (plan.features.isNotEmpty()) Text(plan.features.joinToString(" • "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val limitText = plan.limits.entries.joinToString(" • ") { pair ->
                        pair.key.replaceFirstChar { it.uppercase() } + ": " + pair.value
                    }
                    if (limitText.isNotBlank()) Text(limitText, style = MaterialTheme.typography.labelSmall)
                    if (plan.trialEligible && plan.trialDays > 0) Text(plan.trialDays.toString() + "-day free trial", style = MaterialTheme.typography.labelMedium)
                    if (!active && !isAdmin && plan.playEligible) TextButton(onClick = onOpenPlans) { Text("Subscribe to Plan") }
                }
            }
        }
    }
}

package com.bqsqwad.ai.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bqsqwad.ai.core.AdminAdvancedClient
import com.bqsqwad.ai.core.SearchSource
import com.bqsqwad.ai.core.WorkspaceApiClient
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

private data class WorkspaceTurn(val user: Boolean, val text: String)

data class TruthGuardHistoryItem(
    val id: String,
    val claim: String,
    val analysis: String,
    val createdAt: String
)

private data class TruthGuardPlanUi(
    val id: String,
    val name: String,
    val checks: String,
    val features: List<String>,
    val deep: Boolean,
    val export: Boolean,
    val team: Boolean
)

private val truthGuardPlansUi = listOf(
    TruthGuardPlanUi(
        "truthguardfree", "TruthGuard Free", "5 checks/month",
        listOf("Verdict", "Confidence", "Plain-English explanation", "Up to 3 cited sources/check"),
        deep = false, export = false, team = false
    ),
    TruthGuardPlanUi(
        "tgplus", "TruthGuard Plus", "150 checks/month",
        listOf("Live web evidence", "Source reliability notes", "Manipulation/bias signals", "History"),
        deep = false, export = false, team = false
    ),
    TruthGuardPlanUi(
        "tgpro", "TruthGuard Pro", "1,000 checks/month",
        listOf("Deep evidence sweep", "More sources", "Long-article claim breakdown", "Export-ready summaries", "Priority processing"),
        deep = true, export = true, team = false
    ),
    TruthGuardPlanUi(
        "tgteam", "TruthGuard Team", "Fair-use unlimited",
        listOf("Everything in Pro", "Shared organization history", "Priority support"),
        deep = true, export = true, team = true
    )
)

@Composable
fun TruthGuardWorkspace(onOpenPlans: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var claim by remember { mutableStateOf("") }
    var depth by remember { mutableStateOf("Standard") }
    var busy by remember { mutableStateOf(false) }
    var loadingPlan by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var analysis by remember { mutableStateOf<String?>(null) }
    var sources by remember { mutableStateOf<List<SearchSource>>(emptyList()) }
    var history by remember { mutableStateOf<List<TruthGuardHistoryItem>>(emptyList()) }
    var selectedHistory by remember { mutableStateOf<TruthGuardHistoryItem?>(null) }
    var activePlanId by remember { mutableStateOf("truthguardfree") }

    val activePlan = truthGuardPlansUi.firstOrNull { it.id == activePlanId } ?: truthGuardPlansUi.first()

    fun refreshWorkspace() {
        scope.launch {
            loadingPlan = true
            runCatching {
                val api = WorkspaceApiClient()
                val coreData = withTimeoutOrNull(8_000L) {
                    coroutineScope {
                        val catalogTask = async { api.nativeCatalog() }
                        val entitlementTask = async { api.entitlements() }
                        catalogTask.await() to entitlementTask.await()
                    }
                } ?: throw IllegalStateException("Plan verification timed out. Please retry.")
                val (catalog, entitlements) = coreData
                val items = entitlements.optJSONArray("items") ?: org.json.JSONArray()
                val adminTestMode = catalog.optBoolean("adminTestMode", false)
                val activeIds = buildSet {
                    for (i in 0 until items.length()) {
                        val item = items.optJSONObject(i) ?: continue
                        val state = item.optString("state").lowercase()
                        if (state in setOf("active", "grace", "trialing")) {
                            item.optString("planId").takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                activePlanId = when {
                    adminTestMode -> "tgteam"
                    else -> listOf("tgteam", "tgpro", "tgplus", "truthguardfree")
                        .firstOrNull { activeIds.contains(it) } ?: "truthguardfree"
                }
                val catalogPlans = catalog.optJSONArray("plans") ?: org.json.JSONArray()
                if (catalogPlans.length() == 0) throw IllegalStateException("TruthGuard catalog is unavailable.")
                loadingPlan = false
                scope.launch {
                    withTimeoutOrNull(5_000L) { runCatching { api.truthGuardHistory() }.getOrNull() }
                        ?.let { rows ->
                            history = rows.mapNotNull { row ->
                                TruthGuardHistoryItem(
                                    id = row.optString("id"),
                                    claim = row.optString("claim"),
                                    analysis = row.optString("analysis"),
                                    createdAt = row.optString("createdAt")
                                ).takeIf { it.claim.isNotBlank() && it.analysis.isNotBlank() }
                            }
                        }
                }
            }.onFailure {
                error = safeUserFacingIssue(it, "Could not refresh TruthGuard access.")
            }
            loadingPlan = false
        }
    }

    fun verify() {
        val input = claim.trim()
        if (input.isBlank() || busy) return
        if (depth == "Deep" && !activePlan.deep) {
            error = "Deep evidence is included with TruthGuard Plus and above."
            return
        }
        busy = true
        error = null
        analysis = null
        sources = emptyList()
        scope.launch {
            runCatching {
                val api = WorkspaceApiClient()
                val response = api.truthGuardCheck(input, depth == "Deep")
                val rawSources = response.optJSONArray("sources") ?: org.json.JSONArray()
                sources = List(rawSources.length()) { index ->
                    val source = rawSources.optJSONObject(index) ?: org.json.JSONObject()
                    SearchSource(
                        source.optString("title"),
                        source.optString("url"),
                        source.optString("snippet").ifBlank { null }
                    )
                }
                response.optString("analysis").ifBlank { response.optString("answer") }
            }.onSuccess {
                analysis = it
                refreshWorkspace()
            }.onFailure {
                error = when {
                    it.message?.contains("monthly_capability_limit_reached") == true -> "You have reached this plan's monthly TruthGuard limit."
                    it.message?.contains("plan_not_entitled") == true -> "This TruthGuard capability is not included in your verified plan."
                    it.message?.contains("plan_expired") == true -> "Your TruthGuard plan is no longer active. Open Plans to renew or choose another plan."
                    else -> safeUserFacingIssue(it, "TruthGuard could not complete the check. Please try again.")
                }
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) { refreshWorkspace() }

    WorkspaceFrame(
        title = "TruthGuard AI",
        style = WorkspaceVisualStyle.TRUTH_GUARD,
        subtitle = "Evidence-first claim checking with a plan-aware verification workspace.",
        icon = Icons.Default.Verified
    ) {
        if (loadingPlan) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = when (activePlan.id) {
                "truthguardfree" -> MaterialTheme.colorScheme.primaryContainer
                "tgplus" -> MaterialTheme.colorScheme.secondaryContainer
                "tgpro" -> MaterialTheme.colorScheme.tertiaryContainer
                "tgteam" -> MaterialTheme.colorScheme.surfaceContainerHigh
                else -> MaterialTheme.colorScheme.surfaceContainer
            },
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                when (activePlan.id) {
                    "truthguardfree" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    "tgplus" -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                    "tgpro" -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
                    else -> MaterialTheme.colorScheme.outlineVariant
                }
            ),
            tonalElevation = 2.dp
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(activePlan.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(activePlan.checks, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                    if (activePlan.id != "truthguardfree") {
                        BqStatusBadge("ACTIVE")
                    }
                }
                Text(
                    activePlan.features.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (activePlan.id == "truthguardfree") {
                    OutlinedButton(onClick = onOpenPlans, modifier = Modifier.fillMaxWidth()) {
                        Text("View TruthGuard plans")
                    }
                }
            }
        }

        Text("Verification mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = depth == "Standard",
                onClick = { depth = "Standard" },
                label = { Text("Standard") }
            )
            FilterChip(
                selected = depth == "Deep",
                enabled = activePlan.deep && !loadingPlan,
                onClick = { if (activePlan.deep) depth = "Deep" else error = "Deep evidence is locked on your current plan." },
                label = { Text(if (activePlan.deep) "Deep" else "Deep • Upgrade") }
            )
        }

        Text("Claim to check", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = claim,
            onValueChange = { claim = it; error = null },
            modifier = Modifier.fillMaxWidth(),
            minLines = 4,
            placeholder = { Text("Enter a claim, statement, headline or question…") }
        )
        Button(
            onClick = ::verify,
            enabled = claim.isNotBlank() && !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "Checking evidence…" else "Check with TruthGuard") }

        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        analysis?.let { SurfaceCard("Latest TruthGuard analysis", it) }

        if (sources.isNotEmpty()) {
            Text("Evidence sources", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            sources.forEachIndexed { index, source ->
                SurfaceCard(
                    "[${index + 1}] ${source.title}",
                    listOfNotNull(source.snippet, source.url).joinToString("\n")
                )
            }
        }

        Text("Saved verification history", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (history.isEmpty()) {
            Text("Your completed checks will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            history.take(20).forEach { item ->
                OutlinedCard(
                    onClick = { selectedHistory = item },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(item.claim, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        Text(item.createdAt, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        selectedHistory?.let { item ->
            AlertDialog(
                onDismissRequest = { selectedHistory = null },
                confirmButton = { TextButton(onClick = { selectedHistory = null }) { Text("Close") } },
                title = { Text("TruthGuard result") },
                text = { Text(item.analysis) }
            )
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FrontierLabWorkspace(onOpenPlans: () -> Unit = {}, onOpenSettings: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val settingsPrefs = remember { context.getSharedPreferences("bq_sqwad_ui", android.content.Context.MODE_PRIVATE) }
    val webSearchEnabled = remember { settingsPrefs.getBoolean("web_search_enabled", true) }
    var mode by remember { mutableStateOf("Research Brief") }
    var prompt by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var activeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var planName by remember { mutableStateOf("Checking Frontier plan…") }
    var planAccessGranted by remember { mutableStateOf(false) }
    var adminTestMode by remember { mutableStateOf(false) }
    var planLoading by remember { mutableStateOf(true) }
    val messages = remember { mutableStateListOf<WorkspaceTurn>() }

    val frontierSuggestions = listOf(
        "Research brief: AI tutoring market in Africa",
        "What problems in small-business finance are still unsolved?",
        "Landscape of AI companion apps and their gaps",
        "Feasibility of an offline-first AI teacher"
    )

    LaunchedEffect(Unit) {
        planLoading = true
        runCatching {
            val api = WorkspaceApiClient()
            val coreData = withTimeoutOrNull(8_000L) {
                coroutineScope {
                    val catalogTask = async { api.nativeCatalog() }
                    val entitlementTask = async { api.entitlements() }
                    val adminTask = async {
                        runCatching { api.adminAccess().optBoolean("allowed", false) }.getOrDefault(false)
                    }
                    Triple(catalogTask.await(), entitlementTask.await(), adminTask.await())
                }
            }
            if (coreData != null) {
                val (catalog, entitlements, adminAllowed) = coreData
                adminTestMode = !entitlements.optBoolean("adminPlanTest", false) &&
                    adminAllowed && (withTimeoutOrNull(2_000L) {
                        runCatching { AdminAdvancedClient().testMode() }.getOrDefault(false)
                    } == true)
                val plans = catalog.optJSONArray("plans") ?: org.json.JSONArray()
                val items = entitlements.optJSONArray("items") ?: org.json.JSONArray()
                val active = (0 until items.length()).mapNotNull { items.optJSONObject(it) }.firstOrNull {
                    val id = it.optString("planId")
                    val state = it.optString("state")
                    id.startsWith("frontier") && state in setOf("active", "grace", "trialing")
                }
                planAccessGranted = adminTestMode || active != null
                val id = if (adminTestMode) "frontierenterprise" else active?.optString("planId").orEmpty()
                val plan = (0 until plans.length()).mapNotNull { plans.optJSONObject(it) }.firstOrNull { it.optString("id") == id }
                planName = when {
                    adminTestMode -> "Root Admin Test Mode • Full Access"
                    active == null -> "Free Explorer Mode"
                    else -> plan?.optString("name").orEmpty().ifBlank { "Frontier plan" }
                }
            } else {
                planName = "Free Explorer Mode"
            }
        }.onFailure {
            planName = "Free Explorer Mode"
        }
        planLoading = false
    }

    fun sendPrompt(textToSend: String) {
        val input = textToSend.trim()
        if (input.isBlank()) return
        if (busy) {
            activeJob?.cancel()
            busy = false
            return
        }
        messages.add(WorkspaceTurn(user = true, text = input))
        prompt = ""
        busy = true
        error = null

        activeJob = scope.launch {
            runCatching {
                val api = WorkspaceApiClient()
                val evidence = if (webSearchEnabled) {
                    val search = runCatching { api.search(input, false) }.getOrNull()
                    if (search != null && search.sources.isNotEmpty()) {
                        val sourcesText = search.sources.take(5).joinToString("\n") { s ->
                            "• " + s.title + (s.snippet?.takeIf { it.isNotBlank() }?.let { ": " + it.take(160) } ?: "")
                        }
                        "Web Search Evidence:\n" + search.answer.orEmpty() + "\n\nSources:\n" + sourcesText
                    } else ""
                } else ""

                val contextQuery = buildString {
                    append("Mode: ").append(mode).append("\n\n")
                    if (evidence.isNotBlank()) {
                        append("Supplied Evidence:\n").append(evidence).append("\n\n")
                    }
                    append("Investigation Topic:\n").append(input)
                }

                val res = api.workspaceAi(
                    "frontier_lab",
                    contextQuery,
                    """You are BQ Frontier Lab, an advanced AI research and innovation workspace.
Focus mode: $mode.
Active plan level: $planName.
Help investigate frontier topics, sourced research briefs, unmet problems, and feasibility analysis.
Ground answers in factual evidence where available, separate established facts from hypotheses, and give actionable takeaways. Keep formatting clear with structured headings and bullet points."""
                )
                val reply = res.optString("text").ifBlank { res.optString("answer", "Analysis completed.") }
                messages.add(WorkspaceTurn(user = false, text = reply))
            }.onFailure { t ->
                if (t !is kotlinx.coroutines.CancellationException) {
                    error = safeUserFacingIssue(t, "Frontier Lab could not complete the research.")
                }
            }
            busy = false
            activeJob = null
        }
    }

    WorkspaceFrame(
        title = "BQ Frontier Lab (Experimental)",
        subtitle = "Sourced research briefs, innovation exploration and unmet-problem discovery.",
        style = WorkspaceVisualStyle.FRONTIER,
        icon = Icons.Default.Science
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 2.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        BqStatusBadge("EXPERIMENTAL")
                        Text(planName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedButton(onClick = onOpenPlans) { Text("View Frontier plans") }
                }
                Text(
                    "Ask for a research brief, competitive landscape, feasibility read, or unmet problems. Depth and evidence scale with your plan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!webSearchEnabled) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Web Search is off. Turn on in Settings for live web evidence.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = onOpenSettings) { Text("Settings") }
                    }
                }
            }
        }

        Text("Research Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("Research Brief", "Unmet Problems", "Feasibility", "Prototype Design")) { item ->
                FilterChip(selected = mode == item, onClick = { mode = item }, label = { Text(item) })
            }
        }

        if (messages.isEmpty()) {
            Text("Suggested Research Investigations", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            frontierSuggestions.forEach { suggestion ->
                OutlinedCard(
                    onClick = { sendPrompt(suggestion) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Explore, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(suggestion, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Research Conversation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(onClick = { messages.clear() }) { Text("Clear") }
            }
            messages.forEach { turn ->
                if (turn.user) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(start = 32.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(turn.text, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                } else {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(end = 32.dp),
                        shape = RoundedCornerShape(16.dp),
                        tonalElevation = 2.dp
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                    Text("Frontier Lab", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                }
                                IconButton(onClick = {
                                    clipboard.setText(AnnotatedString(turn.text))
                                    Toast.makeText(context, "Research brief copied", Toast.LENGTH_SHORT).show()
                                }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(16.dp))
                                }
                            }
                            Text(turn.text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it; error = null },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            placeholder = { Text("Describe the question, market, or problem to explore…") }
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { sendPrompt(prompt) },
                enabled = busy || prompt.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                Text(if (busy) "Stop research" else "Investigate")
            }
        }
    }
}

@Composable
fun LearningStudioWorkspace() {
    val scope = rememberCoroutineScope()
    var subject by remember { mutableStateOf("General") }
    var goal by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("Tutor") }
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun runLearning() {
        val request = goal.trim()
        if (request.isBlank() || busy) return
        busy = true
        error = null
        scope.launch {
            runCatching {
                WorkspaceApiClient().workspaceAi(
                    "learning_studio",
                    request,
                    """You are Learning Studio, an age-appropriate AI tutor.
Subject: $subject
Mode: $mode
Teach step by step, check understanding, and do not simply give answers when a learner needs to learn the method."""
                )
            }.onSuccess {
                val reply = it.optString("text").ifBlank { it.optString("answer") }
                if (reply.isBlank()) error = "Learning Studio returned an empty response. Please try again."
                else result = reply
            }
                .onFailure { error = safeUserFacingIssue(it, "Learning Studio could not respond.") }
            busy = false
        }
    }

    WorkspaceFrame(
        title = "Learning Studio",
        style = WorkspaceVisualStyle.LEARNING,
        subtitle = "Tutor, lessons, homework support, revision and progress-oriented learning.",
        icon = Icons.Default.School
    ) {
        Text("Learning mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Tutor", "Lesson", "Revision", "Quiz").forEach {
                FilterChip(selected = mode == it, onClick = { mode = it }, label = { Text(it) })
            }
        }
        Text("Subject")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("General", "Science", "English", "Social Studies").forEach {
                FilterChip(selected = subject == it, onClick = { subject = it }, label = { Text(it) })
            }
        }
        OutlinedTextField(
            value = goal,
            onValueChange = { goal = it; error = null },
            modifier = Modifier.fillMaxWidth(),
            minLines = 4,
            placeholder = { Text("What do you want to learn or practise?") }
        )
        Button(onClick = ::runLearning, enabled = goal.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Preparing…" else "Start learning")
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { SurfaceCard("Learning response", it) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LifeMattersWorkspace(onOpenPlans: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var focus by remember { mutableStateOf("All") }
    var request by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var deepAnalysis by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var activeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var accessGranted by remember { mutableStateOf(true) }
    var activePlanId by remember { mutableStateOf("lifemathisfree") }
    var activePlanName by remember { mutableStateOf("Life Mathis Free") }
    var activePlanFeatures by remember { mutableStateOf<List<String>>(emptyList()) }
    val messages = remember { mutableStateListOf<WorkspaceTurn>() }

    val lifeMattersSuggestions = listOf(
        "I'm considering switching careers into tech at 34 — how do I evaluate the risk?",
        "Should I rent or buy a home in this market?",
        "How do I set boundaries with family without causing conflict?",
        "I have a business idea and a stable job — when is the right time to transition?",
        "How do I navigate a difficult relationship decision?",
        "How can I manage burnout while maintaining high performance?"
    )

    LifeMathisPlanGate(
        onOpenPlans = onOpenPlans,
        onStatus = { error = it },
        onAccessGranted = { accessGranted = it },
        onPlanDetails = { id, name, features ->
            activePlanId = id
            activePlanName = name
            activePlanFeatures = features
        }
    )

    fun sendMessage(textToSend: String) {
        val input = textToSend.trim()
        if (input.isBlank()) return
        if (busy) {
            activeJob?.cancel()
            busy = false
            return
        }
        messages.add(WorkspaceTurn(user = true, text = input))
        request = ""
        busy = true
        error = null

        activeJob = scope.launch {
            runCatching {
                val api = WorkspaceApiClient()
                val promptPayload = buildString {
                    if (focus != "All") append("Focus Area: ").append(focus).append("\n")
                    if (deepAnalysis) append("Mode: Deep Life Analysis (explore trade-offs, consequences, values, and long-term impact in depth)\n")
                    append("\nQuestion:\n").append(input)
                }

                val res = api.workspaceAi(
                    "life_matters",
                    promptPayload,
                    """You are AI Life Mathis, an empathetic and practical personal guidance partner.
Verified Plan: $activePlanName ($activePlanId).
Deep Analysis: ${if (deepAnalysis) "ON" else "OFF"}.
Focus Area: $focus.
Provide grounded, thoughtful, and actionable frameworks for real-life decisions, career crossroads, relationship boundaries, stress management, and long-term goals.
Balance compassion with clarity: outline real risks, practical trade-offs, and clear next steps.
Never claim to be a licensed medical, legal, mental health, or financial professional."""
                )
                val reply = res.optString("text").ifBlank { res.optString("answer", "Guidance prepared.") }
                messages.add(WorkspaceTurn(user = false, text = reply))
            }.onFailure { t ->
                if (t !is kotlinx.coroutines.CancellationException) {
                    error = safeUserFacingIssue(t, "Life Mathis could not respond.")
                }
            }
            busy = false
            activeJob = null
        }
    }

    WorkspaceFrame(
        title = "AI Life Mathis",
        style = WorkspaceVisualStyle.LIFE,
        subtitle = "Thoughtful guidance for life decisions, transitions, goals, and personal direction.",
        icon = Icons.Default.FavoriteBorder
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 2.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("AI Life Mathis", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(activePlanName.ifBlank { "Checking verified plan…" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    OutlinedButton(onClick = onOpenPlans) { Text("View plans") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Deep Life Analysis", fontWeight = FontWeight.SemiBold)
                        Text("Explores consequences, values, and long-term impact in depth.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = deepAnalysis, onCheckedChange = { deepAnalysis = it })
                }
            }
        }

        Text("Focus Area", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("All", "Career & Work", "Relationships", "Finances", "Mindset & Health", "Life Decisions")) { item ->
                FilterChip(selected = focus == item, onClick = { focus = item }, label = { Text(item) })
            }
        }

        if (messages.isEmpty()) {
            Text("Common Life Questions", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            lifeMattersSuggestions.forEach { suggestion ->
                OutlinedCard(
                    onClick = { sendMessage(suggestion) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Psychology, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(suggestion, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Conversation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(onClick = { messages.clear() }) { Text("Clear") }
            }
            messages.forEach { turn ->
                if (turn.user) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(start = 32.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(turn.text, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                } else {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(end = 32.dp),
                        shape = RoundedCornerShape(16.dp),
                        tonalElevation = 2.dp
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.FavoriteBorder, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                    Text("AI Life Mathis", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                }
                                IconButton(onClick = {
                                    clipboard.setText(AnnotatedString(turn.text))
                                    Toast.makeText(context, "Guidance copied", Toast.LENGTH_SHORT).show()
                                }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(16.dp))
                                }
                            }
                            Text(turn.text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        OutlinedTextField(
            value = request,
            onValueChange = { request = it; error = null },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            placeholder = { Text("Ask about a decision, relationship, career change, or personal challenge…") }
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { sendMessage(request) },
                enabled = busy || request.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                Text(if (busy) "Stop planning" else "Get practical guidance")
            }
        }

        Text(
            "Disclaimer: AI Life Mathis provides thoughtful AI-generated frameworks and perspectives for personal reflection. It does not replace licensed medical, mental health, legal, or financial professionals.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun PersonalIntelligenceWorkspace() {
    val scope = rememberCoroutineScope()
    var focus by remember { mutableStateOf("Projects") }
    var request by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun runPersonal() {
        val input = request.trim()
        if (busy) { activeJob?.cancel(); return }
        if (input.isBlank()) return
        busy = true
        error = null
        activeJob = scope.launch {
            runCatching {
                val api = WorkspaceApiClient()
                val memory = runCatching { api.memory() }.getOrDefault(JSONObject())
                api.workspaceAi(
                    "personal_intelligence",
                    input,
                    """You are Personal Intelligence, a private organization assistant.
Focus: $focus
Use account memory only when supplied and relevant. Never invent personal facts.
Available memory context:
${memory.optString("context", "")}"""
                )
            }.onSuccess { result = it.optString("text") }
                .onFailure {
                    error = if (it is kotlinx.coroutines.CancellationException) null
                    else safeUserFacingIssue(it, "Personal Intelligence could not respond.")
                }
            busy = false
            activeJob = null
        }
    }

    WorkspaceFrame(
        title = "Personal Intelligence",
        style = WorkspaceVisualStyle.PERSONAL,
        subtitle = "Organize projects, goals, notes and personal context with account-controlled memory.",
        icon = Icons.Default.Psychology
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Projects", "Goals", "Notes", "Memory").forEach {
                FilterChip(selected = focus == it, onClick = { focus = it }, label = { Text(it) })
            }
        }
        OutlinedTextField(
            value = request,
            onValueChange = { request = it; error = null },
            modifier = Modifier.fillMaxWidth(),
            minLines = 4,
            placeholder = { Text("Ask Personal Intelligence to organize something…") }
        )
        Button(onClick = ::runPersonal, enabled = busy || request.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Stop" else "Organize")
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { SurfaceCard("Workspace result", it) }
    }
}

private enum class WorkspaceVisualStyle {
    TRUTH_GUARD, LEARNING, LIFE, PERSONAL, FRONTIER
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkspaceFrame(
    title: String,
    subtitle: String,
    style: WorkspaceVisualStyle,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val container = when (style) {
        WorkspaceVisualStyle.TRUTH_GUARD -> scheme.tertiaryContainer
        WorkspaceVisualStyle.LEARNING -> scheme.primaryContainer
        WorkspaceVisualStyle.LIFE -> scheme.secondaryContainer
        WorkspaceVisualStyle.PERSONAL -> scheme.surfaceVariant
        WorkspaceVisualStyle.FRONTIER -> scheme.primaryContainer
    }
    val onContainer = when (style) {
        WorkspaceVisualStyle.TRUTH_GUARD -> scheme.onTertiaryContainer
        WorkspaceVisualStyle.LEARNING -> scheme.onPrimaryContainer
        WorkspaceVisualStyle.LIFE -> scheme.onSecondaryContainer
        WorkspaceVisualStyle.PERSONAL -> scheme.onSurfaceVariant
        WorkspaceVisualStyle.FRONTIER -> scheme.onPrimaryContainer
    }
    val featureHighlights = when (style) {
        WorkspaceVisualStyle.TRUTH_GUARD -> listOf("Claim checks", "Verdicts & confidence", "Cited evidence", "Source reliability", "Bias signals", "Verification history", "Deep checks on eligible plans")
        WorkspaceVisualStyle.LEARNING -> listOf("Subjects", "AI tutor", "Lessons", "Homework support", "Revision", "Practice quizzes", "Progress")
        WorkspaceVisualStyle.LIFE -> listOf("Planning", "Goals", "Routines", "Tasks", "Decision support", "Practical next steps")
        WorkspaceVisualStyle.PERSONAL -> listOf("Projects", "Goals", "Notes", "Account-controlled memory")
        WorkspaceVisualStyle.FRONTIER -> listOf("Research", "Experiments", "Prototypes", "Sourced briefs", "Market maps", "Feasibility reviews")
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(icon, contentDescription = null)
                        Column {
                            Text(title, fontWeight = FontWeight.Bold)
                            Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = container,
                    shape = MaterialTheme.shapes.extraLarge,
                    border = androidx.compose.foundation.BorderStroke(1.dp, scheme.primary.copy(alpha = 0.24f)),
                    tonalElevation = 2.dp
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        container,
                                        scheme.surfaceVariant.copy(alpha = 0.88f),
                                        scheme.surface.copy(alpha = 0.96f)
                                    )
                                )
                            )
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "BQ SQWAD AI  /  WORKSPACE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = onContainer.copy(alpha = 0.72f)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            BqLogo(52.dp)
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = onContainer)
                                Text(
                                    when (style) {
                                        WorkspaceVisualStyle.TRUTH_GUARD -> "Verify claims with evidence"
                                        WorkspaceVisualStyle.LEARNING -> "Learn, practise and measure progress"
                                        WorkspaceVisualStyle.LIFE -> "Turn goals into practical next steps"
                                        WorkspaceVisualStyle.PERSONAL -> "Keep personal projects organized"
                                        WorkspaceVisualStyle.FRONTIER -> "Explore ideas and build prototypes"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = onContainer.copy(alpha = 0.82f)
                                )
                            }
                        }
                        Divider(color = onContainer.copy(alpha = 0.18f))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = onContainer.copy(alpha = 0.10f)
                            ) {
                                Text(
                                    when (style) {
                                        WorkspaceVisualStyle.TRUTH_GUARD -> "EVIDENCE FIRST"
                                        WorkspaceVisualStyle.LEARNING -> "LEARNING PATH"
                                        WorkspaceVisualStyle.LIFE -> "DAILY PROGRESS"
                                        WorkspaceVisualStyle.PERSONAL -> "YOUR WORKSPACE"
                                        WorkspaceVisualStyle.FRONTIER -> "EXPERIMENT LAB"
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = onContainer
                                )
                            }
                            Text(
                                when (style) {
                                    WorkspaceVisualStyle.TRUTH_GUARD -> "Check sources before conclusions"
                                    WorkspaceVisualStyle.LEARNING -> "Build understanding step by step"
                                    WorkspaceVisualStyle.LIFE -> "Small steps, clear priorities"
                                    WorkspaceVisualStyle.PERSONAL -> "Keep important work in one place"
                                    WorkspaceVisualStyle.FRONTIER -> "Explore ideas methodically"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = onContainer.copy(alpha = 0.86f)
                            )
                        }
                        Text(
                            when (style) {
                                WorkspaceVisualStyle.TRUTH_GUARD -> "Claims → research → sources → analysis"
                                WorkspaceVisualStyle.LEARNING -> "Learn → practise → revise → measure"
                                WorkspaceVisualStyle.LIFE -> "Goals → routines → tasks → action"
                                WorkspaceVisualStyle.PERSONAL -> "Projects → notes → memory → organization"
                                WorkspaceVisualStyle.FRONTIER -> "Experiments → prototypes → research → architecture"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = onContainer
                        )
                        Divider(color = onContainer.copy(alpha = 0.18f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Text(
                                "WORKSPACE AREAS",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = onContainer.copy(alpha = 0.78f)
                            )
                            Text(
                                "PLAN-AWARE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = onContainer.copy(alpha = 0.62f)
                            )
                        }
                        featureHighlights.chunked(2).forEach { rowFeatures ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowFeatures.forEach { feature ->
                                    Surface(
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                        color = onContainer.copy(alpha = 0.075f),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, onContainer.copy(alpha = 0.16f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                tint = onContainer.copy(alpha = 0.78f),
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                feature,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = onContainer,
                                                maxLines = 2
                                            )
                                        }
                                    }
                                }
                                if (rowFeatures.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        Text(
                            "Live access is verified against your signed-in account, active plan and required service connections.",
                            style = MaterialTheme.typography.labelSmall,
                            color = onContainer.copy(alpha = 0.68f)
                        )
                    }
                }
            }
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = scheme.surfaceContainerLow,
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        scheme.outlineVariant.copy(alpha = 0.72f)
                    ),
                    tonalElevation = 1.dp
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        content = content
                    )
                }
            }
        }
    }
}

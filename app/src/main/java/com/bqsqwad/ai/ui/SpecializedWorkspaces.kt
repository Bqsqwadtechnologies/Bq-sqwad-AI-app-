package com.bqsqwad.ai.ui

import android.widget.Toast
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.unit.sp
import com.bqsqwad.ai.core.AdminAdvancedClient
import com.bqsqwad.ai.core.SearchSource
import com.bqsqwad.ai.core.ChatApiClient
import com.bqsqwad.ai.core.WorkspaceApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

private fun chargeFormat(amount: Double): String = "%.1f".format(amount)

private data class WorkspaceTurn(val user: Boolean, val text: String)

data class TruthGuardHistoryItem(
    val id: String,
    val claim: String,
    val analysis: String,
    val createdAt: String
)

@Composable
fun TruthGuardWorkspace(onOpenPlans: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var claim by remember { mutableStateOf("") }
    var depth by remember { mutableStateOf("Standard") }
    var busy by remember { mutableStateOf(false) }
    var userCredits by remember { mutableStateOf(0.0) }
    var showTopupSheet by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var analysis by remember { mutableStateOf<String?>(null) }
    var sources by remember { mutableStateOf<List<SearchSource>>(emptyList()) }
    var history by remember { mutableStateOf<List<TruthGuardHistoryItem>>(emptyList()) }
    var selectedHistory by remember { mutableStateOf<TruthGuardHistoryItem?>(null) }

    fun refreshWorkspace() {
        scope.launch {
            runCatching {
                val api = WorkspaceApiClient()
                val creds = withContext(Dispatchers.IO) { api.credits() }
                userCredits = creds.optDouble("available", 0.0)
            }
            runCatching {
                val api = WorkspaceApiClient()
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
        }
    }

    fun checkTruth() {
        val inputClaim = claim.trim()
        if (inputClaim.isBlank() || busy) return
        busy = true
        error = null
        analysis = ""
        sources = emptyList()
        scope.launch {
            runCatching {
                var replyAccumulator = ""
                val promptMessage = if (depth == "Deep") {
                    "Deep Investigation Request:\n$inputClaim\n\nPlease perform deep web search verification, cross-reference multiple independent sources, and calculate reliability."
                } else {
                    "Verification Request:\n$inputClaim\n\nPlease check facts and web evidence."
                }
                ChatApiClient().streamMessage(
                    message = promptMessage,
                    capability = "truthguard",
                    persona = "truthguard",
                    onDelta = { chunk ->
                        replyAccumulator += chunk
                        analysis = replyAccumulator
                    }
                )
            }.onSuccess { resp ->
                val finalAnalysis = analysis?.ifBlank { resp.text } ?: resp.text
                if (finalAnalysis.isBlank()) {
                    error = "TruthGuard could not find verifiable facts for this statement. Please refine."
                } else {
                    analysis = finalAnalysis
                    val newItem = TruthGuardHistoryItem(
                        id = System.currentTimeMillis().toString(),
                        claim = inputClaim,
                        analysis = finalAnalysis,
                        createdAt = "Just now"
                    )
                    history = listOf(newItem) + history
                }
                refreshWorkspace()
            }.onFailure { err ->
                if (analysis.isNullOrBlank()) analysis = null
                error = safeUserFacingIssue(err, "TruthGuard verification request failed.")
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) { refreshWorkspace() }

    WorkspaceFrame(
        title = "TruthGuard AI",
        style = WorkspaceVisualStyle.TRUTH_GUARD,
        subtitle = "Evidence-first claim checking with real-time web verification.",
        icon = Icons.Default.Verified
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant
            ),
            tonalElevation = 2.dp
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("TruthGuard AI", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "Credits: %.2f".format(userCredits),
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Button(
                        onClick = { showTopupSheet = true },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Top up")
                    }
                }
                Text(
                    "Real-time evidence verification powered by BQ-7-Star and live web search.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                onClick = { depth = "Deep" },
                label = { Text("Deep Investigation") }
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
            onClick = ::checkTruth,
            enabled = claim.isNotBlank() && !busy,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "Checking evidence…" else "Check with TruthGuard") }

        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        analysis?.let { SurfaceCard("Latest TruthGuard analysis", it) }

        if (sources.isNotEmpty()) {
            val chargedCredits = sources.size * 0.6
            Text("Evidence sources · Visited ${sources.size} sources (charged ${chargeFormat(chargedCredits)} credits)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FrontierLabWorkspace(onOpenPlans: () -> Unit = {}, onOpenSettings: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var prompt by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val messages = remember { mutableStateListOf<WorkspaceTurn>() }

    val frontierSuggestions = listOf(
        "Research brief: AI tutoring market in Africa",
        "What problems in small-business finance are still unsolved?",
        "Landscape of AI companion apps and their gaps",
        "Feasibility of an offline-first AI teacher"
    )

    fun sendPrompt(textToSend: String) {
        val input = textToSend.trim()
        if (input.isBlank() || busy) return
        messages.add(WorkspaceTurn(user = true, text = input))
        prompt = ""
        busy = true
        error = null

        val assistantIndex = messages.size
        messages.add(WorkspaceTurn(user = false, text = ""))

        scope.launch {
            runCatching {
                var replyText = ""
                ChatApiClient().streamMessage(
                    message = input,
                    capability = "frontier",
                    persona = "frontier",
                    onDelta = { chunk ->
                        replyText += chunk
                        if (assistantIndex in 0..messages.lastIndex) {
                            messages[assistantIndex] = WorkspaceTurn(user = false, text = replyText)
                        }
                    }
                )
            }.onSuccess { resp ->
                if (assistantIndex in 0..messages.lastIndex) {
                    val finalReply = messages[assistantIndex].text.ifBlank { resp.text }
                    if (finalReply.isNotBlank()) {
                        messages[assistantIndex] = WorkspaceTurn(user = false, text = finalReply)
                    } else {
                        messages.removeAt(assistantIndex)
                        error = "Frontier Lab returned an empty research synthesis."
                    }
                }
            }.onFailure { err ->
                if (assistantIndex in 0..messages.lastIndex) {
                    if (messages[assistantIndex].text.isBlank()) {
                        messages.removeAt(assistantIndex)
                    }
                }
                error = safeUserFacingIssue(err, "Frontier Lab request failed.")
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
                            shape = androidx.compose.foundation.shape.CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Science,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Text(
                            text = "BQ Frontier Lab",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = "EXPERIMENTAL",
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                Text(
                    text = "Sourced research briefs, innovation exploration and unmet-problem discovery.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "What should we investigate?",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Ask for a research brief, competitive landscape, feasibility read, or unsolved problems.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 6,
                        placeholder = { Text("Describe the question, market or problem to explore…") },
                        shape = RoundedCornerShape(12.dp)
                    )

                    Button(
                        onClick = { sendPrompt(prompt) },
                        enabled = !busy && prompt.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("Formulating Brief…")
                        } else {
                            Icon(Icons.Default.TravelExplore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Generate Research Brief")
                        }
                    }

                    if (error != null) {
                        Text(text = error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Explore Research Areas", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                frontierSuggestions.forEach { suggestion ->
                    OutlinedCard(
                        onClick = { prompt = suggestion },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = suggestion, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Icon(Icons.Default.ArrowForward, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        if (messages.isNotEmpty()) {
            item {
                Text("Research Activity", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(messages) { msg ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (msg.user) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                        else MaterialTheme.colorScheme.surface
                    ),
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (msg.user) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (msg.user) "YOUR INQUIRY" else "FRONTIER SYNTHESIS",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (msg.user) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                            )
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(msg.text))
                                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(14.dp))
                            }
                        }
                        Text(text = msg.text, style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp)
                    }
                }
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
        result = ""
        scope.launch {
            runCatching {
                var replyText = ""
                ChatApiClient().streamMessage(
                    message = "Subject: $subject\nMode: $mode\n\n$request",
                    capability = "learning",
                    persona = "learning",
                    onDelta = { chunk ->
                        replyText += chunk
                        result = replyText
                    }
                )
            }.onSuccess { resp ->
                val finalReply = result?.ifBlank { resp.text } ?: resp.text
                if (finalReply.isBlank()) {
                    error = "Learning Studio returned an empty response. Please try again."
                } else {
                    result = finalReply
                }
            }.onFailure { err ->
                if (result.isNullOrBlank()) result = null
                error = safeUserFacingIssue(err, "Learning Studio request failed.")
            }
            busy = false
        }
    }

    WorkspaceFrame(
        title = "Learning Studio",
        style = WorkspaceVisualStyle.LEARNING,
        subtitle = "Tutor, lessons, homework support, and progress.",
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
        Text("Live web evidence search consumes credits", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    val messages = remember { mutableStateListOf<WorkspaceTurn>() }

    val categories = listOf("All", "Decisions", "Career", "Relationships", "Finance", "Mindset", "Habits", "Philosophy")

    val lifeMattersSuggestions = listOf(
        "I'm considering switching careers into tech at 34 — how do I evaluate the risk?",
        "Should I rent or buy a home in this market?",
        "How do I set boundaries with family without causing conflict?",
        "I have a business idea and a stable job — when is the right time to transition?",
        "How do I navigate a difficult relationship decision?",
        "How can I manage burnout while maintaining high performance?"
    )

    fun sendMessage(textToSend: String) {
        val input = textToSend.trim()
        if (input.isBlank() || busy) return
        messages.add(WorkspaceTurn(user = true, text = input))
        request = ""
        busy = true
        error = null

        val assistantIndex = messages.size
        messages.add(WorkspaceTurn(user = false, text = ""))

        scope.launch {
            runCatching {
                val promptPayload = buildString {
                    if (focus != "All") append("Category: ").append(focus).append("\n")
                    if (deepAnalysis) append("Mode: Deep Life Analysis (explore trade-offs, consequences, values, and long-term impact)\n")
                    append("\nSituation:\n").append(input)
                }

                var replyText = ""
                ChatApiClient().streamMessage(
                    message = promptPayload,
                    capability = "lifematters",
                    persona = "lifematters",
                    onDelta = { chunk ->
                        replyText += chunk
                        if (assistantIndex in 0..messages.lastIndex) {
                            messages[assistantIndex] = WorkspaceTurn(user = false, text = replyText)
                        }
                    }
                )
            }.onSuccess { resp ->
                if (assistantIndex in 0..messages.lastIndex) {
                    val finalReply = messages[assistantIndex].text.ifBlank { resp.text }
                    if (finalReply.isNotBlank()) {
                        messages[assistantIndex] = WorkspaceTurn(user = false, text = finalReply)
                    } else {
                        messages.removeAt(assistantIndex)
                        error = "Life Mathis returned an empty response. Please try again."
                    }
                }
            }.onFailure { t ->
                if (assistantIndex in 0..messages.lastIndex) {
                    if (messages[assistantIndex].text.isBlank()) {
                        messages.removeAt(assistantIndex)
                    }
                }
                error = safeUserFacingIssue(t, "Life Mathis guidance request failed.")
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
                            shape = androidx.compose.foundation.shape.CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Favorite,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Text(
                            text = "AI Life Mathis",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    AssistChip(
                        onClick = onOpenPlans,
                        label = { Text("PLUS", fontWeight = FontWeight.Bold, fontSize = 11.sp) },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                            labelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
                Text(
                    text = "Clear-headed guidance for real-life decisions, relationships, career, and personal growth.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Category Filter Chips matching website
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(categories) { cat ->
                    FilterChip(
                        selected = focus == cat,
                        onClick = { focus = cat },
                        label = { Text(cat, fontSize = 12.sp) }
                    )
                }
            }
        }

        // Question Input Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = request,
                        onValueChange = { request = it; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 6,
                        placeholder = { Text("What decision, challenge, or situation is on your mind?") },
                        shape = RoundedCornerShape(12.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Psychology, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("Deep Analysis", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(
                            checked = deepAnalysis,
                            onCheckedChange = { deepAnalysis = it }
                        )
                    }

                    Button(
                        onClick = { sendMessage(request) },
                        enabled = !busy && request.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("Thinking Through Guidance…")
                        } else {
                            Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Seek Guidance")
                        }
                    }

                    if (error != null) {
                        Text(text = error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        // Suggestions
        if (messages.isEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Common Scenarios", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    lifeMattersSuggestions.forEach { suggestion ->
                        OutlinedCard(
                            onClick = { request = suggestion },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(text = suggestion, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Icon(Icons.Default.ArrowForward, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }

        // Advice Turns with Feedback matching website
        items(messages) { msg ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (msg.user) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                    else MaterialTheme.colorScheme.surface
                ),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (msg.user) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (msg.user) "YOUR SITUATION" else "LIFE MATHIS GUIDANCE",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (msg.user) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                        )
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(msg.text))
                                Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(14.dp))
                        }
                    }
                    Text(text = msg.text, style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp)

                    // Thumbs Up / Down Feedback
                    if (!msg.user) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Was this guidance helpful?", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                IconButton(
                                    onClick = { Toast.makeText(context, "Thank you for the positive feedback!", Toast.LENGTH_SHORT).show() },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.ThumbUp, contentDescription = "Helpful", modifier = Modifier.size(14.dp))
                                }
                                IconButton(
                                    onClick = { Toast.makeText(context, "Feedback noted. We will adjust guidance.", Toast.LENGTH_SHORT).show() },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Default.ThumbDown, contentDescription = "Not Helpful", modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
fun DataAnalysisWorkspace() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var dataset by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("Summary & Distribution") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val modes = listOf("Summary & Distribution", "Statistical Insights", "Outlier & Anomaly Detection", "Executive Report")

    fun runAnalysis() {
        val input = (if (dataset.isNotBlank()) "DATASET:\n$dataset\n\n" else "") + prompt.trim()
        if (input.isBlank() || busy) return
        busy = true
        error = null

        scope.launch {
            runCatching {
                val api = WorkspaceApiClient()
                api.workspaceAi(
                    "data_analyst",
                    "Mode: $mode\n$input",
                    """You are Data Analyst inside BQ Sqwad AI.
Provide rigorous, structured data analysis, calculations, distributions, anomalies, and insights.
Structure results with:
1. Executive Summary & Key Metrics
2. Statistical Distribution & Breakdown
3. Outliers & Risk Flags
4. Actionable Next Steps"""
                )
            }.onSuccess { resp ->
                val reply = resp.optString("text").ifBlank { resp.optString("answer") }
                if (reply.isNotBlank()) result = reply
                else error = "Data Analyst returned an empty result."
            }.onFailure { t ->
                error = safeUserFacingIssue(t, "Data analysis request failed.")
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
                            shape = androidx.compose.foundation.shape.CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Analytics,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Text(
                            text = "Data Analyst",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Text(
                    text = "Structured data analysis, calculations, charts and generated reports.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Analysis Modes
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(modes) { m ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { mode = m },
                        label = { Text(m, fontSize = 12.sp) }
                    )
                }
            }
        }

        // Input Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            ) {
                val context = LocalContext.current
                val csvFileLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri: Uri? ->
                    uri?.let {
                        runCatching {
                            context.contentResolver.openInputStream(it)?.bufferedReader()?.use { reader ->
                                dataset = reader.readText()
                            }
                        }
                    }
                }
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Dataset or Tabular Data", style = MaterialTheme.typography.labelMedium)
                        OutlinedButton(
                            onClick = { csvFileLauncher.safeLaunch(arrayOf("text/*", "text/csv", "application/json")) },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Import CSV / File", fontSize = 12.sp)
                        }
                    }
                    OutlinedTextField(
                        value = dataset,
                        onValueChange = { dataset = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 8,
                        placeholder = { Text("Paste CSV data, numbers, or tabular text here (optional)…") },
                        shape = RoundedCornerShape(12.dp)
                    )

                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4,
                        placeholder = { Text("What specific analysis, calculation or question do you have?") },
                        shape = RoundedCornerShape(12.dp)
                    )

                    Button(
                        onClick = ::runAnalysis,
                        enabled = !busy && (dataset.isNotBlank() || prompt.isNotBlank()),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("Analyzing Data…")
                        } else {
                            Icon(Icons.Default.QueryStats, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Run Analysis")
                        }
                    }

                    if (error != null) {
                        Text(text = error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        // Output Card
        result?.let { analysisResult ->
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "ANALYSIS REPORT",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(analysisResult))
                                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(14.dp))
                            }
                        }
                        Text(text = analysisResult, style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp)
                    }
                }
            }
        }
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

@Composable
fun FeatureQuotaBadge(
    isFreeActive: Boolean,
    remainingInput: Int,
    remainingOutput: Int,
    userCredits: Double
) {
    Surface(
        color = if (isFreeActive) androidx.compose.ui.graphics.Color(0xFF1E3A2F) else androidx.compose.ui.graphics.Color(0xFF1F1F1F),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(
                        if (isFreeActive) androidx.compose.ui.graphics.Color(0xFF10B981) else androidx.compose.ui.graphics.Color(0xFFF59E0B),
                        androidx.compose.foundation.shape.CircleShape
                    )
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (isFreeActive) {
                    "Free Monthly Quota: $remainingInput in · $remainingOutput out left"
                } else {
                    "Credit Mode · Balance: ${"%.2f".format(userCredits)} credits"
                },
                fontSize = 12.sp,
                color = androidx.compose.ui.graphics.Color.White
            )
        }
    }
}

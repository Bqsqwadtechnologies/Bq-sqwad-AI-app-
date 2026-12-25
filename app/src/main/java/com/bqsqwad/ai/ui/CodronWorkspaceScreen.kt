package com.bqsqwad.ai.ui

import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bqsqwad.ai.core.CodronHandoff
import androidx.compose.runtime.saveable.rememberSaveable
import com.bqsqwad.ai.core.CodronClient
import com.bqsqwad.ai.core.CodronClient.AgentEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Native BQ-Codron coding workspace: same workspaces, agent, task state,
 * billing and connected accounts as the website (/codron).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodronWorkspaceScreen(
    onBack: () -> Unit,
    onOpenCredits: () -> Unit,
    initialPrompt: String? = null,
    onInitialPromptConsumed: () -> Unit = {},
) {
    val client = remember { CodronClient() }
    val scope = rememberCoroutineScope()
    var workspaces by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var pricing by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<JSONObject?>(null) }
    var creating by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    var accountsOpen by remember { mutableStateOf(false) }
    var topup by remember { mutableStateOf(false) }
    var pricingOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<JSONObject?>(null) }
    // Request handed over from Main Chat after the user tapped "Open workspace".
    var handoff by remember { mutableStateOf(initialPrompt) }
    var startPrompt by remember { mutableStateOf<String?>(null) }
    var autoAskedCreate by remember { mutableStateOf(false) }
    fun openWorkspace(ws: JSONObject) {
        handoff?.let { startPrompt = it; handoff = null; onInitialPromptConsumed() }
        open = ws
    }

    fun load() {
        scope.launch {
            loading = true; error = null
            runCatching {
                pricing = client.pricing()
                val arr = client.list()
                workspaces = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            }.onFailure { error = it.message ?: "Could not load your workspaces." }
            loading = false
        }
    }
    LaunchedEffect(Unit) { load() }
    LaunchedEffect(loading, pricing, handoff) {
        if (handoff != null && !autoAskedCreate && !loading && pricing?.optBoolean("available", false) == true) {
            autoAskedCreate = true
            showCreate = true
        }
    }
    BackHandler { if (open != null) open = null else onBack() }

    if (topup) CreditTopupBottomSheet(onDismiss = { topup = false }, onPurchaseCompleted = { topup = false })
    if (accountsOpen) CodronAccountsDialog(client) { accountsOpen = false }

    val current = open
    if (current != null) {
        CodronWorkspaceView(
            client = client, ws = current, pricing = pricing,
            initialPrompt = startPrompt,
            onInitialPromptSent = { startPrompt = null },
            onBack = { open = null; load() },
            onAccounts = { accountsOpen = true },
            onTopUp = { topup = true },
        )
        return
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("BQ-Codron Workspace") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = {
                IconButton(onClick = { pricingOpen = true }) { Icon(Icons.Default.Payments, "Pricing") }
                IconButton(onClick = { accountsOpen = true }) { Icon(Icons.Default.Key, "Connected accounts") }
                IconButton(onClick = { load() }) { Icon(Icons.Default.Refresh, "Refresh") }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(16.dp)) {
            Text("Your AI software engineer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Private cloud workspaces where BQ-Codron plans, codes, tests, previews and publishes websites, apps, APIs, games, 3D models and ML models. Same workspaces, features and prices as the website.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("AI agent", "Code editor", "Terminal", "Live preview", "Change review", "Publish to web", "GitHub").forEach { f ->
                    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
                        Text(f, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            val available = pricing?.optBoolean("available", false) ?: true
            when {
                loading -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                error != null -> {
                    Text(error!!, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { load() }) { Text("Try again") }
                }
                !available -> Text("BQ-Codron workspaces are being set up. Please check back soon.")
                else -> {
                    handoff?.let { req ->
                        Card(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                            Column(Modifier.padding(14.dp)) {
                                Text("Your request from chat is ready to start", fontWeight = FontWeight.SemiBold)
                                Text("“" + req.take(160) + "”", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("Create a new workspace for it, or tap one of your workspaces below and BQ-Codron will start there.",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { handoff = null; onInitialPromptConsumed() }) { Text("Discard") }
                                    TextButton(onClick = { showCreate = true }) { Text("New workspace") }
                                }
                            }
                        }
                    }
                    Button(onClick = { showCreate = true }, enabled = !creating) {
                        if (creating) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Add, null)
                        Spacer(Modifier.width(6.dp)); Text("New workspace")
                    }
                    Spacer(Modifier.height(12.dp))
                    if (workspaces.isEmpty()) Text("No workspaces yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(workspaces, key = { it.optString("id") }) { ws ->
                            ElevatedCard(Modifier.fillMaxWidth().clickable { openWorkspace(ws) }, shape = RoundedCornerShape(16.dp)) {
                                Row(Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(40.dp)) {
                                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Code, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(ws.optString("name"), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${templateLabel(pricing, ws.optString("template"))} · ${fmtCredits(ws.optDouble("creditsSpent", 0.0))} credits used",
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Spacer(Modifier.height(4.dp))
                                        val st = ws.optString("status")
                                        val (stLabel, stColor) = when (st) {
                                            "ready" -> "Running" to MaterialTheme.colorScheme.primary
                                            "error" -> "Needs attention" to MaterialTheme.colorScheme.error
                                            else -> "Stopped" to MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                        Text("● $stLabel", style = MaterialTheme.typography.labelSmall, color = stColor)
                                    }
                                    IconButton(onClick = { confirmDelete = ws }) { Icon(Icons.Default.DeleteOutline, "Delete workspace") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (pricingOpen) CodronPricingDialog(pricing) { pricingOpen = false }
    confirmDelete?.let { ws ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete “${ws.optString("name")}”?") },
            text = { Text("The workspace, its files and its agent history are removed permanently. Download a ZIP first if you want to keep the code. A published site stays online until you unpublish it.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch {
                        runCatching { client.action(ws.optString("id"), "delete") }
                            .onSuccess { load() }
                            .onFailure { error = it.message ?: "Could not delete the workspace." }
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }

    if (showCreate) CodronCreateDialog(
        pricing,
        initialName = handoff?.let { CodronHandoff.suggestName(it) },
        initialTemplate = handoff?.let { CodronHandoff.guessTemplate(it) },
        onDismiss = { showCreate = false },
    ) { name, template ->
        showCreate = false
        scope.launch {
            creating = true
            runCatching { client.create(name, template) }
                .onSuccess { openWorkspace(it); load() }
                .onFailure { e ->
                    if ((e as? CodronClient.CodronException)?.message?.contains("credit", true) == true) topup = true
                    error = e.message ?: "Could not create the workspace."
                }
            creating = false
        }
    }
}

private fun templateLabel(pricing: JSONObject?, id: String): String {
    val arr = pricing?.optJSONArray("templates") ?: return id
    for (i in 0 until arr.length()) { val t = arr.optJSONObject(i); if (t?.optString("id") == id) return t.optString("label") }
    return id
}

private fun fmtCredits(v: Double): String = when {
    v >= 100 -> String.format("%.0f", v)
    v >= 1 -> String.format("%.1f", v)
    else -> String.format("%.2f", v)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronCreateDialog(
    pricing: JSONObject?,
    initialName: String? = null,
    initialTemplate: String? = null,
    onDismiss: () -> Unit,
    onCreate: (String, String) -> Unit,
) {
    val templates = remember(pricing) {
        val arr = pricing?.optJSONArray("templates") ?: JSONArray()
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }
    var name by remember { mutableStateOf(initialName ?: "My project") }
    var template by remember {
        mutableStateOf(
            initialTemplate?.takeIf { id -> templates.any { it.optString("id") == id } }
                ?: templates.firstOrNull()?.optString("id") ?: "react-vite"
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New workspace") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it.take(80) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                templates.forEach { t ->
                    Row(Modifier.fillMaxWidth().clickable { template = t.optString("id") }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = template == t.optString("id"), onClick = { template = t.optString("id") })
                        Column {
                            Text(t.optString("label"), fontWeight = FontWeight.Medium)
                            Text(t.optString("description"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Text("Running time is prepaid in 10-minute blocks and the workspace stops after 10 idle minutes.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(name.ifBlank { "My project" }, template) }) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private data class LiveTool(val id: String, val name: String, val detail: String, val done: Boolean, val failed: Boolean)

private val STATUS_LABEL = mapOf(
    "idle" to "Ready", "running" to "Working", "waiting_user" to "Waiting for you", "needs_account" to "Needs your account",
    "done" to "Done", "stopped" to "Stopped", "out_of_credits" to "Paused — out of credits",
    "budget_reached" to "Paused — credit limit reached", "time_up" to "Paused — time limit reached", "error" to "Paused — error",
)

private val CODRON_TABS = listOf(
    "Agent" to Icons.Default.SmartToy,
    "Code" to Icons.Default.Code,
    "Terminal" to Icons.Default.Terminal,
    "Preview" to Icons.Default.Visibility,
    "Changes" to Icons.Default.Difference,
    "Publish" to Icons.Default.Public,
)

private fun priceOf(pricing: JSONObject?, key: String): Double? {
    val arr = pricing?.optJSONArray("items") ?: return null
    for (i in 0 until arr.length()) { val it = arr.optJSONObject(i); if (it?.optString("key") == key) return it.optDouble("credits") }
    return null
}

private val QUICK_ACTIONS = listOf(
    "Publish to web" to "Get this project ready for production (fix any build errors, use relative asset paths), run the production build, then publish it to the web with publish_site and give me the live link.",
    "Deploy to my host" to "Build this project for production and deploy it to a public URL. Use my connected hosting account if I have one; otherwise ask me to connect one and offer the free options (preview link or ZIP).",
    "Push to GitHub" to "Commit the current work and push it to my GitHub repository (ask me which repository and branch if it isn't set up yet), then open a pull request if it's not the default branch.",
    "Export game" to "Export this game as a playable web build (and a desktop build if the engine supports it), check that it runs, and give me a preview link and a downloadable build.",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronWorkspaceView(
    client: CodronClient, ws: JSONObject, pricing: JSONObject?,
    onBack: () -> Unit, onAccounts: () -> Unit, onTopUp: () -> Unit,
    initialPrompt: String? = null, onInitialPromptSent: () -> Unit = {},
) {
    val wsId = ws.optString("id")
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var zipBytes by remember { mutableStateOf<ByteArray?>(null) }
    var zipBusy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val saveZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        val bytes = zipBytes
        if (uri != null && bytes != null) {
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } } }
                    .onSuccess { notice = "Project saved." }.onFailure { notice = "Could not save the file." }
            }
        }
        zipBytes = null
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(ws.optString("name"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = {
                IconButton(enabled = !zipBusy, onClick = {
                    scope.launch {
                        zipBusy = true
                        runCatching { client.action(wsId, "download_zip") }
                            .onSuccess { r ->
                                zipBytes = Base64.decode(r.optString("base64"), Base64.DEFAULT)
                                saveZip.launch(r.optString("filename", "project.zip"))
                            }.onFailure { notice = it.message ?: "Could not download the project." }
                        zipBusy = false
                    }
                }) { if (zipBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Download, "Download ZIP") }
                IconButton(onClick = onAccounts) { Icon(Icons.Default.Key, "Connected accounts") }
                IconButton(onClick = {
                    scope.launch { runCatching { client.action(wsId, "stop") }; onBack() }
                }) { Icon(Icons.Default.PowerSettingsNew, "Stop workspace") }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                CODRON_TABS.forEachIndexed { i, (label, icon) ->
                    Tab(
                        selected = tab == i, onClick = { tab = i },
                        text = { Text(label) },
                        icon = { Icon(icon, null, Modifier.size(18.dp)) },
                    )
                }
            }
            notice?.let {
                Text(it, Modifier.fillMaxWidth().padding(8.dp).clickable { notice = null }, style = MaterialTheme.typography.bodySmall)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> CodronAgentPane(client, wsId, pricing, onTopUp, initialPrompt, onInitialPromptSent)
                    1 -> CodronFilesPane(client, wsId)
                    2 -> CodronTerminalPane(client, wsId)
                    3 -> CodronPreviewPane(client, wsId) { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
                    4 -> CodronChangesPane(client, wsId)
                    else -> CodronPublishPane(
                        client, wsId,
                        price = priceOf(pricing, "publish_site"),
                        openUrl = { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                        shareUrl = { url ->
                            runCatching {
                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), "Share link"))
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronAgentPane(
    client: CodronClient, wsId: String, pricing: JSONObject?, onTopUp: () -> Unit,
    initialPrompt: String? = null, onInitialPromptSent: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var history by remember { mutableStateOf(JSONArray()) }
    var session by remember { mutableStateOf<JSONObject?>(null) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var liveText by remember { mutableStateOf("") }
    var liveTools by remember { mutableStateOf<List<LiveTool>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var autopilot by remember { mutableStateOf(false) }
    var hours by remember { mutableIntStateOf(10) }
    var maxCredits by remember { mutableStateOf("") }
    var lastContinue by remember { mutableLongStateOf(0L) }
    val listState = rememberLazyListState()

    suspend fun refresh(includeMessages: Boolean = true, action: String = "get"): JSONObject? = runCatching {
        val r = client.session(wsId, action, includeMessages)
        session = r.optJSONObject("session")
        val mj = r.optString("messagesJson")
        if (includeMessages && mj.isNotBlank()) history = JSONArray(mj)
        r
    }.getOrNull()

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty() || busy) return
        input = ""; error = null; busy = true; liveText = ""; liveTools = emptyList()
        scope.launch {
            try {
                client.runAgent(wsId, history, t, autopilot, hours, maxCredits.toDoubleOrNull() ?: 0.0) { ev ->
                    scope.launch(Dispatchers.Main) {
                        when (ev) {
                            is AgentEvent.Text -> { liveText += ev.delta }
                            is AgentEvent.Tool -> {
                                val lt = LiveTool(ev.id, ev.name, ev.detail, ev.done, ev.failed)
                                liveTools = if (liveTools.any { it.id == ev.id }) liveTools.map { if (it.id == ev.id) lt else it } else liveTools + lt
                            }
                            is AgentEvent.Error -> { error = ev.message.ifBlank { "BQ-Codron hit a problem. Please try again." } }
                        }
                    }
                }
            } catch (e: CodronClient.CodronException) {
                when (e.status) {
                    401 -> { error = "Your sign-in expired. Please sign in again." }
                    402 -> { error = e.message ?: "You're out of credits."; onTopUp() }
                    409 -> {
                        // AGENT_BUSY: background or another device is driving; we follow along.
                        error = if (e.code == "AUTOPILOT_STOPPED") e.message else null
                    }
                    else -> { error = e.message?.takeIf { it.isNotBlank() } ?: "BQ-Codron could not respond. Please try again." }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Connection lost. Your task state is saved — press Continue to resume."
            } finally {
                delay(2500) // let the server save the segment
                refresh()
                busy = false; liveText = ""; liveTools = emptyList()
            }
        }
    }

    var initialSent by rememberSaveable(wsId) { mutableStateOf(false) }
    LaunchedEffect(wsId) {
        refresh()
        if (session?.optBoolean("autopilot") == true) autopilot = true
        // Start the request the user brought over from Main Chat (once).
        val first = initialPrompt
        if (!first.isNullOrBlank() && !initialSent) {
            initialSent = true
            onInitialPromptSent()
            send(first)
        }
    }

    // Autopilot chaining and following background work.
    LaunchedEffect(wsId, busy) {
        var lastHeartbeat = 0L
        while (!busy) {
            val s = session
            val running = s?.optString("status") == "running"
            val working = s?.optBoolean("working") == true
            if (s?.optBoolean("autopilot") == true && running && !working &&
                System.currentTimeMillis() - lastContinue > 10_000) {
                lastContinue = System.currentTimeMillis()
                send(CodronClient.AUTOPILOT_CONTINUE)
                break
            }
            // Idle workspaces refresh rarely; nothing is fetched while the app is in the background.
            delay(if (working || running) 15_000 else 120_000)
            com.bqsqwad.ai.core.AppForeground.await()
            refresh(includeMessages = true)
            if (session?.optBoolean("autopilot") == true && session?.optString("status") == "running" &&
                System.currentTimeMillis() - lastHeartbeat >= 60_000) {
                lastHeartbeat = System.currentTimeMillis()
                runCatching { client.session(wsId, "heartbeat") }
            }
        }
    }

    val messages = remember(history) { (0 until history.length()).mapNotNull { history.optJSONObject(it) } }
    LaunchedEffect(messages.size, liveText.length, liveTools.size) {
        val total = messages.size + 1
        if (total > 0) runCatching { listState.animateScrollToItem(total - 1) }
    }

    Column(Modifier.fillMaxSize()) {
        session?.let { s -> CodronTaskCard(s, busy,
            onStop = { scope.launch { refresh(false, "stop"); autopilot = false } },
            onContinue = { scope.launch { refresh(false, "resume"); autopilot = true; send(CodronClient.AUTOPILOT_CONTINUE) } },
            onTopUp = onTopUp) }

        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (messages.isEmpty() && !busy) item {
                Column(Modifier.padding(vertical = 24.dp)) {
                    Text("What should BQ-Codron build?", style = MaterialTheme.typography.titleMedium)
                    Text("It plans, writes code, runs commands, tests and previews inside this workspace. Turn on Autopilot for long tasks.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(messages, key = { it.optString("id") + it.hashCode() }) { m -> CodronMessage(m) }
            item {
                if (busy) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        liveTools.forEach { ToolRow(it.name, it.detail, if (!it.done) null else !it.failed) }
                        if (liveText.isNotBlank()) MarkdownText(liveText)
                        if (liveTools.isEmpty() && liveText.isBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(6.dp))
                            Text("BQ-Codron is working…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else if (session?.optBoolean("working") == true) {
                    Text("BQ-Codron is working in the background. Progress appears here.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val pending = session?.optJSONObject("pendingAccount")
                if (session?.optString("status") == "needs_account" && pending != null && !busy) {
                    CodronAccountConnectCard(client, pending,
                        onConnected = { name -> send("I connected my $name account. Continue with it.") },
                        onAlternative = { alt -> send("Use the free alternative instead: $alt") })
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        }

        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QUICK_ACTIONS.forEach { (label, prompt) -> AssistChip(onClick = { send(prompt) }, enabled = !busy, label = { Text(label) }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(input, { input = it }, Modifier.weight(1f), placeholder = { Text("Describe what to build, fix or test…") }, maxLines = 5)
                Spacer(Modifier.width(6.dp))
                FilledIconButton(onClick = { send(input) }, enabled = !busy && input.isNotBlank()) { Icon(Icons.Default.Send, "Send") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = autopilot, onCheckedChange = { autopilot = it })
                Text("Autopilot", style = MaterialTheme.typography.bodySmall)
                if (autopilot) {
                    Spacer(Modifier.width(8.dp))
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { menu = true }) { Text("up to $hours h", fontSize = 12.sp) }
                        DropdownMenu(menu, { menu = false }) {
                            listOf(1, 2, 4, 6, 10, 16, 24).forEach { h -> DropdownMenuItem(text = { Text("$h hours") }, onClick = { hours = h; menu = false }) }
                        }
                    }
                    OutlinedTextField(maxCredits, { maxCredits = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.width(120.dp),
                        placeholder = { Text("credit limit", fontSize = 11.sp) }, singleLine = true, textStyle = MaterialTheme.typography.bodySmall,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            }
            val out = pricing?.optJSONArray("items")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.firstOrNull { it.optString("key") == "agent_output_token" } }
            Text("Agent work is billed by tokens used" + (out?.let { " (output ${fmtCredits(it.optDouble("credits") * 1_000_000)} credits / 1M)" } ?: "") + "; running time in 10-minute blocks.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronTaskCard(s: JSONObject, busy: Boolean, onStop: () -> Unit, onContinue: () -> Unit, onTopUp: () -> Unit) {
    val status = s.optString("status")
    val todo = s.optJSONArray("todo") ?: JSONArray()
    if (status == "idle" && todo.length() == 0) return
    Card(Modifier.fillMaxWidth().padding(8.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(STATUS_LABEL[status] ?: status, fontWeight = FontWeight.SemiBold)
                if (s.optBoolean("autopilot")) { Spacer(Modifier.width(6.dp)); Icon(Icons.Default.Bolt, "Autopilot", Modifier.size(16.dp)) }
                Spacer(Modifier.weight(1f))
                val max = s.optDouble("maxCredits", 0.0)
                Text("${fmtCredits(s.optDouble("creditsUsed", 0.0))}${if (max > 0) " / ${fmtCredits(max)}" else ""} credits", style = MaterialTheme.typography.labelSmall)
            }
            s.optString("statusLine").takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2) }
            for (i in 0 until minOf(todo.length(), 12)) {
                val t = todo.optJSONObject(i) ?: continue
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (t.optBoolean("done")) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null, Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(t.optString("text"), style = MaterialTheme.typography.bodySmall,
                        textDecoration = if (t.optBoolean("done")) TextDecoration.LineThrough else null)
                }
            }
            if (status == "waiting_user" && s.optString("question").isNotBlank())
                Text("Question: ${s.optString("question")}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if ((s.optBoolean("autopilot") && status == "running") || busy) OutlinedButton(onClick = onStop) { Text("Stop task") }
                else if (status in setOf("stopped", "out_of_credits", "budget_reached", "time_up", "error")) {
                    Button(onClick = onContinue) { Text("Continue") }
                    if (status == "out_of_credits") OutlinedButton(onClick = onTopUp) { Text("Top up credits") }
                }
            }
        }
    }
}

private val TOOL_LABEL = mapOf(
    "list_files" to "list files", "read_file" to "read", "write_file" to "write", "edit_file" to "edit", "run_command" to "run",
    "start_background" to "start", "read_log" to "log", "wait" to "wait", "search_code" to "search code", "search_web" to "web search",
    "fetch_url" to "read page", "preview_url" to "preview", "search_knowledge" to "library", "update_plan" to "plan", "finish_task" to "finished",
    "ask_user" to "question", "connected_accounts" to "accounts", "request_account" to "needs account", "use_account" to "run with your account",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolRow(name: String, detail: String, ok: Boolean?) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        when (ok) {
            null -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
            true -> Text("✓", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
            false -> Text("✕", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        }
        Spacer(Modifier.width(6.dp))
        Text(TOOL_LABEL[name] ?: name.replace('_', ' '), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        Spacer(Modifier.width(6.dp))
        Text(detail, fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronMessage(m: JSONObject) {
    val role = m.optString("role")
    val parts = m.optJSONArray("parts") ?: JSONArray()
    val firstText = (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }.firstOrNull { it.optString("type") == "text" }?.optString("text").orEmpty()
    if (role == "user" && firstText.startsWith("[autopilot]")) {
        Text("⚡ Autopilot continued", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column(
        Modifier.fillMaxWidth().then(
            if (role == "user") Modifier.background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)).padding(10.dp) else Modifier
        ),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            val type = p.optString("type")
            when {
                type == "text" -> if (role == "user") Text(p.optString("text")) else MarkdownText(p.optString("text"))
                type.startsWith("tool-") -> {
                    val input = p.optJSONObject("input") ?: JSONObject()
                    val detail = listOf("path", "command", "query", "url", "port", "service", "question", "status_line")
                        .firstNotNullOfOrNull { k -> input.opt(k)?.toString()?.takeIf { it.isNotBlank() } }.orEmpty()
                    val state = p.optString("state")
                    ToolRow(type.removePrefix("tool-"), detail.take(120), when (state) { "output-available" -> true; "output-error" -> false; else -> true })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronAccountConnectCard(client: CodronClient, pending: JSONObject, onConnected: (String) -> Unit, onAlternative: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var svc by remember { mutableStateOf<JSONObject?>(null) }
    val values = remember { mutableStateMapOf<String, String>() }
    var saving by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pending.optString("service")) {
        runCatching { client.accountCatalog() }.onSuccess { arr ->
            svc = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.firstOrNull { it.optString("id") == pending.optString("service") }
        }
    }
    val s = svc ?: return
    val alt = pending.optString("alternative").ifBlank { s.optString("freeAlternative") }
    val fields = s.optJSONArray("fields") ?: JSONArray()
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Connect your ${s.optString("name")} account", fontWeight = FontWeight.SemiBold)
            Text(pending.optString("reason").ifBlank { s.optString("purpose") }, style = MaterialTheme.typography.bodySmall)
            Text("Cost: ${s.optString("cost")} You use your own account — BQ Sqwad never charges you for it. BQ-Codron credits still apply for the agent's work.",
                style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.optString("signupUrl")))) } }) { Text("Create account") }
                TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.optString("keyUrl")))) } }) { Text("Get key") }
            }
            Text(s.optString("keyHelp"), style = MaterialTheme.typography.labelSmall)
            for (i in 0 until fields.length()) {
                val f = fields.optJSONObject(i) ?: continue
                val env = f.optString("env")
                OutlinedTextField(values[env].orEmpty(), { values[env] = it }, Modifier.fillMaxWidth(), label = { Text(f.optString("label")) },
                    singleLine = true, visualTransformation = PasswordVisualTransformation())
            }
            err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !saving && (0 until fields.length()).all { values[fields.optJSONObject(it)?.optString("env") ?: ""].orEmpty().isNotBlank() }, onClick = {
                    scope.launch {
                        saving = true; err = null
                        runCatching { client.accounts("save", s.optString("id"), values.toMap()) }
                            .onSuccess { values.clear(); onConnected(s.optString("name")) }
                            .onFailure { err = it.message ?: "Could not save the key." }
                        saving = false
                    }
                }) { Text("Continue with my account") }
                OutlinedButton(onClick = { onAlternative(alt) }) { Text("Free option") }
            }
            Text("Free option: $alt", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronAccountsDialog(client: CodronClient, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var catalog by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var connected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var editing by remember { mutableStateOf<String?>(null) }
    val values = remember { mutableStateMapOf<String, String>() }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    fun ids(arr: JSONArray) = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("id") }.toSet()
    LaunchedEffect(Unit) {
        runCatching {
            val c = client.accountCatalog()
            catalog = (0 until c.length()).mapNotNull { c.optJSONObject(it) }
            connected = ids(client.accounts("list"))
        }.onFailure { err = it.message }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your connected accounts") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Optional. Connect your own accounts so BQ-Codron can push code, deploy, train on a GPU or generate 3D for you. Keys are encrypted and never shown again.",
                    style = MaterialTheme.typography.bodySmall)
                err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                catalog.forEach { s ->
                    val id = s.optString("id")
                    val on = id in connected
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.optString("name"), fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            if (on) TextButton(enabled = !busy, onClick = {
                                scope.launch { busy = true; runCatching { connected = ids(client.accounts("remove", id)) }.onFailure { err = it.message }; busy = false }
                            }) { Text("Disconnect") }
                            else TextButton(onClick = { editing = if (editing == id) null else id; values.clear() }) { Text("Connect") }
                        }
                        Text("${s.optString("purpose")} ${s.optString("cost")}", style = MaterialTheme.typography.labelSmall)
                        if (editing == id && !on) {
                            Row {
                                TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.optString("signupUrl")))) } }) { Text("Create account") }
                                TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.optString("keyUrl")))) } }) { Text("Get key") }
                            }
                            val fields = s.optJSONArray("fields") ?: JSONArray()
                            for (i in 0 until fields.length()) {
                                val f = fields.optJSONObject(i) ?: continue
                                val env = f.optString("env")
                                OutlinedTextField(values[env].orEmpty(), { values[env] = it }, Modifier.fillMaxWidth(), label = { Text(f.optString("label")) },
                                    singleLine = true, visualTransformation = PasswordVisualTransformation())
                            }
                            Button(enabled = !busy, onClick = {
                                scope.launch {
                                    busy = true; err = null
                                    runCatching { connected = ids(client.accounts("save", id, values.toMap())) }
                                        .onSuccess { editing = null; values.clear() }.onFailure { err = it.message }
                                    busy = false
                                }
                            }) { Text("Save") }
                        }
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronFilesPane(client: CodronClient, wsId: String) {
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var openPath by remember { mutableStateOf<String?>(null) }
    var content by remember { mutableStateOf("") }
    var dirty by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    fun loadTree() = scope.launch {
        busy = true
        runCatching { client.action(wsId, "tree").optJSONArray("entries") ?: JSONArray() }
            .onSuccess { arr -> entries = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) } }
            .onFailure { msg = it.message }
        busy = false
    }
    LaunchedEffect(wsId) { loadTree() }
    val path = openPath
    if (path != null) {
        Column(Modifier.fillMaxSize().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { openPath = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to files") }
                Text(path, Modifier.weight(1f), fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(enabled = dirty && !busy, onClick = {
                    scope.launch {
                        busy = true
                        runCatching { client.action(wsId, "write", JSONObject().put("path", path).put("content", content)) }
                            .onSuccess { dirty = false; msg = "Saved." }.onFailure { msg = it.message }
                        busy = false
                    }
                }) { Text("Save") }
            }
            msg?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            OutlinedTextField(content, { content = it; dirty = true }, Modifier.fillMaxSize(),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Files", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            IconButton(onClick = { loadTree() }) { Icon(Icons.Default.Refresh, "Refresh") }
        }
        msg?.let { Text(it, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelSmall) }
        LazyColumn(Modifier.fillMaxSize()) {
            items(entries, key = { it.optString("path") }) { e ->
                val p = e.optString("path")
                val dir = e.optBoolean("dir")
                val depth = p.count { it == '/' }
                Row(Modifier.fillMaxWidth().clickable(enabled = !dir) {
                    scope.launch {
                        busy = true
                        runCatching { client.action(wsId, "read", JSONObject().put("path", p)).optString("content") }
                            .onSuccess { content = it; dirty = false; msg = null; openPath = p }.onFailure { msg = it.message }
                        busy = false
                    }
                }.padding(start = (12 + depth * 14).dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (dir) Icons.Default.Folder else Icons.Default.Description, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(p.substringAfterLast('/'), fontSize = 13.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronTerminalPane(client: CodronClient, wsId: String) {
    val scope = rememberCoroutineScope()
    var log by remember { mutableStateOf("") }
    var cmd by remember { mutableStateOf("") }
    var cwd by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(log.length) { scroll.animateScrollTo(scroll.maxValue) }
    fun run(background: Boolean) {
        val c = cmd.trim(); if (c.isEmpty() || busy) return
        cmd = ""; busy = true; log += "${if (cwd.isNotBlank()) "$cwd " else ""}$ $c\n"
        scope.launch {
            runCatching {
                if (background) {
                    val r = client.action(wsId, "background", JSONObject().put("command", c))
                    log += "Started in background. Log: ${r.optString("log")}\n"
                } else {
                    val r = client.action(wsId, "run", JSONObject().put("command", c).apply { if (cwd.isNotBlank()) put("path", cwd) })
                    if (r.has("cwd")) cwd = r.optString("cwd")
                    log += r.optString("output").trimEnd() + "\n" + (if (r.optInt("exitCode") != 0) "[exit ${r.optInt("exitCode")}]\n" else "")
                }
            }.onFailure { log += "${it.message}\n" }
            busy = false
        }
    }
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Text(log.ifBlank { "Run shell commands in your workspace." }, Modifier.weight(1f).fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)).padding(8.dp).verticalScroll(scroll),
            fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(cmd, { cmd = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("npm run dev") },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            IconButton(onClick = { run(false) }, enabled = !busy) {
                if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.Default.PlayArrow, "Run")
            }
            TextButton(onClick = { run(true) }, enabled = !busy) { Text("BG", fontSize = 12.sp) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronPreviewPane(client: CodronClient, wsId: String, openUrl: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var port by remember { mutableStateOf("5173") }
    var busy by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Open a private preview link for an app or game running in this workspace.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text("Port") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        Button(enabled = !busy, onClick = {
            scope.launch {
                busy = true; err = null
                runCatching { client.action(wsId, "preview", JSONObject().put("port", port.toIntOrNull() ?: 5173)).optString("url") }
                    .onSuccess { url = it; if (it.isNotBlank()) openUrl(it) }.onFailure { err = it.message }
                busy = false
            }
        }) { Text("Open preview") }
        url?.let { u -> TextButton(onClick = { openUrl(u) }) { Text("Open again", maxLines = 1) } }
        err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Text("Preview links last one hour and are billed per link.", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


@Composable
private fun CodronPricingDialog(pricing: JSONObject?, onDismiss: () -> Unit) {
    val items = remember(pricing) {
        val arr = pricing?.optJSONArray("items") ?: JSONArray()
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter { it.optBoolean("enabled", true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("BQ-Codron pricing") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Exact prices in BQ credits — the same on the website and the app.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (items.isEmpty()) Text("Prices are loading. Please try again in a moment.")
                items.forEach { it ->
                    val perToken = it.optString("unit").contains("token")
                    val credits = it.optDouble("credits")
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(it.optString("label"), Modifier.weight(1f), fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
                            Text(if (perToken) "${fmtCredits(credits * 1_000_000)} / 1M tokens" else "${fmtCredits(credits)} ${it.optString("unit")}",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(it.optString("note"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun CodronChangesPane(client: CodronClient, wsId: String) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    fun load() = scope.launch {
        busy = true; err = null
        runCatching { client.action(wsId, "changes") }
            .onSuccess { r ->
                status = r.optString("status")
                lines = r.optString("diff").lines().take(4000)
            }.onFailure { err = it.message ?: "Could not load changes." }
        busy = false
    }
    LaunchedEffect(wsId) { load() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Changes", fontWeight = FontWeight.SemiBold)
                Text("Every file BQ-Codron or you changed since the last commit.", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            IconButton(onClick = { load() }, enabled = !busy) { Icon(Icons.Default.Refresh, "Refresh") }
        }
        err?.let { Text(it, Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (!busy && err == null && status.isBlank()) {
            Text("No changes yet.", Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        if (status.isNotBlank()) {
            Text(status.lines().take(12).joinToString("\n") + if (status.lines().size > 12) "\n…" else "",
                Modifier.padding(horizontal = 12.dp).fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)).padding(8.dp),
                fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
        val added = MaterialTheme.colorScheme.primary
        val removed = MaterialTheme.colorScheme.error
        val meta = MaterialTheme.colorScheme.tertiary
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp).horizontalScroll(rememberScrollState())) {
            items(lines.size) { i ->
                val l = lines[i]
                val color = when {
                    l.startsWith("+++") || l.startsWith("---") || l.startsWith("diff ") -> meta
                    l.startsWith("@@") -> meta
                    l.startsWith("+") -> added
                    l.startsWith("-") -> removed
                    else -> MaterialTheme.colorScheme.onSurface
                }
                Text(l.ifEmpty { " " }, color = color, fontFamily = FontFamily.Monospace, fontSize = 11.sp, softWrap = false,
                    fontWeight = if (l.startsWith("diff ")) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun CodronPublishPane(
    client: CodronClient, wsId: String, price: Double?,
    openUrl: (String) -> Unit, shareUrl: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var site by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var slug by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var confirmUnpublish by remember { mutableStateOf(false) }
    LaunchedEffect(wsId) {
        loading = true
        runCatching { client.site(wsId) }.onSuccess { s -> site = s; s?.optString("slug")?.let { slug = it } }
        loading = false
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.RocketLaunch, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Publish to the web", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text("BQ-Codron builds your project for production and puts it live at a public web address. Works for websites, web apps, mobile web apps and browser games.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val s = site
                when {
                    loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
                        Text("Checking publish status…", style = MaterialTheme.typography.bodySmall)
                    }
                    s != null -> {
                        Text("● Live · version ${s.optInt("version")} · ${s.optInt("files")} files", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                        Text(s.optString("url"), fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                            textDecoration = TextDecoration.Underline, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { openUrl(s.optString("url")) })
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { openUrl(s.optString("url")) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Open") }
                            OutlinedButton(onClick = { shareUrl(s.optString("url")) }) { Icon(Icons.Default.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Share") }
                        }
                    }
                    else -> Text("Not published yet.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        OutlinedTextField(slug, { slug = it.lowercase().filter { c -> c.isLetterOrDigit() && c.code < 128 || c == '-' }.take(40) },
            label = { Text("Web address") }, prefix = { Text("…/sites/") }, singleLine = true,
            supportingText = { Text("Leave empty and BQ-Codron picks one for you.") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(folder, { folder = it.take(200) }, label = { Text("Project folder (optional)") }, singleLine = true,
            supportingText = { Text("Found automatically, e.g. app or site.") }, modifier = Modifier.fillMaxWidth())
        err?.let {
            Text(it, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(8.dp)).padding(10.dp),
                color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 12.sp, fontFamily = if (it.startsWith("The production build failed")) FontFamily.Monospace else FontFamily.Default)
        }
        Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
            scope.launch {
                busy = true; err = null
                runCatching { client.publish(wsId, slug, folder) }
                    .onSuccess { s -> site = s; slug = s.optString("slug", slug) }
                    .onFailure { err = it.message ?: "Could not publish. Please try again." }
                busy = false
            }
        }) {
            if (busy) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary); Spacer(Modifier.width(8.dp)); Text("Building and publishing…") }
            else Text(if (site != null) "Publish update" else "Publish")
        }
        if (site != null) TextButton(enabled = !busy, onClick = { confirmUnpublish = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Unpublish", color = MaterialTheme.colorScheme.error)
        }
        Text((price?.let { "${fmtCredits(it)} credits per published version. " } ?: "") + "Up to 15 MB. Published pages run in a secure sandbox, separate from your BQ Sqwad AI account.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (confirmUnpublish) AlertDialog(
        onDismissRequest = { confirmUnpublish = false },
        title = { Text("Take this site offline?") },
        text = { Text("You can publish it again at any time.") },
        confirmButton = {
            TextButton(onClick = {
                confirmUnpublish = false
                scope.launch {
                    busy = true
                    runCatching { client.unpublish(wsId) }.onSuccess { site = null }.onFailure { err = it.message ?: "Could not take the site offline." }
                    busy = false
                }
            }) { Text("Unpublish", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmUnpublish = false }) { Text("Cancel") } },
    )
}

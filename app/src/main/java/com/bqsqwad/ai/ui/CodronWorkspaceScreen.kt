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
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import com.bqsqwad.ai.core.CodronRoles
import androidx.compose.ui.focus.focusRequester
import com.bqsqwad.ai.core.CodronEditorText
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
    /** Main Chat conversation the prompt came from: start working right away (in its workspace or a new one). */
    chatKey: String? = null,
) {
    val client = remember { CodronClient() }
    val appContext = LocalContext.current.applicationContext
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
    var confirmDelete by remember { mutableStateOf<JSONObject?>(null) }
    var trashOpen by remember { mutableStateOf(false) }
    var confirmCopy by remember { mutableStateOf<JSONObject?>(null) }
    // A30: search, sort, folders and rename.
    var listQuery by rememberSaveable { mutableStateOf("") }
    var listSort by rememberSaveable { mutableStateOf(com.bqsqwad.ai.core.CodronList.Sort.Recent) }
    var listFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var organizing by remember { mutableStateOf<Pair<JSONObject, String>?>(null) }
    // Request handed over from Main Chat after the user tapped "Open workspace".
    var handoff by remember { mutableStateOf(initialPrompt) }
    var startPrompt by remember { mutableStateOf<String?>(null) }
    var autoAskedCreate by remember { mutableStateOf(false) }
    var autoStarting by remember { mutableStateOf(false) }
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
        val req = handoff
        if (req != null && !autoAskedCreate && !loading && pricing?.optBoolean("available", false) == true) {
            autoAskedCreate = true
            if (chatKey == null) { showCreate = true; return@LaunchedEffect }
            // Sent with the BQ-Codron model in Main Chat: continue in this chat's workspace, or start one.
            val linked = CodronHandoff.chatWorkspace(appContext, chatKey)?.let { id -> workspaces.firstOrNull { it.optString("id") == id } }
            if (linked != null) { openWorkspace(linked); return@LaunchedEffect }
            autoStarting = true
            runCatching { client.create(CodronHandoff.suggestName(req), CodronHandoff.guessTemplate(req)) }
                .onSuccess { ws -> CodronHandoff.rememberChatWorkspace(appContext, chatKey, ws.optString("id")); openWorkspace(ws); load() }
                .onFailure { e ->
                    if ((e as? CodronClient.CodronException)?.status == 402) topup = true
                    error = null
                    showCreate = true
                }
            autoStarting = false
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
                IconButton(onClick = { trashOpen = true }) { Icon(Icons.Default.Delete, "Trash") }
                IconButton(onClick = { accountsOpen = true }) { Icon(Icons.Default.Key, "Connected accounts") }
                IconButton(onClick = { load() }) { Icon(Icons.Default.Refresh, "Refresh") }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(16.dp)) {
            Text("Your AI software engineer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Private cloud workspaces where BQ-Codron plans, codes, tests, previews and publishes websites, apps, APIs, games, 3D models and ML models. Your workspaces stay in sync with the website.",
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
                loading || autoStarting -> Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    if (autoStarting) {
                        Spacer(Modifier.height(12.dp))
                        Text("Setting up your workspace — BQ-Codron starts on your request as soon as it's ready…",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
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
                    val folders = remember(workspaces) { com.bqsqwad.ai.core.CodronList.folders(workspaces) }
                    val shown = remember(workspaces, listQuery, listFolder, listSort, pricing) {
                        com.bqsqwad.ai.core.CodronList.filter(workspaces, listQuery, listFolder, listSort) { templateLabel(pricing, it) }
                    }
                    if (workspaces.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = listQuery, onValueChange = { listQuery = it }, singleLine = true,
                                placeholder = { Text("Search workspaces") },
                                leadingIcon = { Icon(Icons.Default.Search, null) },
                                modifier = Modifier.weight(1f),
                            )
                            var sortOpen by remember { mutableStateOf(false) }
                            Box {
                                IconButton(onClick = { sortOpen = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Sort: ${listSort.label}") }
                                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                                    com.bqsqwad.ai.core.CodronList.Sort.entries.forEach { o ->
                                        DropdownMenuItem(
                                            text = { Text((if (o == listSort) "✓ " else "") + o.label) },
                                            onClick = { listSort = o; sortOpen = false },
                                        )
                                    }
                                }
                            }
                        }
                        if (folders.isNotEmpty()) {
                            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                (listOf<String?>(null) + folders + listOf("")).forEach { f ->
                                    FilterChip(
                                        selected = listFolder == f, onClick = { listFolder = f },
                                        label = { Text(when (f) { null -> "All"; "" -> "No folder"; else -> f }) },
                                        leadingIcon = if (!f.isNullOrEmpty()) ({ Icon(Icons.Default.Folder, null, Modifier.size(16.dp)) }) else null,
                                    )
                                }
                            }
                        }
                        if (shown.isEmpty()) Text("No workspaces match. Try another search or folder.",
                            Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                    }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(shown, key = { it.optString("id") }) { ws ->
                            ElevatedCard(Modifier.fillMaxWidth().clickable { openWorkspace(ws) }, shape = RoundedCornerShape(16.dp)) {
                                Row(Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(40.dp)) {
                                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Code, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(ws.optString("name"), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(templateLabel(pricing, ws.optString("template")) + ws.optString("folder").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Spacer(Modifier.height(4.dp))
                                        val st = ws.optString("status")
                                        val (stLabel, stColor) = when (st) {
                                            "ready" -> "Running" to MaterialTheme.colorScheme.primary
                                            "error" -> "Needs attention" to MaterialTheme.colorScheme.error
                                            else -> "Stopped" to MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("● $stLabel", style = MaterialTheme.typography.labelSmall, color = stColor)
                                            val role = CodronRoles.normalize(ws.optString("role"))
                                            if (role != CodronRoles.OWNER) {
                                                Spacer(Modifier.width(8.dp))
                                                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.tertiaryContainer) {
                                                    val via = ws.optString("teamName").takeIf { ws.optString("sharedVia") == "team" && it.isNotBlank() }
                                                    Text(
                                                        (if (via != null) "Team $via" else "Shared") + " · " + CodronRoles.label(role),
                                                        Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (CodronRoles.normalize(ws.optString("role")) == CodronRoles.OWNER) {
                                        var more by remember { mutableStateOf(false) }
                                        Box {
                                            IconButton(onClick = { more = true }) { Icon(Icons.Default.MoreVert, "More") }
                                            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                                                DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                                                    onClick = { more = false; organizing = ws to "name" })
                                                DropdownMenuItem(text = { Text(if (ws.optString("folder").isBlank()) "Move to a folder" else "Change folder") },
                                                    leadingIcon = { Icon(Icons.Default.Folder, null) },
                                                    onClick = { more = false; organizing = ws to "folder" })
                                                DropdownMenuItem(text = { Text("Duplicate") }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                                                    enabled = !creating, onClick = { more = false; confirmCopy = ws })
                                            }
                                        }
                                    }
                                    if (CodronRoles.can(CodronRoles.normalize(ws.optString("role")), "delete"))
                                        IconButton(onClick = { confirmDelete = ws }) { Icon(Icons.Default.DeleteOutline, "Delete workspace") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    organizing?.let { (ws, field) ->
        var value by remember(ws, field) { mutableStateOf(if (field == "name") ws.optString("name") else ws.optString("folder")) }
        val folders = remember(workspaces) { com.bqsqwad.ai.core.CodronList.folders(workspaces) }
        AlertDialog(
            onDismissRequest = { organizing = null },
            title = { Text(if (field == "name") "Rename workspace" else "Move to a folder") },
            text = {
                Column {
                    OutlinedTextField(value = value, onValueChange = { value = it.take(if (field == "name") 80 else 40) }, singleLine = true,
                        label = { Text(if (field == "name") "Name" else "Folder (leave empty for none)") })
                    if (field == "folder" && folders.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            folders.forEach { f -> AssistChip(onClick = { value = f }, label = { Text(f) }) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = field == "folder" || value.isNotBlank(), onClick = {
                    organizing = null
                    scope.launch {
                        runCatching {
                            if (field == "name") client.organize(ws.optString("id"), name = value)
                            else client.organize(ws.optString("id"), folder = value)
                        }.onSuccess { load() }.onFailure { error = it.message ?: "Could not update the workspace." }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { organizing = null }) { Text("Cancel") } },
        )
    }

    confirmCopy?.let { ws ->
        AlertDialog(
            onDismissRequest = { confirmCopy = null },
            title = { Text("Duplicate “${ws.optString("name")}”?") },
            text = { Text("Makes a new workspace with the same template, files and history. Dependencies reinstall in the background. It uses the same credits as creating a workspace.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmCopy = null
                    scope.launch {
                        creating = true
                        runCatching { client.duplicate(ws) }
                            .onSuccess { (copy, _) -> if (copy.has("id")) openWorkspace(copy); load() }
                            .onFailure { e ->
                                if (e.message?.contains("credit", true) == true) topup = true
                                error = e.message ?: "Could not duplicate the workspace."
                            }
                        creating = false
                    }
                }) { Text("Duplicate") }
            },
            dismissButton = { TextButton(onClick = { confirmCopy = null }) { Text("Cancel") } },
        )
    }

    if (trashOpen) CodronTrashDialog(client, onRestored = { load() }) { trashOpen = false }

    confirmDelete?.let { ws ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Move “${ws.optString("name")}” to Trash?") },
            text = { Text("You can restore it with all its files for 30 days from Trash. Its published site goes offline.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch {
                        runCatching { client.action(ws.optString("id"), "delete") }
                            .onSuccess { load() }
                            .onFailure { error = it.message ?: "Could not delete the workspace." }
                    }
                }) { Text("Move to Trash", color = MaterialTheme.colorScheme.error) }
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
                Text("The workspace stops on its own after 10 idle minutes and keeps your files.",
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
    "Chat" to Icons.Default.Forum,
    "Code" to Icons.Default.Code,
    "Terminal" to Icons.Default.Terminal,
    "Preview" to Icons.Default.Visibility,
    "Changes" to Icons.Default.Difference,
    "Publish" to Icons.Default.Public,
    "Versions" to Icons.Default.History,
    "Tools" to Icons.Default.Build,
    "Notifications" to Icons.Default.Notifications,
    "Console" to Icons.Default.Article,
)

/** Tab index for each deep-link name (same names as the website). */
private val CODRON_TAB_INDEX = mapOf(
    "agent" to 0, "code" to 1, "terminal" to 2, "preview" to 3, "changes" to 4,
    "publish" to 5, "versions" to 6, "tools" to 7, "notifications" to 8, "console" to 9,
)
private const val NOTIFICATIONS_TAB = 8
private const val CONSOLE_TAB = 9

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronWorkspaceView(
    client: CodronClient, ws: JSONObject, pricing: JSONObject?,
    onBack: () -> Unit, onAccounts: () -> Unit, onTopUp: () -> Unit,
    initialPrompt: String? = null, onInitialPromptSent: () -> Unit = {},
    initialTab: String? = null,
) {
    val wsId = ws.optString("id")
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(CODRON_TAB_INDEX[initialTab] ?: 0) }
    // A file + line to open in the Code tab (from Problems, Console or Changes).
    var openRequest by remember { mutableStateOf<Pair<String, Int>?>(null) }
    // A request handed to the chat from another tab ("Ask BQ-Codron to fix").
    var askPrompt by remember { mutableStateOf<String?>(null) }
    val openAt: (String, Int) -> Unit = { p, line -> openRequest = p to line; tab = 1 }
    // A15: real taps/typing reset the idle timer; live panels pause when idle.
    var lastInput by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var idle by remember { mutableStateOf(com.bqsqwad.ai.core.CodronIdle.State(com.bqsqwad.ai.core.CodronIdle.Phase.Active, 600)) }
    var waking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) { idle = com.bqsqwad.ai.core.CodronIdle.state(lastInput, System.currentTimeMillis()); delay(1_000) }
    }
    LaunchedEffect(tab) { lastInput = System.currentTimeMillis() }
    val unread = rememberCodronUnread(client, wsId, paused = tab == NOTIFICATIONS_TAB)
    var zipBytes by remember { mutableStateOf<ByteArray?>(null) }
    var zipBusy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var settingsOpen by remember { mutableStateOf(false) }
    var shareOpen by remember { mutableStateOf(false) }
    val role = CodronRoles.normalize(ws.optString("role"))
    if (settingsOpen) CodronSettingsDialog(client, wsId) { settingsOpen = false }
    if (shareOpen) CodronShareDialog(client, wsId, ws.optString("name"), onLeft = onBack) { shareOpen = false }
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
                IconButton(onClick = { shareOpen = true }) { Icon(Icons.Default.GroupAdd, "Share workspace") }
                if (CodronRoles.can(role, "settings"))
                    IconButton(onClick = { settingsOpen = true }) { Icon(Icons.Default.Settings, "Project settings") }
                if (role == CodronRoles.OWNER)
                    IconButton(onClick = onAccounts) { Icon(Icons.Default.Key, "Connected accounts") }
                if (CodronRoles.can(role, "run"))
                    IconButton(onClick = {
                        scope.launch { runCatching { client.action(wsId, "stop") }; onBack() }
                    }) { Icon(Icons.Default.PowerSettingsNew, "Pause workspace") }
                if (CodronRoles.can(role, "publish"))
                    Button(onClick = { tab = 5 }, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.padding(end = 6.dp)) {
                        Icon(Icons.Default.RocketLaunch, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Publish")
                    }
            },
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        lastInput = System.currentTimeMillis()
                    }
                }
            },
        ) {
            if (idle.phase != com.bqsqwad.ai.core.CodronIdle.Phase.Active) {
                val warning = idle.phase == com.bqsqwad.ai.core.CodronIdle.Phase.Warning
                Surface(color = if (warning) Color(0x1FF5A524) else MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Coffee, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (warning) "Still there? This workspace pauses in ${com.bqsqwad.ai.core.CodronIdle.countdown(idle.secondsLeft)} to save your credits. Your files stay safe."
                            else "Nobody has used this workspace for a while, so it may have paused to save your credits. Your files are safe.",
                            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(enabled = !waking, onClick = {
                            scope.launch {
                                waking = true
                                runCatching { client.keepAlive(wsId) }
                                    .onSuccess { lastInput = System.currentTimeMillis() }
                                    .onFailure { notice = it.message ?: "Could not wake the workspace. Try again." }
                                waking = false
                            }
                        }) { Text(if (waking) "Waking…" else if (warning) "Keep working" else "Resume") }
                    }
                }
            }
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                CODRON_TABS.forEachIndexed { i, (label, icon) ->
                    Tab(
                        selected = tab == i, onClick = { tab = i },
                        text = { Text(label) },
                        icon = {
                            if (i == NOTIFICATIONS_TAB && unread.intValue > 0)
                                BadgedBox(badge = { Badge { Text(if (unread.intValue > 99) "99+" else unread.intValue.toString()) } }) {
                                    Icon(icon, "Notifications, ${unread.intValue} unread", Modifier.size(18.dp))
                                }
                            else Icon(icon, null, Modifier.size(18.dp))
                        },
                    )
                }
            }
            notice?.let {
                Text(it, Modifier.fillMaxWidth().padding(8.dp).clickable { notice = null }, style = MaterialTheme.typography.bodySmall)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> CodronAgentPane(client, wsId, pricing, onTopUp, askPrompt ?: initialPrompt,
                        { if (askPrompt != null) askPrompt = null else onInitialPromptSent() }, ws.optString("template"),
                        readOnly = !CodronRoles.can(role, "chat"))
                    1 -> CodronFilesPane(client, wsId, canEdit = com.bqsqwad.ai.core.CodronFilePolicy.USERS_CAN_EDIT_FILES && CodronRoles.can(role, "edit"), role = role, openRequest = openRequest) { openRequest = null }
                    2 -> CodronTerminalPane(client, wsId, onAskChat = { tab = 0 })
                    3 -> CodronPreviewPane(client, wsId) { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
                    4 -> CodronChangesReviewPane(client, wsId, canEdit = CodronRoles.can(role, "edit")) { p -> openAt(p, 0) }
                    6 -> CodronVersionsPane(client, wsId) { notice = "Files restored. Open the Code tab to see them." }
                    7 -> CodronToolsPane(
                        client, wsId,
                        openUrl = { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                        onOpenProblem = openAt,
                    )
                    CONSOLE_TAB -> CodronConsolePane(client, wsId, paused = idle.phase == com.bqsqwad.ai.core.CodronIdle.Phase.Idle, onOpen = openAt)
                    NOTIFICATIONS_TAB -> CodronNotificationsPane(client, wsId) { unread.intValue = it }
                    else -> CodronPublishPane(
                        client, wsId,
                        openUrl = { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                        shareUrl = { url ->
                            runCatching {
                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), "Share link"))
                            }
                        },
                        canPublish = CodronRoles.can(role, "publish"),
                        onAsk = { text -> askPrompt = text; tab = 0 },
                    )
                }
                // A50: first-run tour; each step opens its tab.
                CodronTourCard(CodronRoles.can(role, "chat"), onTab = { name -> CODRON_TAB_INDEX[name]?.let { tab = it } },
                    modifier = Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronAgentPane(
    client: CodronClient, wsId: String, pricing: JSONObject?, onTopUp: () -> Unit,
    initialPrompt: String? = null, onInitialPromptSent: () -> Unit = {},
    template: String = "",
    readOnly: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var history by remember { mutableStateOf(JSONArray()) }
    var session by remember { mutableStateOf<JSONObject?>(null) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var liveText by remember { mutableStateOf("") }
    var liveTools by remember { mutableStateOf<List<LiveTool>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var autopilot by remember { mutableStateOf(false) }
    var autopilotSheet by remember { mutableStateOf(false) }
    var planMode by rememberSaveable(wsId) { mutableStateOf(false) }
    var images by remember { mutableStateOf<List<CodronImage>>(emptyList()) }
    var docs by remember { mutableStateOf<List<CodronDoc>>(emptyList()) }
    val pickDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val (doc, problem) = loadCodronDoc(context, uri)
            if (doc == null) error = problem ?: "That file couldn't be used."
            else docs = (docs + doc).take(com.bqsqwad.ai.core.CodronUploads.MAX_FILES)
        }
    }
    var hours by remember { mutableIntStateOf(10) }
    var maxCredits by remember { mutableStateOf("") }
    var lastContinue by remember { mutableLongStateOf(0L) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val listState = rememberLazyListState()
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            val img = loadCodronImage(context, uri)
            if (img == null) error = "That image couldn't be used. Try a smaller PNG or JPG."
            else images = (images + img).take(3)
        }
    }

    suspend fun refresh(includeMessages: Boolean = true, action: String = "get"): JSONObject? = runCatching {
        val r = client.session(wsId, action, includeMessages)
        session = r.optJSONObject("session")
        val mj = r.optString("messagesJson")
        if (includeMessages && mj.isNotBlank()) history = JSONArray(mj)
        r
    }.getOrNull()

    fun send(text: String, modeOverride: String? = null) {
        val t0 = text.trim().ifEmpty {
            when { images.isNotEmpty() -> "Use this image as a guide."; docs.isNotEmpty() -> "Take a look at the attached files."; else -> "" }
        }
        if (t0.isEmpty() || busy) return
        val sendImages = images.map { it.mime to it.base64 }
        val sendDocs = docs
        val mode = modeOverride ?: if (planMode) "plan" else "build"
        input = ""; images = emptyList(); docs = emptyList(); error = null; busy = true; liveText = ""; liveTools = emptyList()
        job = scope.launch {
            try {
                // A11: save attached files into uploads/ first, then tell the agent where they are.
                val saved = sendDocs.map { d -> client.upload(wsId, d.name, d.mime, d.base64) }
                val t = t0 + com.bqsqwad.ai.core.CodronUploads.describe(saved)
                client.runAgent(wsId, history, t, autopilot, hours, maxCredits.toDoubleOrNull() ?: 0.0, mode = mode, images = sendImages) { ev ->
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
                    409 -> { error = if (e.code == "AUTOPILOT_STOPPED") e.message else null }
                    else -> { error = e.message?.takeIf { it.isNotBlank() } ?: "BQ-Codron could not respond. Please try again." }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                error = "Stopped. Your progress is saved."
            } catch (e: Exception) {
                error = "Connection lost. Your task state is saved — press Continue to resume."
            } finally {
                withContext(kotlinx.coroutines.NonCancellable) {
                    delay(2500) // let the server save the segment
                    refresh()
                }
                busy = false; liveText = ""; liveTools = emptyList(); job = null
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
            if (readOnly) error = "You have view access here, so BQ-Codron can't start that request in this workspace."
            else send(first)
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
                send(CodronClient.AUTOPILOT_CONTINUE, "build")
                break
            }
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
    val suggestions = remember(session) {
        val arr = session?.optJSONArray("suggestions") ?: JSONArray()
        (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }.take(4)
    }

    if (autopilotSheet) AlertDialog(
        onDismissRequest = { autopilotSheet = false },
        title = { Text("Autopilot") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("BQ-Codron keeps working through the whole plan on its own, even when you close the app, until it's finished or a limit is reached.",
                    style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = autopilot, onCheckedChange = { autopilot = it }); Spacer(Modifier.width(8.dp)); Text(if (autopilot) "On" else "Off")
                }
                if (autopilot) {
                    Text("Work for up to", style = MaterialTheme.typography.labelMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 4, 6, 10, 16, 24).forEach { h -> FilterChip(selected = hours == h, onClick = { hours = h }, label = { Text("$h h") }) }
                    }
                    OutlinedTextField(maxCredits, { maxCredits = it.filter { c -> c.isDigit() || c == '.' } }, singleLine = true,
                        label = { Text("Your spending limit (optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            }
        },
        confirmButton = { TextButton(onClick = { autopilotSheet = false }) { Text("Done") } },
    )

    Column(Modifier.fillMaxSize()) {
        session?.let { s -> CodronTaskCard(s, busy,
            onStop = { scope.launch { refresh(false, "stop"); autopilot = false } },
            onContinue = { scope.launch { refresh(false, "resume"); autopilot = true; send(CodronClient.AUTOPILOT_CONTINUE, "build") } },
            onTopUp = onTopUp) }

        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), state = listState,
            verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (messages.isEmpty() && !busy) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(56.dp)) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary) }
                    }
                    Text("What would you like to build?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Describe it in your own words. BQ-Codron builds it, checks it works and shows you a live preview. Publishing only happens when you tap Publish.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    codronStarterSuggestions(template).forEach { s ->
                        OutlinedCard(onClick = { send(s) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                            Text(s, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            items(messages, key = { it.optString("id") + it.hashCode() }) { m -> CodronMessage(m) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (busy) {
                        CodronActivityGroup(liveTools.map { CodronStep(it.name, it.detail, if (!it.done) null else !it.failed) }, live = true)
                        if (liveText.isNotBlank()) MarkdownText(liveText)
                        if (liveTools.isEmpty() && liveText.isBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                            BqSqwadLoadingIndicator(Modifier.size(22.dp)); Spacer(Modifier.width(8.dp))
                            Text("BQ-Codron is thinking…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    val secret = session?.optJSONObject("pendingSecret")
                    if (secret != null && !busy) {
                        CodronSecretRequestCard(client, wsId, secret.optString("name"), secret.optString("reason")) { n ->
                            send("I added $n. Continue.", "build")
                        }
                    }
                    if (session?.optBoolean("planPending") == true && !busy) {
                        CodronPlanReadyCard(enabled = !busy) { planMode = false; send(CodronClient.BUILD_APPROVED, "build") }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    if (!busy && messages.isNotEmpty() && session?.optBoolean("planPending") != true) {
                        CodronSuggestionChips(suggestions.ifEmpty { CODRON_DEFAULT_FOLLOW_UPS }, enabled = !busy) { send(it) }
                    }
                }
            }
        }

        if (readOnly) Surface(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Text("You have view access. Ask the owner for Editor access to give BQ-Codron tasks here.",
                Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp).imePadding()) {
            CodronComposer(
                value = input, onValueChange = { input = it }, busy = busy,
                planMode = planMode, onPlanModeChange = { planMode = it },
                autopilot = autopilot, onAutopilotClick = { autopilotSheet = true },
                images = images, onAttach = { pickImage.launch("image/*") },
                onRemoveImage = { i -> images = images.filterIndexed { idx, _ -> idx != i } },
                docs = docs,
                onAttachFile = { pickDoc.launch(arrayOf("application/pdf", "application/zip", "application/x-zip-compressed", "text/*", "application/json", "application/octet-stream")) },
                onRemoveDoc = { i -> docs = docs.filterIndexed { idx, _ -> idx != i } },
                onSend = { send(input) },
                onStop = { job?.cancel(); scope.launch { refresh(false, "stop") } },
            )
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodronMessage(m: JSONObject) {
    val role = m.optString("role")
    val parts = m.optJSONArray("parts") ?: JSONArray()
    val list = (0 until parts.length()).mapNotNull { parts.optJSONObject(it) }
    val firstText = list.firstOrNull { it.optString("type") == "text" }?.optString("text").orEmpty()
    if (role == "user" && firstText.startsWith("[autopilot]")) {
        Text("⚡ Autopilot continued", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    if (role == "user") {
        val imageCount = list.count { it.optString("type") == "file" } + list.count { it.optString("text") == "[An image was attached here]" }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp), color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.widthIn(max = 320.dp)) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    if (imageCount > 0) Text("🖼 " + if (imageCount == 1) "1 image" else "$imageCount images", style = MaterialTheme.typography.labelSmall)
                    val text = when {
                        firstText == CodronClient.BUILD_APPROVED -> "Build it"
                        firstText == "[An image was attached here]" -> list.lastOrNull { it.optString("type") == "text" }?.optString("text").orEmpty()
                        else -> firstText
                    }
                    if (text.isNotBlank()) Text(text, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
        return
    }
    // Assistant: text blocks with consecutive steps grouped into one plain-language activity card.
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        var run = mutableListOf<CodronStep>()
        val blocks = mutableListOf<Any>()
        for (p in list) {
            val type = p.optString("type")
            when {
                type.startsWith("tool-") -> {
                    val name = type.removePrefix("tool-")
                    run.add(CodronStep(name, codronStepDetail(name, p.optJSONObject("input") ?: JSONObject()), p.optString("state") != "output-error"))
                }
                type == "text" && p.optString("text").isNotBlank() -> {
                    if (run.isNotEmpty()) { blocks.add(run.toList()); run = mutableListOf() }
                    blocks.add(p.optString("text"))
                }
            }
        }
        if (run.isNotEmpty()) blocks.add(run.toList())
        blocks.forEach { b ->
            @Suppress("UNCHECKED_CAST")
            when (b) {
                is String -> MarkdownText(b)
                is List<*> -> CodronActivityGroup(b as List<CodronStep>, live = false)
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
            Text("You use your own account with this service.",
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
private fun CodronFilesPane(
    client: CodronClient, wsId: String, canEdit: Boolean = true, role: String = "owner",
    openRequest: Pair<String, Int>? = null, onOpenHandled: () -> Unit = {},
) {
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
    var query by remember { mutableStateOf("") }
    var matchCase by remember { mutableStateOf(false) }
    var hits by remember { mutableStateOf<List<JSONObject>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(androidx.compose.ui.text.TextRange.Zero) }
    var saveState by remember { mutableStateOf("") }
    val editorFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var jumpNonce by remember { mutableStateOf(0) }
    fun openFile(p: String, line: Int = 0) = scope.launch {
        busy = true
        runCatching { client.action(wsId, "read", JSONObject().put("path", p)).optString("content") }
            .onSuccess {
                content = it; dirty = false; msg = null; saveState = ""; openPath = p
                // Select the matched line so the editor scrolls to it.
                val r = if (line > 0) CodronEditorText.lineRange(it, line) else 0 until 0
                selection = androidx.compose.ui.text.TextRange(r.first, r.last + 1)
                if (line > 0) jumpNonce++
            }.onFailure { msg = it.message }
        busy = false
    }
    // Autosave shortly after typing stops (editors and above only; the server checks again).
    LaunchedEffect(content, dirty, openPath) {
        val p = openPath
        if (!dirty || p == null || !canEdit) return@LaunchedEffect
        delay(CodronEditorText.AUTOSAVE_DELAY_MS)
        val text = content
        saveState = "Saving…"
        runCatching { client.action(wsId, "write", JSONObject().put("path", p).put("content", text)) }
            .onSuccess { if (content == text) dirty = false; saveState = "All changes saved" }
            .onFailure { saveState = "Couldn't save automatically. Tap Save." }
    }
    LaunchedEffect(jumpNonce) { if (jumpNonce > 0) runCatching { editorFocus.requestFocus() } }
    // Open a file at a line when another tab asks for it (Problems, Console, Changes).
    LaunchedEffect(openRequest) {
        val req = openRequest ?: return@LaunchedEffect
        openFile(req.first, req.second)
        onOpenHandled()
    }
    fun search() = scope.launch {
        if (query.isBlank()) return@launch
        searching = true; msg = null
        runCatching { client.searchCode(wsId, query, matchCase) }
            .onSuccess { r -> val a = r.optJSONArray("hits") ?: JSONArray(); hits = (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
            .onFailure { msg = it.message ?: "Search failed. Try again." }
        searching = false
    }
    val path = openPath
    if (path != null) {
        Column(Modifier.fillMaxSize().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { openPath = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to files") }
                Text(path, Modifier.weight(1f), fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!canEdit) Text("Read-only", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (canEdit) TextButton(enabled = dirty && !busy, onClick = {
                    scope.launch {
                        busy = true
                        runCatching { client.action(wsId, "write", JSONObject().put("path", path).put("content", content)) }
                            .onSuccess { dirty = false; saveState = "All changes saved" }.onFailure { msg = it.message }
                        busy = false
                    }
                }) { Text("Save") }
            }
            val status = msg ?: saveState.ifBlank { if (dirty) "Unsaved" else "" }
            if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = androidx.compose.ui.text.input.TextFieldValue(content, selection),
                onValueChange = { v ->
                    if (v.text != content) { content = v.text; dirty = true }
                    selection = v.selection
                },
                modifier = Modifier.fillMaxWidth().weight(1f).focusRequester(editorFocus),
                readOnly = !canEdit,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            CodronFileComments(client, wsId, path, role) { line ->
                val r = CodronEditorText.lineRange(content, line)
                selection = androidx.compose.ui.text.TextRange(r.first, r.last + 1)
                jumpNonce++
            }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Files", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            IconButton(onClick = { loadTree() }) { Icon(Icons.Default.Refresh, "Refresh") }
        }
        OutlinedTextField(
            query, { query = it.take(200) }, Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            placeholder = { Text("Find in files") }, singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                Row {
                    IconButton(onClick = { matchCase = !matchCase }) {
                        Text("Aa", fontWeight = if (matchCase) FontWeight.Bold else FontWeight.Normal,
                            color = if (matchCase) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (hits != null) IconButton(onClick = { hits = null; query = "" }) { Icon(Icons.Default.Close, "Clear search") }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { search() }),
        )
        if (searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp))
        msg?.let { Text(it, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelSmall) }
        val found = hits
        if (found != null) {
            val files = found.groupBy { it.optString("path") }
            Text(if (found.isEmpty()) "No matches." else "${found.size} matches in ${files.size} files",
                Modifier.padding(8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.fillMaxSize()) {
                files.forEach { (file, list) ->
                    item(key = "f:$file") {
                        Text(file, Modifier.padding(start = 12.dp, top = 8.dp), fontWeight = FontWeight.Medium, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    items(list, key = { "h:$file:${it.optInt("line")}" }) { h ->
                        Row(Modifier.fillMaxWidth().clickable { openFile(file, h.optInt("line")) }.padding(horizontal = 12.dp, vertical = 4.dp)) {
                            Text("${h.optInt("line")}", Modifier.width(36.dp), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(h.optString("text"), fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(entries, key = { it.optString("path") }) { e ->
                val p = e.optString("path")
                val dir = e.optBoolean("dir")
                val depth = p.count { it == '/' }
                Row(Modifier.fillMaxWidth().clickable(enabled = !dir) { openFile(p) }.padding(start = (12 + depth * 14).dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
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
private fun CodronTerminalPane(client: CodronClient, wsId: String, onAskChat: () -> Unit = {}) {
    val canRun = com.bqsqwad.ai.core.CodronFilePolicy.USERS_CAN_EDIT_FILES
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
        if (!canRun) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = !busy, onClick = {
                scope.launch {
                    busy = true
                    runCatching { client.action(wsId, "setup_log") }
                        .onSuccess { r -> log = r.optString("log", r.optString("output")).ifBlank { "Nothing in the setup log yet." } }
                        .onFailure { log = it.message ?: "Could not load the setup log. Try again." }
                    busy = false
                }
            }) { Text("Setup log") }
            TextButton(onClick = onAskChat) { Text("Ask BQ-Codron in Chat") }
        }
        Text(log.ifBlank { if (canRun) "Run shell commands in your workspace." else "BQ-Codron runs every command for you. Tap Setup log to see what it did, or ask in Chat." }, Modifier.weight(1f).fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)).padding(8.dp).verticalScroll(scroll),
            fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        if (canRun) Row(verticalAlignment = Alignment.CenterVertically) {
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
    var device by remember { mutableStateOf("phone") }
    var shot by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var shotBusy by remember { mutableStateOf(false) }
    var shotNote by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("See your app", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("Open a private live link, or take a quick look at how it appears on a phone, tablet or desktop.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.width(110.dp), label = { Text("Port") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Button(enabled = !busy, onClick = {
                scope.launch {
                    busy = true; err = null
                    runCatching { client.previewWithRetry(wsId, port.toIntOrNull() ?: 5173) }
                        .onSuccess { url = it; if (it.isNotBlank()) openUrl(it) }.onFailure { err = it.message }
                    busy = false
                }
            }) {
                if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp)); Text("Open live preview")
            }
        }
        url?.let { u -> TextButton(onClick = { openUrl(u) }) { Text("Open again", maxLines = 1) } }
        err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        HorizontalDivider()
        Text("Quick look", style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val opts = listOf("phone" to "Phone", "tablet" to "Tablet", "desktop" to "Desktop")
            opts.forEachIndexed { i, (id, label) ->
                SegmentedButton(selected = device == id, onClick = { device = id }, shape = SegmentedButtonDefaults.itemShape(i, opts.size)) { Text(label) }
            }
        }
        OutlinedButton(enabled = !shotBusy, onClick = {
            scope.launch {
                shotBusy = true; shotNote = null
                runCatching { client.screenshot(wsId, device, port.toIntOrNull()) }
                    .onSuccess { r ->
                        val b64 = r.optString("image").substringAfter("base64,", "")
                        shot = runCatching {
                            val bytes = Base64.decode(b64, Base64.DEFAULT)
                            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        }.getOrNull()
                        val errs = r.optJSONArray("errors")
                        shotNote = if (errs != null && errs.length() > 0) "The page reported ${errs.length()} problem(s). Ask BQ-Codron to “check everything works and fix any problems”." else null
                        if (shot == null) shotNote = "Couldn't show the picture. Make sure the app is running, then try again."
                    }
                    .onFailure { shotNote = it.message ?: "Couldn't take a look right now. Make sure the app is running." }
                shotBusy = false
            }
        }) {
            if (shotBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.Default.PhotoCamera, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp)); Text(if (shotBusy) "Taking a look…" else "Take a look")
        }
        shotNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        shot?.let { bmp ->
            Surface(shape = RoundedCornerShape(if (device == "phone") 28.dp else 12.dp), tonalElevation = 2.dp, shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth(if (device == "phone") 0.7f else 1f).align(Alignment.CenterHorizontally)) {
                androidx.compose.foundation.Image(bmp.asImageBitmap(), "How your app looks on $device", Modifier.fillMaxWidth(),
                    contentScale = androidx.compose.ui.layout.ContentScale.FillWidth)
            }
        }
    }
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
    client: CodronClient, wsId: String,
    openUrl: (String) -> Unit, shareUrl: (String) -> Unit,
    canPublish: Boolean = true, onAsk: (String) -> Unit = {},
) {
    var refreshKey by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var site by remember { mutableStateOf<JSONObject?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var slug by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var confirmUnpublish by remember { mutableStateOf(false) }
    var confirmRollback by remember { mutableStateOf<Int?>(null) }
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
                        val live = s.optInt("liveVersion", s.optInt("version"))
                        Text("● Live · version $live · ${s.optInt("files")} files", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                        if (live < s.optInt("version"))
                            Text("Earlier version (newest is ${s.optInt("version")})", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary)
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
        site?.let { s ->
            CodronSiteShareCard(s.optString("url"), s.optJSONObject("seo")?.optString("title")?.ifEmpty { null } ?: s.optString("title"), openUrl, shareUrl)
            CodronSiteVisitorsCard(client, wsId, refreshKey)
            CodronSiteErrorsCard(client, wsId, canPublish, refreshKey, onAsk)
            CodronSiteSeoCard(client, wsId, s.optJSONObject("seo"), canPublish) { updated ->
                if (updated.has("slug")) site = updated
                refreshKey++
            }
        }
        val hist = site?.optJSONArray("history")
        if (site != null && hist != null && hist.length() > 0) {
            val live = site!!.optInt("liveVersion", site!!.optInt("version"))
            ElevatedCard(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.History, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("Published versions", fontWeight = FontWeight.SemiBold)
                    }
                    Text("Something went wrong after an update? Put an earlier version back live in one tap.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    for (i in 0 until hist.length()) {
                        val v = hist.optJSONObject(i) ?: continue
                        val n = v.optInt("version")
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (n == live) "v$n · Live" else "v$n", fontWeight = FontWeight.Medium,
                                    color = if (n == live) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                Text("${v.optString("publishedAt").take(16).replace('T', ' ')} · ${v.optInt("files")} files",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (n != live) OutlinedButton(enabled = !busy, onClick = { confirmRollback = n }) {
                                Icon(Icons.Default.Restore, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Make live")
                            }
                        }
                    }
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
        Text("Up to 15 MB. Published pages run in a secure sandbox, separate from your BQ Sqwad AI account.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    confirmRollback?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmRollback = null },
            title = { Text("Put version $target back live?") },
            text = { Text("Visitors will see it right away. You can switch back at any time.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRollback = null
                    scope.launch {
                        busy = true; err = null
                        runCatching { client.siteRollback(wsId, target) }
                            .onSuccess { site = it }
                            .onFailure { err = it.message ?: "Could not switch versions. Try again." }
                        busy = false
                    }
                }) { Text("Make live") }
            },
            dismissButton = { TextButton(onClick = { confirmRollback = null }) { Text("Cancel") } },
        )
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

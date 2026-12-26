package com.bqsqwad.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bqsqwad.ai.core.CodronClient
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * BQ-Codron Versions and Tools tabs for Android. Same actions, results and
 * wording as the website's Versions and Tools panels (/codron).
 */

private data class CodronVersion(val version: Int, val sha: String, val createdAt: String, val label: String)

private fun parseVersions(arr: JSONArray): List<CodronVersion> =
    (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val v = o.optInt("version")
        if (v <= 0) null else CodronVersion(v, o.optString("sha"), o.optString("createdAt"), o.optString("label", "Checkpoint"))
    }.distinctBy { it.version }

private fun relativeTime(iso: String): String {
    val t = runCatching { java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull() ?: return ""
    val mins = ((System.currentTimeMillis() - t) / 60_000L).coerceAtLeast(0)
    return when {
        mins < 1 -> "just now"
        mins < 60 -> "$mins min ago"
        mins < 1440 -> "${mins / 60} h ago"
        else -> "${mins / 1440} d ago"
    }
}

@Composable
internal fun CodronVersionsPane(client: CodronClient, wsId: String, onRestored: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<CodronVersion>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var label by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<Int?>(null) } // 0 = saving, n = restoring vn
    var notice by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Int?>(null) }

    suspend fun load() {
        loading = true; error = null
        runCatching { parseVersions(client.checkpoints(wsId)) }
            .onSuccess { list = it }
            .onFailure { error = it.message ?: "Could not load versions." }
        loading = false
    }
    LaunchedEffect(wsId) { load() }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ElevatedCard(shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Versions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                Text(
                    "Save a snapshot before big changes. BQ-Codron also saves versions on its own before risky work.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    label, { label = it.take(120) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text("What changed? (optional)") },
                )
                Button(enabled = busy == null, modifier = Modifier.fillMaxWidth(), onClick = {
                    scope.launch {
                        busy = 0
                        runCatching { client.saveCheckpoint(wsId, label.trim().ifBlank { "Saved by you" }) }
                            .onSuccess { notice = "Saved version v${it.optInt("version")}"; label = ""; load() }
                            .onFailure { notice = it.message ?: "Could not save a version." }
                        busy = null
                    }
                }) {
                    if (busy == 0) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    else Icon(Icons.Default.Save, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp)); Text("Save version")
                }
            }
        }
        notice?.let { CodronNotice(it) { notice = null } }
        when {
            loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
                Text("Loading versions…", style = MaterialTheme.typography.bodySmall)
            }
            error != null -> Column {
                Text(error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { scope.launch { load() } }) { Text("Try again") }
            }
            list.isEmpty() -> Text(
                "No versions yet. Save one to be able to go back later.",
                Modifier.fillMaxWidth().padding(24.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                items(list, key = { it.version }) { v ->
                    OutlinedCard(shape = RoundedCornerShape(12.dp)) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            AssistChip(onClick = {}, label = { Text("v${v.version}") })
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(v.label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                Text(
                                    listOf(relativeTime(v.createdAt), v.sha).filter { it.isNotBlank() }.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(enabled = busy == null, onClick = { confirm = v.version }) {
                                if (busy == v.version) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Default.Restore, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp)); Text("Restore")
                            }
                        }
                    }
                }
            }
        }
    }
    confirm?.let { v ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Restore v$v?") },
            text = { Text("Every file goes back to this version. Your current files are saved as a new version first, so you can undo this.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    scope.launch {
                        busy = v
                        runCatching { client.restoreCheckpoint(wsId, v) }
                            .onSuccess { notice = "Restored v$v"; onRestored(); load() }
                            .onFailure { notice = it.message ?: "Could not restore that version." }
                        busy = null
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CodronNotice(text: String, onDismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(10.dp), onClick = onDismiss) {
        Text(text, Modifier.fillMaxWidth().padding(10.dp), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ToolCard(icon: ImageVector, title: String, hint: String, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@Composable
private fun OutputBox(text: String) {
    if (text.isBlank()) return
    Text(
        text.takeLast(4000),
        Modifier.fillMaxWidth().heightIn(max = 220.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
            .verticalScroll(rememberScrollState()).padding(8.dp),
        fontFamily = FontFamily.Monospace, fontSize = 11.sp,
    )
}

@Composable
private fun ScoreBadge(label: String, value: Int) {
    val color = when {
        value >= 90 -> Color(0xFF10B981)
        value >= 50 -> Color(0xFFF59E0B)
        else -> Color(0xFFEF4444)
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = { value / 100f }, modifier = Modifier.size(52.dp), color = color, strokeWidth = 5.dp,
                trackColor = MaterialTheme.colorScheme.surfaceVariant)
            Text("$value", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun BusyIcon(active: Boolean, icon: ImageVector) {
    if (active) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
    else Icon(icon, null, Modifier.size(18.dp))
}

@Composable
internal fun CodronToolsPane(
    client: CodronClient, wsId: String, openUrl: (String) -> Unit,
    onOpenProblem: ((String, Int) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("") }
    var tests by remember { mutableStateOf<JSONObject?>(null) }
    var fix by remember { mutableStateOf(true) }
    var lint by remember { mutableStateOf<JSONObject?>(null) }
    var audit by remember { mutableStateOf<JSONObject?>(null) }
    var pkgs by remember { mutableStateOf("") }
    var dev by remember { mutableStateOf(false) }
    var install by remember { mutableStateOf<JSONObject?>(null) }
    var repo by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("main") }
    var message by remember { mutableStateOf("") }
    var confirmPush by remember { mutableStateOf(false) }
    var pushedUrl by remember { mutableStateOf<String?>(null) }

    fun run(key: String, block: suspend () -> Unit) {
        if (busy != null) return
        scope.launch {
            busy = key
            runCatching { block() }.onFailure { notice = it.message ?: "That did not work. Please try again." }
            busy = null
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        notice?.let { CodronNotice(it) { notice = null } }

        if (onOpenProblem != null) CodronProblemsCard(client, wsId, onOpenProblem)

        ToolCard(Icons.Default.Science, "Run tests", "Finds your test runner (vitest, jest, pytest, gradle, cargo, go) and runs it.") {
            OutlinedTextField(filter, { filter = it.take(120) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("Only this file or name (optional)") })
            Button(enabled = busy == null, modifier = Modifier.fillMaxWidth(), onClick = { run("tests") { tests = client.runTests(wsId, filter) } }) {
                BusyIcon(busy == "tests", Icons.Default.Science); Spacer(Modifier.width(8.dp)); Text("Run tests")
            }
            tests?.let { t ->
                if (t.optBoolean("noTests")) {
                    Text("No tests found yet. Ask BQ-Codron to add some.", style = MaterialTheme.typography.bodySmall)
                } else {
                    val ok = t.optBoolean("passed")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (ok) Icons.Default.CheckCircle else Icons.Default.Cancel, null,
                            tint = if (ok) Color(0xFF10B981) else MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (ok) "All tests passed" else "Some tests failed", fontWeight = FontWeight.Medium)
                    }
                    Text("${t.optString("runner")} · ${t.optInt("passedCount")} passed · ${t.optInt("failedCount")} failed",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val failures = t.optJSONArray("failures") ?: JSONArray()
                    for (i in 0 until minOf(failures.length(), 8)) {
                        Text("• " + failures.optString(i), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                    }
                    OutputBox(t.optString("tail"))
                }
            }
        }

        ToolCard(Icons.Default.AutoFixHigh, "Lint & auto-fix", "Runs eslint, prettier, ruff or ktlint and fixes what can be fixed automatically.") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = fix, onCheckedChange = { fix = it }); Spacer(Modifier.width(8.dp)); Text("Apply fixes")
            }
            Button(enabled = busy == null, modifier = Modifier.fillMaxWidth(), onClick = { run("lint") { lint = client.lint(wsId, fix) } }) {
                BusyIcon(busy == "lint", Icons.Default.AutoFixHigh); Spacer(Modifier.width(8.dp)); Text(if (fix) "Fix code" else "Check code")
            }
            lint?.let { l ->
                Text(if (l.optBoolean("clean")) "Code looks clean" else "A few issues need a manual fix", fontWeight = FontWeight.Medium)
                OutputBox(l.optString("output"))
            }
        }

        ToolCard(Icons.Default.Speed, "Site quality check", "Scores the built page for performance, accessibility, SEO and best practices.") {
            Button(enabled = busy == null, modifier = Modifier.fillMaxWidth(), onClick = { run("audit") { audit = client.audit(wsId) } }) {
                BusyIcon(busy == "audit", Icons.Default.Speed); Spacer(Modifier.width(8.dp)); Text("Check site")
            }
            audit?.let { a ->
                val s = a.optJSONObject("score") ?: JSONObject()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ScoreBadge("Speed", s.optInt("performance"))
                    ScoreBadge("Access", s.optInt("accessibility"))
                    ScoreBadge("SEO", s.optInt("seo"))
                    ScoreBadge("Best", s.optInt("best-practice"))
                }
                val findings = a.optJSONArray("findings") ?: JSONArray()
                if (findings.length() == 0) Text("No issues found. Nice work.", color = Color(0xFF10B981))
                for (i in 0 until minOf(findings.length(), 12)) {
                    val f = findings.optJSONObject(i) ?: continue
                    val high = f.optString("severity") == "high"
                    Row(verticalAlignment = Alignment.Top) {
                        Box(Modifier.padding(top = 6.dp).size(8.dp).background(if (high) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary, CircleShape))
                        Spacer(Modifier.width(8.dp))
                        Text(f.optString("message"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        ToolCard(Icons.Default.Inventory2, "Install packages", "Uses the project's own package manager and saves the dependency.") {
            OutlinedTextField(pkgs, { pkgs = it.take(400) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("Packages, e.g. zod date-fns") })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = dev, onCheckedChange = { dev = it }); Spacer(Modifier.width(8.dp)); Text("Development only")
            }
            Button(enabled = busy == null && pkgs.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
                run("install") {
                    val r = client.install(wsId, pkgs.trim().split(Regex("[\\s,]+")).filter { it.isNotBlank() }, dev)
                    install = r
                    if (r.optBoolean("ok")) { notice = "Packages installed"; pkgs = "" }
                }
            }) { BusyIcon(busy == "install", Icons.Default.Inventory2); Spacer(Modifier.width(8.dp)); Text("Install") }
            install?.let { OutputBox((if (it.optBoolean("ok")) "Installed" else "Install failed") + " with " + it.optString("manager") + "\n" + it.optString("output")) }
        }

        CodronGitSyncCard(client, wsId, openUrl) { notice = it }

        ToolCard(Icons.Default.CloudSync, "GitHub", "Import a repository or push your work, using your own connected GitHub account.") {
            OutlinedTextField(repo, { repo = it.take(200) }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("owner/repository") })
            OutlinedTextField(branch, { branch = it.take(100) }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("Branch") })
            OutlinedTextField(message, { message = it.take(200) }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("Commit message (for push)") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = busy == null && repo.isNotBlank(), modifier = Modifier.weight(1f), onClick = {
                    run("import") { client.githubImport(wsId, repo, branch); notice = "Repository imported" }
                }) {
                    if (busy == "import") CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.Default.CloudDownload, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp)); Text("Import")
                }
                Button(enabled = busy == null && repo.isNotBlank(), modifier = Modifier.weight(1f), onClick = { confirmPush = true }) {
                    BusyIcon(busy == "push", Icons.Default.CloudUpload); Spacer(Modifier.width(6.dp)); Text("Push")
                }
            }
            pushedUrl?.let { url -> TextButton(onClick = { openUrl(url) }) { Text("Open on GitHub") } }
        }
    }
    if (confirmPush) AlertDialog(
        onDismissRequest = { confirmPush = false },
        title = { Text("Push to GitHub?") },
        text = { Text("All changes are committed and pushed to ${repo.trim()} (${branch.trim().ifBlank { "main" }}).") },
        confirmButton = {
            TextButton(onClick = {
                confirmPush = false
                run("push") { pushedUrl = client.githubPush(wsId, repo, branch, message).ifBlank { null }; notice = "Pushed to GitHub" }
            }) { Text("Push") }
        },
        dismissButton = { TextButton(onClick = { confirmPush = false }) { Text("Cancel") } },
    )
}

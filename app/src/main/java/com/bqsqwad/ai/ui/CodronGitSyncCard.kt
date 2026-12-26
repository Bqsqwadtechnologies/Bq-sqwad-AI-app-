package com.bqsqwad.ai.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bqsqwad.ai.core.CodronClient
import com.bqsqwad.ai.core.CodronGitSync
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Git sync card for the Tools tab; same as the website's GitSyncCard. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CodronGitSyncCard(client: CodronClient, wsId: String, openUrl: (String) -> Unit, onNotice: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var sync by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var provider by remember { mutableStateOf("github") }
    var create by remember { mutableStateOf(true) }
    var repo by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var bbWorkspace by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("main") }
    var isPrivate by remember { mutableStateOf(true) }
    var confirmUnlink by remember { mutableStateOf(false) }
    val info = CodronGitSync.provider(provider)
    val creating = create && info.canCreate

    LaunchedEffect(wsId) { sync = runCatching { client.gitSyncGet(wsId) }.getOrElse { JSONObject() } }

    fun run(key: String, block: suspend () -> Unit) {
        if (busy != null) return
        scope.launch {
            busy = key
            runCatching { block() }.onFailure { onNotice(it.message ?: "That did not work. Please try again.") }
            busy = null
        }
    }
    fun summary(s: JSONObject) = s.optJSONObject("lastSync")?.optString("summary").orEmpty()

    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Sync, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Git sync", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                "Keep this workspace and a repository the same, both ways. BQ-Codron sends its work after every task and brings in changes pushed to the repository.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val s = sync
            when {
                s == null -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                s.optBoolean("linked") -> {
                    TextButton(onClick = { openUrl(s.optString("url")) }, contentPadding = PaddingValues(0.dp)) {
                        Text("${s.optString("repo")} on ${s.optString("providerName")}, branch ${s.optString("branch")}")
                    }
                    Text(
                        if (s.optBoolean("live")) "Changes pushed to the repository come in right away when the workspace is awake, otherwise when work starts."
                        else "Changes pushed to the repository come in each time work starts, or when you tap Sync now.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (s.optBoolean("pendingPull")) Text("New changes are waiting in the repository.", style = MaterialTheme.typography.bodySmall)
                    summary(s).takeIf { it.isNotBlank() }?.let { Text("Last sync: $it", style = MaterialTheme.typography.bodySmall) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = s.optBoolean("auto", true), enabled = busy == null, onCheckedChange = { v ->
                            run("auto") { sync = client.gitSyncAuto(wsId, v) }
                        })
                        Spacer(Modifier.width(8.dp)); Text("Sync automatically")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = busy == null, modifier = Modifier.weight(1f), onClick = {
                            run("now") { val r = client.gitSyncNow(wsId); sync = r; summary(r).takeIf { it.isNotBlank() }?.let(onNotice) }
                        }) {
                            if (busy == "now") CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            else Icon(Icons.Default.Sync, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp)); Text("Sync now")
                        }
                        OutlinedButton(enabled = busy == null, modifier = Modifier.weight(1f), onClick = { confirmUnlink = true }) { Text("Unlink") }
                    }
                }
                else -> {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CodronGitSync.PROVIDERS.forEach { p ->
                            FilterChip(selected = p.id == provider, onClick = { provider = p.id }, label = { Text(if (p.id == "git") "Other" else p.name) })
                        }
                    }
                    if (info.canCreate) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = create, onClick = { create = true }, label = { Text("New repository") })
                        FilterChip(selected = !create, onClick = { create = false }, label = { Text("Existing") })
                    }
                    if (creating) {
                        if (provider == "bitbucket") OutlinedTextField(bbWorkspace, { bbWorkspace = it.take(62) }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(), label = { Text("Bitbucket workspace") })
                        OutlinedTextField(name, { name = it.take(64) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            label = { Text("Repository name (optional)") })
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = isPrivate, onCheckedChange = { isPrivate = it }); Spacer(Modifier.width(8.dp)); Text("Private")
                        }
                    } else {
                        OutlinedTextField(repo, { repo = it.take(300) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            label = { Text(info.repoHint) },
                            isError = repo.isNotBlank() && !CodronGitSync.looksValid(provider, repo))
                    }
                    OutlinedTextField(branch, { branch = it.take(100) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Branch") }, isError = CodronGitSync.cleanBranch(branch) == null)
                    Text(
                        "Uses your own ${info.name} account from BQ-Codron settings. If both sides change the same lines, nothing is lost: your workspace is saved to a separate branch.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val ready = CodronGitSync.cleanBranch(branch) != null && (creating || CodronGitSync.looksValid(provider, repo))
                    Button(enabled = busy == null && ready, modifier = Modifier.fillMaxWidth(), onClick = {
                        run("link") {
                            val r = client.gitSyncConnect(wsId, provider, creating, repo, name, isPrivate, branch, bbWorkspace)
                            sync = r
                            val err = r.optJSONObject("firstSync")?.optString("error").orEmpty()
                            onNotice(err.ifBlank { summary(r).ifBlank { "Linked" } })
                        }
                    }) {
                        if (busy == "link") CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Icon(Icons.Default.Sync, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text(if (creating) "Create on ${info.name} and sync" else "Link and sync")
                    }
                }
            }
        }
    }
    if (confirmUnlink) AlertDialog(
        onDismissRequest = { confirmUnlink = false },
        title = { Text("Stop syncing?") },
        text = { Text("BQ-Codron stops syncing with this repository. Nothing is deleted on either side.") },
        confirmButton = { TextButton(onClick = { confirmUnlink = false; run("off") { sync = client.gitSyncDisconnect(wsId) } }) { Text("Unlink") } },
        dismissButton = { TextButton(onClick = { confirmUnlink = false }) { Text("Cancel") } },
    )
}

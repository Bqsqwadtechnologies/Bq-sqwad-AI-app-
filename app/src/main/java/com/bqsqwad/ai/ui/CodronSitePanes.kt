package com.bqsqwad.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bqsqwad.ai.core.CodronClient
import com.bqsqwad.ai.core.CodronSiteExtras
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Published-site cards under the Publish tab, same as the website's SiteInsights.tsx:
 * A8 share, A34 visitors, A33 visitor errors (Ask BQ-Codron to fix), A35 search & sharing.
 */
@Composable
private fun SiteCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                action?.invoke()
            }
            content()
        }
    }
}

@Composable
fun CodronSiteShareCard(url: String, title: String, openUrl: (String) -> Unit, shareUrl: (String) -> Unit) {
    SiteCard(Icons.Default.Share, "Share your site") {
        Text("Anyone with the link can view the site. They can't see or change your code.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { shareUrl(url) }) { Text("Share…") }
            CodronSiteExtras.shareTargets(url, title).forEach { t ->
                OutlinedButton(onClick = { openUrl(t.url) }) { Text(t.label) }
            }
        }
    }
}

@Composable
fun CodronSiteVisitorsCard(client: CodronClient, wsId: String, refreshKey: Int) {
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf<JSONObject?>(null) }
    var failed by remember { mutableStateOf(false) }
    val load: suspend () -> Unit = {
        failed = false
        runCatching { client.siteStats(wsId) }.onSuccess { stats = it }.onFailure { failed = true }
    }
    LaunchedEffect(wsId, refreshKey) { load() }
    SiteCard(Icons.Default.BarChart, "Visitors", action = { TextButton(onClick = { scope.launch { load() } }) { Text("Refresh") } }) {
        val s = stats
        when {
            failed -> Text("Couldn't load visitor numbers. Try again.", style = MaterialTheme.typography.bodySmall)
            s == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp))
                Text("Loading visitors…", style = MaterialTheme.typography.bodySmall)
            }
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Today" to s.optInt("today"), "7 days" to s.optInt("last7"), "30 days" to s.optInt("last30"), "All time" to s.optInt("total"))
                        .forEach { (label, n) ->
                            Column(Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)).padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$n", fontWeight = FontWeight.Bold)
                                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                }
                val series = s.optJSONArray("series")
                if (series != null && series.length() > 0) {
                    var max = 1
                    for (i in 0 until series.length()) max = maxOf(max, series.optJSONObject(i)?.optInt("views") ?: 0)
                    Row(Modifier.fillMaxWidth().height(64.dp).semantics { contentDescription = "Page views over the last 30 days" },
                        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (i in 0 until series.length()) {
                            val v = series.optJSONObject(i)?.optInt("views") ?: 0
                            Box(Modifier.weight(1f).fillMaxHeight(maxOf(0.04f, v / max.toFloat())).alpha(if (v > 0) 1f else 0.3f)
                                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)))
                        }
                    }
                }
                val refs = s.optJSONArray("topReferrers")
                val refText = if (refs != null && refs.length() > 0)
                    "Top sources: " + (0 until refs.length()).mapNotNull { refs.optJSONObject(it) }.joinToString(" · ") { "${it.optString("host")} (${it.optInt("views")})" }
                else "Page views only — no names, addresses or other personal data are kept."
                Text(refText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun CodronSiteErrorsCard(client: CodronClient, wsId: String, canFix: Boolean, refreshKey: Int, onAsk: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var errors by remember { mutableStateOf<List<CodronSiteExtras.ErrorReport>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val load: suspend () -> Unit = {
        failed = false
        runCatching { client.siteErrors(wsId) }.onSuccess { arr ->
            errors = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map {
                CodronSiteExtras.ErrorReport(it.optString("message"), it.optString("source"), it.optInt("line"),
                    it.optString("page", "/"), it.optInt("count", 1), it.optString("lastAt"))
            }
        }.onFailure { failed = true }
    }
    LaunchedEffect(wsId, refreshKey) { load() }
    SiteCard(Icons.Default.BugReport, "Visitor errors", action = { TextButton(onClick = { scope.launch { load() } }) { Text("Refresh") } }) {
        val list = errors
        when {
            failed -> Text("Couldn't load reports. Try again.", style = MaterialTheme.typography.bodySmall)
            list == null -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            list.isEmpty() -> Text("No errors reported. When a visitor's browser hits a problem on your site, it shows up here.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> {
                list.take(15).forEach { e ->
                    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(10.dp)).padding(8.dp)) {
                        Text(e.message, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        val where = if (e.source.isNotEmpty()) "${e.source}${if (e.line > 0) ":${e.line}" else ""} · " else ""
                        Text("$where${e.page} · seen ${e.count}×", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (canFix) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onAsk(CodronSiteExtras.errorFixPrompt(list)) }) {
                        Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Ask BQ-Codron to fix")
                    }
                    OutlinedButton(onClick = { confirmClear = true }) { Text("Clear") }
                }
            }
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear all visitor error reports?") },
        confirmButton = {
            TextButton(onClick = {
                confirmClear = false
                scope.launch { runCatching { client.clearSiteErrors(wsId) }.onSuccess { errors = emptyList() } }
            }) { Text("Clear") }
        },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
}

@Composable
fun CodronSiteSeoCard(client: CodronClient, wsId: String, seo: JSONObject?, canEdit: Boolean, onSaved: (JSONObject) -> Unit) {
    val scope = rememberCoroutineScope()
    var title by remember(seo) { mutableStateOf(seo?.optString("title").orEmpty()) }
    var description by remember(seo) { mutableStateOf(seo?.optString("description").orEmpty()) }
    var imageUrl by remember(seo) { mutableStateOf(seo?.optString("imageUrl").orEmpty()) }
    var hidden by remember(seo) { mutableStateOf(seo?.optBoolean("hidden") == true) }
    var reports by remember(seo) { mutableStateOf(seo?.optBoolean("errorReports", true) != false) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    SiteCard(Icons.Default.Search, "Search and sharing") {
        Text("How your site looks in search results and when its link is shared. Applies right away, no new publish needed.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(title, { title = it.take(70) }, enabled = canEdit, label = { Text("Page title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(description, { description = it.take(160) }, enabled = canEdit, label = { Text("Short description") },
            supportingText = { Text("${description.length}/160") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(imageUrl, { imageUrl = it.take(500) }, enabled = canEdit, label = { Text("Share image (e.g. og.png)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Hide from search engines", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(hidden, { hidden = it }, enabled = canEdit)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Send visitor errors to this workspace", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(reports, { reports = it }, enabled = canEdit)
        }
        msg?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
        if (canEdit) Button(enabled = !busy, onClick = {
            val s = CodronSiteExtras.normalize(CodronSiteExtras.Seo(title, description, imageUrl, hidden, reports))
            val problem = CodronSiteExtras.seoProblem(s)
            if (problem != null) { msg = problem; return@Button }
            scope.launch {
                busy = true; msg = null
                runCatching { client.saveSiteSeo(wsId, s) }
                    .onSuccess { site -> msg = "Saved. Visitors see it on their next visit."; onSaved(site) }
                    .onFailure { msg = it.message ?: "Couldn't save. Try again." }
                busy = false
            }
        }) { Text(if (busy) "Saving…" else "Save") }
    }
}

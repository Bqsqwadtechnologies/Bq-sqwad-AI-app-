package com.bqsqwad.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bqsqwad.ai.core.CodronClient
import com.bqsqwad.ai.core.CodronDiagnostics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * BQ-Codron Problems card (A3/A5), Console tab (A2) and per-file Changes
 * review (A24) for Android. Same actions and wording as the website.
 */

private val ErrorRed = Color(0xFFE5484D)
private val WarnAmber = Color(0xFFF5A524)

@Composable
private fun ProblemRows(list: List<CodronDiagnostics.Problem>, onOpen: (String, Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CodronDiagnostics.grouped(list).forEach { (file, items) ->
            Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text("$file · ${items.size}", Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    HorizontalDivider()
                    items.forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpen(p.file, p.line) }.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                if (p.isError) Icons.Default.Error else Icons.Default.Warning,
                                if (p.isError) "Error" else "Warning",
                                Modifier.size(16.dp), tint = if (p.isError) ErrorRed else WarnAmber,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(p.message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.width(6.dp))
                            Text("${CodronDiagnostics.sourceLabel(p.source)} · ${p.line}", fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** Problems card shown at the top of the Tools tab. Tap a problem to open the file at that line. */
@Composable
internal fun CodronProblemsCard(client: CodronClient, wsId: String, onOpen: (String, Int) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf<String?>(null) }
    var list by remember { mutableStateOf<List<CodronDiagnostics.Problem>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Checklist, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Problems", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text("Checks types and code style without changing anything. Tap a problem to open the file at that line.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                scope.launch {
                    busy = true; error = null
                    runCatching { client.problems(wsId) }
                        .onSuccess { r -> list = CodronDiagnostics.problems(r.optJSONArray("problems")); summary = r.optString("summary") }
                        .onFailure { error = it.message ?: "The check did not finish. Please try again." }
                    busy = false
                }
            }) {
                if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                else Icon(Icons.Default.Checklist, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp)); Text(if (summary == null) "Check for problems" else "Check again")
            }
            if (busy && summary == null) Text("Checking your project… this can take a minute.", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            summary?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (list.isNotEmpty()) ProblemRows(list, onOpen)
        }
    }
}

/** Console tab: live output of the running app; error lines open the file at that line. */
@Composable
internal fun CodronConsolePane(client: CodronClient, wsId: String, paused: Boolean = false, onOpen: (String, Int) -> Unit) {
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var problems by remember { mutableStateOf<List<CodronDiagnostics.Problem>>(emptyList()) }
    var hasLog by remember { mutableStateOf<Boolean?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var live by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var nonce by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    suspend fun load() {
        busy = true
        runCatching { client.console(wsId) }
            .onSuccess { c ->
                hasLog = !c.isNull("log") && c.optString("log").isNotBlank()
                val arr = c.optJSONArray("lines")
                lines = if (arr == null) emptyList() else (0 until arr.length()).map { arr.optString(it) }
                problems = CodronDiagnostics.problems(c.optJSONArray("problems"))
                error = null
            }
            .onFailure { error = it.message ?: "Could not read the console." }
        busy = false
    }
    // Live refresh stops while the workspace is idle (A15) so it can pause and save credits.
    LaunchedEffect(wsId, live, nonce, paused) {
        if (paused) return@LaunchedEffect
        load()
        while (live) { delay(4_000); load() }
    }
    LaunchedEffect(lines.size) { if (live && lines.isNotEmpty()) listState.scrollToItem(lines.size - 1) }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Console", fontWeight = FontWeight.SemiBold)
                Text("Live output from your running app.", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            IconButton(onClick = { live = !live }) {
                Icon(if (live) Icons.Default.Pause else Icons.Default.PlayArrow, if (live) "Pause live output" else "Resume live output")
            }
            IconButton(onClick = { nonce++ }) { Icon(Icons.Default.Refresh, "Refresh") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        val errs = problems.filter { it.isError }
        if (errs.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(12.dp), color = ErrorRed.copy(alpha = 0.08f)) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${errs.size} error${if (errs.size == 1) "" else "s"} found — tap one to open the file",
                        color = ErrorRed, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodySmall)
                    ProblemRows(errs.take(10), onOpen)
                }
            }
        }
        when {
            hasLog == null && error == null -> Text("Loading console…", style = MaterialTheme.typography.bodySmall)
            hasLog == false -> Text(
                "Nothing is running yet. Start your app from the Preview tab or ask BQ-Codron to run it, and its output will show here.",
                Modifier.fillMaxWidth().padding(24.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .background(Color(0xFF0B0B0F), RoundedCornerShape(12.dp)).padding(8.dp),
            ) {
                items(lines.size) { i ->
                    val l = lines[i]
                    val p = CodronDiagnostics.problemForLine(l, problems)
                    Text(
                        l.ifEmpty { " " },
                        modifier = if (p != null) Modifier.fillMaxWidth().clickable { onOpen(p.file, p.line) } else Modifier,
                        color = when { p == null -> Color(0xFFE4E4E7); p.isError -> Color(0xFFFF8A8A); else -> Color(0xFFFFD37A) },
                        textDecoration = if (p != null) TextDecoration.Underline else null,
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

/** Changes tab: every changed file with its diff and Keep / Undo. */
@Composable
internal fun CodronChangesReviewPane(client: CodronClient, wsId: String, canEdit: Boolean, onOpen: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf<List<CodronDiagnostics.ChangedFile>>(emptyList()) }
    var diffs by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<CodronDiagnostics.ChangedFile?>(null) }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }

    suspend fun load() {
        loading = true; err = null
        runCatching { client.action(wsId, "changes") }
            .onSuccess { r ->
                files = CodronDiagnostics.changedFiles(r.optString("status"))
                diffs = CodronDiagnostics.diffByFile(r.optString("diff"))
            }.onFailure { err = it.message ?: "Could not load changes." }
        loading = false
    }
    LaunchedEffect(wsId) { load() }
    fun act(key: String, done: String, block: suspend () -> Unit) = scope.launch {
        busy = key
        runCatching { block() }.onSuccess { notice = done; load() }.onFailure { notice = it.message ?: "That did not work. Please try again." }
        busy = null
    }

    confirm?.let { f ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Undo changes to this file?") },
            text = {
                Text("${f.path} goes back to its last saved version${if (f.kind == "added") " (it is new, so it will be removed)" else ""}. " +
                    "A version is saved first, so you can bring it back from Versions.")
            },
            confirmButton = {
                TextButton(onClick = { confirm = null; act(f.path + ":undo", "Undid changes to ${f.path}") { client.discardFile(wsId, f.path) } }) { Text("Undo file") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Changes", fontWeight = FontWeight.SemiBold)
                Text("Keep the files you're happy with, or undo any file.", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (loading || busy != null) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            IconButton(onClick = { scope.launch { load() } }, enabled = !loading) { Icon(Icons.Default.Refresh, "Refresh") }
        }
        notice?.let {
            Text(it, Modifier.fillMaxWidth().clickable { notice = null }.padding(horizontal = 12.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        err?.let { Text(it, Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (!loading && err == null && files.isEmpty()) {
            Text("No changes since the last saved version.", Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        if (canEdit && files.isNotEmpty()) {
            OutlinedButton(
                enabled = busy == null, modifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth(),
                onClick = { act("__all", "All changes kept.") { client.keepFiles(wsId, files.map { it.path }) } },
            ) { Icon(Icons.Default.DoneAll, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Keep all ${files.size} files") }
        }
        LazyColumn(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(files, key = { it.path }) { f ->
                val open = expanded[f.path] ?: (files.size <= 3)
                ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().clickable { expanded[f.path] = !open }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (open) Icons.Default.ExpandMore else Icons.Default.ChevronRight, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.path, fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(CodronDiagnostics.kindLabel(f.kind), style = MaterialTheme.typography.labelSmall,
                                color = when (f.kind) { "added" -> MaterialTheme.colorScheme.primary; "deleted" -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.tertiary })
                        }
                    }
                    Row(Modifier.padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (f.kind != "deleted") TextButton(onClick = { onOpen(f.path) }) { Text("Open") }
                        if (canEdit) {
                            TextButton(enabled = busy == null, onClick = { act(f.path + ":keep", "Kept ${f.path}") { client.keepFiles(wsId, listOf(f.path)) } }) {
                                Icon(Icons.Default.Check, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Keep")
                            }
                            TextButton(enabled = busy == null, onClick = { confirm = f }) {
                                Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Undo")
                            }
                        }
                    }
                    if (open) {
                        val d = diffs[f.path].orEmpty()
                        if (d.isEmpty()) Text("No line changes to show for this file.", Modifier.padding(10.dp), style = MaterialTheme.typography.labelSmall)
                        else Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp)) {
                            d.take(600).forEach { l ->
                                val color = when {
                                    l.startsWith("@@") || l.startsWith("+++") || l.startsWith("---") -> MaterialTheme.colorScheme.tertiary
                                    l.startsWith("+") -> MaterialTheme.colorScheme.primary
                                    l.startsWith("-") -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                                Text(l.ifEmpty { " " }, color = color, fontFamily = FontFamily.Monospace, fontSize = 11.sp, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
    }
}

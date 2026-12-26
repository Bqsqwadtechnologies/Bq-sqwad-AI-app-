package com.bqsqwad.ai.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.bqsqwad.ai.core.CodronClient
import com.bqsqwad.ai.core.CodronComments
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch
import org.json.JSONObject

/** A32: comments on the open file (same as the website's FileComments). */
@Composable
fun CodronFileComments(client: CodronClient, wsId: String, path: String, role: String, onJump: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    val myUid = remember { FirebaseAuth.getInstance().currentUser?.uid.orEmpty() }
    var all by remember { mutableStateOf<List<CodronComments.Comment>>(emptyList()) }
    var open by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var line by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(path) {
        runCatching { client.action(wsId, "comments") }.onSuccess { all = CodronComments.parse(it.optJSONArray("comments")) }
    }
    fun run(action: String, extra: JSONObject, after: () -> Unit = {}) = scope.launch {
        busy = true; msg = null
        runCatching { client.action(wsId, action, extra) }
            .onSuccess { all = CodronComments.parse(it.optJSONArray("comments")); after() }
            .onFailure { msg = it.message ?: "Couldn't save the comment. Try again." }
        busy = false
    }
    val mine = CodronComments.forFile(all, path)
    val openCount = mine.count { !it.resolved }
    Surface(Modifier.fillMaxWidth().padding(top = 6.dp), shape = RoundedCornerShape(10.dp), tonalElevation = 1.dp) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.Comment, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (openCount > 0) "Comments ($openCount)" else "Comments", fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text(if (open) "Hide" else "Show", style = MaterialTheme.typography.labelSmall)
            }
            if (open) Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Spacer(Modifier.height(4.dp))
                if (mine.isEmpty()) Text("No comments on this file yet.", style = MaterialTheme.typography.labelSmall)
                mine.forEach { c ->
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.authorName, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            if (c.line > 0) Text("  line ${c.line}", Modifier.clickable { onJump(c.line) },
                                style = MaterialTheme.typography.labelSmall.copy(textDecoration = TextDecoration.Underline),
                                color = MaterialTheme.colorScheme.primary)
                            if (c.resolved) Text("  · resolved${c.resolvedBy?.let { " by $it" } ?: ""}", style = MaterialTheme.typography.labelSmall)
                            Spacer(Modifier.weight(1f))
                            if (CodronComments.canResolve(c, myUid, role)) IconButton(enabled = !busy, modifier = Modifier.size(32.dp),
                                onClick = { run("comment_resolve", JSONObject().put("commentId", c.id).put("resolved", !c.resolved)) }) {
                                Icon(if (c.resolved) Icons.Default.Replay else Icons.Default.Check, if (c.resolved) "Reopen comment" else "Resolve comment", Modifier.size(16.dp))
                            }
                            if (CodronComments.canDelete(c, myUid, role)) IconButton(enabled = !busy, modifier = Modifier.size(32.dp),
                                onClick = { run("comment_delete", JSONObject().put("commentId", c.id)) }) {
                                Icon(Icons.Default.Delete, "Delete comment", Modifier.size(16.dp))
                            }
                        }
                        Text(c.text, style = MaterialTheme.typography.bodySmall,
                            color = if (c.resolved) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    }
                }
                msg?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                OutlinedTextField(text, { text = it.take(CodronComments.MAX_CHARS) }, Modifier.fillMaxWidth(),
                    placeholder = { Text("Leave a comment for your team") }, minLines = 2, maxLines = 4)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(line, { line = it.filter(Char::isDigit).take(7) }, Modifier.width(140.dp),
                        placeholder = { Text("Line (optional)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Spacer(Modifier.weight(1f))
                    Button(enabled = !busy && text.isNotBlank(), onClick = {
                        run("comment_add", JSONObject().put("path", path).put("text", CodronComments.cleanText(text)).put("line", line.toIntOrNull() ?: 0)) {
                            text = ""; line = ""
                        }
                    }) { Text("Comment") }
                }
            }
        }
    }
}

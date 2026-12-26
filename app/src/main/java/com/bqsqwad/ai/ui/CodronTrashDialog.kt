package com.bqsqwad.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bqsqwad.ai.core.CodronClient
import com.bqsqwad.ai.core.CodronTrash
import kotlinx.coroutines.launch
import org.json.JSONObject

/** A29 Trash: same as the website's TrashDialog. Restore or delete for good within 30 days. */
@Composable
fun CodronTrashDialog(client: CodronClient, onRestored: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<JSONObject>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<JSONObject?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }
    val load: suspend () -> Unit = {
        failed = false
        runCatching { client.trash() }
            .onSuccess { a -> items = (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
            .onFailure { failed = true }
    }
    LaunchedEffect(Unit) { load() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Trash") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Deleted workspaces stay here for 30 days with all their files. Restore one to keep working; publish it again if it had a live site.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                msg?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                val list = items
                when {
                    failed -> Text("Couldn't load Trash. Try again.")
                    list == null -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    list.isEmpty() -> Text("Trash is empty.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(list, key = { it.optString("id") }) { w ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(w.optString("name"), fontWeight = FontWeight.Medium)
                                    Text("${w.optString("template")} · ${CodronTrash.label(w.optString("trashedAt"), System.currentTimeMillis())}",
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(enabled = !busy, onClick = {
                                    scope.launch {
                                        busy = true
                                        runCatching { client.restoreFromTrash(w.optString("id")) }
                                            .onSuccess { msg = "“${w.optString("name")}” is back in your workspaces."; onRestored(); load() }
                                            .onFailure { msg = it.message ?: "Couldn't restore. Try again." }
                                        busy = false
                                    }
                                }) { Icon(Icons.Default.Restore, "Restore ${w.optString("name")}") }
                                IconButton(enabled = !busy, onClick = { confirm = w }) {
                                    Icon(Icons.Default.DeleteForever, "Delete ${w.optString("name")} for good", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = {
            if ((items?.size ?: 0) > 1) TextButton(enabled = !busy, onClick = { confirmEmpty = true }) {
                Text("Empty Trash", color = MaterialTheme.colorScheme.error)
            }
        },
    )
    confirm?.let { w ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Delete “${w.optString("name")}” for good?") },
            text = { Text("Its files and history are removed. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    scope.launch {
                        busy = true
                        runCatching { client.deleteForever(w.optString("id")) }.onFailure { msg = it.message ?: "Couldn't delete. Try again." }
                        load(); busy = false
                    }
                }) { Text("Delete for good", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
    if (confirmEmpty) AlertDialog(
        onDismissRequest = { confirmEmpty = false },
        title = { Text("Empty Trash?") },
        text = { Text("Everything in Trash is deleted for good. This can't be undone.") },
        confirmButton = {
            TextButton(onClick = {
                confirmEmpty = false
                scope.launch {
                    busy = true
                    runCatching { client.emptyTrash() }.onFailure { msg = it.message ?: "Couldn't empty Trash. Try again." }
                    load(); busy = false
                }
            }) { Text("Empty Trash", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Cancel") } },
    )
}

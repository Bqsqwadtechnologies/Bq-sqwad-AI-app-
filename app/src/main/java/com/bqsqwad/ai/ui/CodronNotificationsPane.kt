package com.bqsqwad.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bqsqwad.ai.core.CodronClient
import com.bqsqwad.ai.core.CodronNotify
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * BQ-Codron "Notifications" tab for Android: this workspace's notifications
 * with mark as read, an Unread filter and per-workspace choices. Same feature
 * and wording as the website's Notifications tab (/codron).
 */

internal data class CodronNotice(val id: String, val title: String, val body: String, val read: Boolean, val createdAt: String)

internal suspend fun loadCodronNotices(client: CodronClient, wsId: String): List<CodronNotice> {
    val arr = client.workspaceNotifications(wsId).optJSONArray("notifications") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val id = o.optString("id")
        if (id.isBlank()) null
        else CodronNotice(id, o.optString("title"), o.optString("body"), o.optBoolean("read"), o.optString("createdAt"))
    }
}

private fun noticeAgo(iso: String): String {
    val t = runCatching { java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrNull()
        ?: return ""
    val mins = ((System.currentTimeMillis() - t) / 60_000L).coerceAtLeast(0)
    return when {
        mins < 1 -> "just now"
        mins < 60 -> "$mins min ago"
        mins < 1440 -> "${mins / 60} h ago"
        else -> "${mins / 1440} d ago"
    }
}

/** Unread count for the tab badge; refreshes every minute while the workspace is open. */
@Composable
internal fun rememberCodronUnread(client: CodronClient, wsId: String, paused: Boolean): MutableIntState {
    val unread = remember(wsId) { mutableIntStateOf(0) }
    LaunchedEffect(wsId, paused) {
        if (paused) return@LaunchedEffect
        while (true) {
            runCatching { client.workspaceNotifications(wsId).optInt("unread", 0) }.onSuccess { unread.intValue = it }
            delay(60_000)
        }
    }
    return unread
}

@Composable
internal fun CodronNotificationsPane(client: CodronClient, wsId: String, onUnreadChange: (Int) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<CodronNotice>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var unreadOnly by remember { mutableStateOf(false) }
    var showPrefs by remember { mutableStateOf(false) }
    var prefs by remember { mutableStateOf(CodronNotify.Prefs()) }
    var prefsBusy by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    suspend fun load() {
        loading = true; error = null
        runCatching { loadCodronNotices(client, wsId) to client.notifyPrefs(wsId) }
            .onSuccess { (list, p) ->
                rows = list; prefs = p
                onUnreadChange(list.count { !it.read })
            }
            .onFailure { error = it.message?.takeIf { m -> m.isNotBlank() } ?: "Could not load notifications." }
        loading = false
    }
    LaunchedEffect(wsId) { load() }

    fun markRead(ids: List<String>?) {
        scope.launch {
            busy = true
            runCatching { client.markWorkspaceNotificationsRead(wsId, ids) }
                .onSuccess {
                    rows = rows.map { if (ids == null || it.id in ids) it.copy(read = true) else it }
                    onUnreadChange(rows.count { !it.read })
                }
                .onFailure { error = it.message ?: "Could not update notifications." }
            busy = false
        }
    }

    fun savePrefs(next: CodronNotify.Prefs) {
        val before = prefs
        prefs = next
        scope.launch {
            prefsBusy = true
            runCatching { client.saveNotifyPrefs(wsId, next) }
                .onSuccess { prefs = it }
                .onFailure { prefs = before; error = it.message ?: "Could not save your choices." }
            prefsBusy = false
        }
    }

    val unread = rows.count { !it.read }
    val shown = if (unreadOnly) rows.filter { !it.read } else rows

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (prefs.muted) Icons.Default.NotificationsOff else Icons.Default.Notifications, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("Notifications", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (unread > 0) {
                Spacer(Modifier.width(6.dp))
                Badge { Text("$unread new") }
            }
            Spacer(Modifier.weight(1f))
            IconButton(enabled = !busy && unread > 0, onClick = { markRead(null) }) { Icon(Icons.Default.DoneAll, "Mark all read") }
            IconButton(onClick = { scope.launch { load() } }) { Icon(Icons.Default.Refresh, "Refresh") }
            IconButton(onClick = { showPrefs = !showPrefs }) { Icon(Icons.Default.Tune, "Notification settings") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !unreadOnly, onClick = { unreadOnly = false }, label = { Text("All") })
            FilterChip(selected = unreadOnly, onClick = { unreadOnly = true }, label = { Text("Unread") })
        }
        error?.let {
            Text(it, Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (showPrefs) {
            ElevatedCard(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrefRow("Mute this workspace", "Stop every notification from this workspace. You can still open this tab.",
                        prefs.muted, enabled = !prefsBusy) { savePrefs(prefs.copy(muted = it)) }
                    CodronNotify.TOPICS.forEach { topic ->
                        PrefRow(
                            CodronNotify.TOPIC_LABEL[topic].orEmpty(), CodronNotify.TOPIC_DESCRIPTION[topic].orEmpty(),
                            prefs.topics[topic] != false, enabled = !prefsBusy && !prefs.muted,
                        ) { savePrefs(prefs.withTopic(topic, it)) }
                    }
                    Text(
                        "These choices are only for you and only for this workspace. Phone alerts follow your main notification settings.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        when {
            loading && rows.isEmpty() -> Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text("Loading notifications…")
            }
            shown.isEmpty() -> Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Notifications, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (unreadOnly) "You're all caught up."
                    else "No notifications yet. You'll hear here when BQ-Codron finishes a task, needs you, or when people change something in this workspace.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(shown, key = { it.id }) { n ->
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (n.read) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primary.copy(alpha = 0.06f))
                            .padding(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            Modifier.padding(top = 6.dp).size(8.dp)
                                .background(if (n.read) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primary, CircleShape),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(n.title, Modifier.weight(1f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(noticeAgo(n.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (n.body.isNotBlank())
                                Text(n.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (!n.read)
                            IconButton(enabled = !busy, onClick = { markRead(listOf(n.id)) }) { Icon(Icons.Default.Done, "Mark as read") }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun PrefRow(title: String, detail: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
    }
}

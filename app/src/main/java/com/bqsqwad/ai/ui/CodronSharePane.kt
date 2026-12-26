package com.bqsqwad.ai.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bqsqwad.ai.core.CodronClient
import com.bqsqwad.ai.core.CodronRoles
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

private fun initials(name: String): String =
    name.split(' ', '@', '.', '_', '-').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "?" }

private fun ago(iso: String): String {
    val t = runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrNull() ?: return ""
    val s = (System.currentTimeMillis() - t).coerceAtLeast(0) / 1000
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        s < 86400 -> "${s / 3600} h ago"
        else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT).format(java.util.Date(t))
    }
}

@Composable
private fun RoleMenu(role: String, myRole: String, enabled: Boolean = true, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            modifier = Modifier.height(34.dp)) {
            Text(CodronRoles.label(role), style = MaterialTheme.typography.labelMedium)
            Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            CodronRoles.grantable(myRole).forEach { r ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(CodronRoles.label(r), fontWeight = FontWeight.SemiBold)
                            Text(CodronRoles.description(r), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    onClick = { open = false; onPick(r) },
                )
            }
        }
    }
}

/**
 * Share a workspace: people (by email, with a role and an optional monthly
 * limit), teams (every member gets the team's role and the team's AI can start
 * tasks here) and the activity feed. Same features as the website's Share panel.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodronShareDialog(
    client: CodronClient,
    workspaceId: String,
    workspaceName: String,
    onLeft: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var activity by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var myTeams by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var email by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(CodronRoles.EDITOR) }
    var limit by remember { mutableStateOf("") }
    var teamRole by remember { mutableStateOf(CodronRoles.EDITOR) }
    var limitFor by remember { mutableStateOf<JSONObject?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, suspend () -> Unit>?>(null) }

    suspend fun load() {
        runCatching {
            val p = client.people(workspaceId)
            data = p
            activity = runCatching { client.activity(workspaceId).objects() }.getOrDefault(emptyList())
            val perms = p.optJSONArray("myPermissions")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            if ("manage_people" in perms) myTeams = runCatching { client.shareableTeams().objects() }.getOrDefault(emptyList())
        }.onFailure { message = it.message ?: "Could not load sharing." }
        loading = false
    }
    LaunchedEffect(workspaceId) { load() }

    fun perform(id: String, ok: String, block: suspend () -> Unit) {
        scope.launch {
            busy = id
            runCatching { block() }
                .onSuccess { message = ok; load() }
                .onFailure { message = it.message ?: "That didn't work. Please try again." }
            busy = null
        }
    }

    val myRole = data?.optString("myRole")?.let { CodronRoles.normalize(it) } ?: CodronRoles.VIEWER
    val canManage = CodronRoles.can(myRole, "manage_people")
    val people = data?.optJSONArray("people")?.objects().orEmpty()
    val teams = data?.optJSONArray("teams")?.objects().orEmpty()
    val available = myTeams.filter { t -> teams.none { it.optString("teamId") == t.optString("id") } }
    fun editable(r: String) = canManage && (myRole == CodronRoles.OWNER || CodronRoles.rank(r) < CodronRoles.rank(myRole))

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Share", fontWeight = FontWeight.SemiBold)
                            Text(workspaceName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Close") } },
                    actions = {
                        if (data != null) AssistChip(onClick = {}, label = { Text("You: ${CodronRoles.label(myRole)}") },
                            modifier = Modifier.padding(end = 8.dp))
                    },
                )
            }) { pad ->
                Column(Modifier.padding(pad).fillMaxSize()) {
                    TabRow(selectedTabIndex = tab) {
                        listOf("People (${people.size + 1})", "Teams (${teams.size})", "Activity").forEachIndexed { i, l ->
                            Tab(selected = tab == i, onClick = { tab = i }, text = { Text(l) })
                        }
                    }
                    message?.let {
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { message = null }) { Text("OK") }
                            }
                        }
                    }
                    if (loading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        return@Column
                    }
                    when (tab) {
                        0 -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (canManage) item {
                                ElevatedCard(shape = RoundedCornerShape(16.dp)) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.PersonAdd, null, tint = MaterialTheme.colorScheme.primary)
                                            Spacer(Modifier.width(8.dp)); Text("Add someone", fontWeight = FontWeight.SemiBold)
                                        }
                                        OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), singleLine = true,
                                            label = { Text("Email address") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            RoleMenu(role, myRole) { role = it }
                                            OutlinedTextField(limit, { v -> limit = v.filter { it.isDigit() || it == '.' } }, Modifier.weight(1f),
                                                singleLine = true, label = { Text("Monthly limit") }, placeholder = { Text("No limit") },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                                        }
                                        Text(CodronRoles.description(role), style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Button(
                                            onClick = {
                                                val e = CodronRoles.normalizeEmail(email)
                                                val l = CodronRoles.parseLimit(limit)
                                                when {
                                                    e == null -> message = "Enter a valid email address."
                                                    l.isFailure -> message = l.exceptionOrNull()?.message
                                                    else -> scope.launch {
                                                        busy = "invite"
                                                        runCatching { client.addPerson(workspaceId, e, role, l.getOrNull()) }
                                                            .onSuccess { invited ->
                                                                message = if (invited) "Invite saved. They'll get access when they sign in with that email." else "Access given."
                                                                email = ""; limit = ""; load()
                                                            }
                                                            .onFailure { message = it.message ?: "Could not add that person." }
                                                        busy = null
                                                    }
                                                }
                                            },
                                            enabled = busy != "invite" && email.isNotBlank(),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            if (busy == "invite") CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text("Add")
                                        }
                                    }
                                }
                            }
                            item {
                                val owner = data?.optJSONObject("owner") ?: JSONObject()
                                PersonRow(owner.optString("name", "Owner"), owner.optString("email").takeIf { it.isNotBlank() && it != "null" }, null, invited = false) {
                                    AssistChip(onClick = {}, label = { Text("Owner") }, leadingIcon = { Icon(Icons.Default.WorkspacePremium, null, Modifier.size(16.dp)) })
                                }
                            }
                            items(people, key = { it.optString("key") }) { p ->
                                val key = p.optString("key")
                                val name = p.optString("name")
                                val r = p.optString("role")
                                val lim = if (p.isNull("spendLimit")) null else p.optDouble("spendLimit")
                                val used = p.optDouble("spentThisMonth", 0.0)
                                val sub = buildString {
                                    val em = p.optString("email").takeIf { it.isNotBlank() && it != "null" && it != name }
                                    if (em != null) append(em)
                                    if (canManage) {
                                        if (isNotEmpty()) append(" · ")
                                        append(if (lim == null) "No monthly limit · ${"%.1f".format(used)} used" else "${"%.1f".format(used)} of ${"%.0f".format(lim)} used this month")
                                    }
                                }
                                PersonRow(name, sub.ifBlank { null }, null, invited = p.optString("status") == "invited") {
                                    if (editable(r)) {
                                        RoleMenu(r, myRole, enabled = busy != key) { nr ->
                                            perform(key, "Role updated.") { client.updatePersonRole(workspaceId, key, nr) }
                                        }
                                        IconButton(onClick = { limitFor = p }, enabled = busy != key) { Icon(Icons.Default.Speed, "Monthly limit") }
                                        IconButton(onClick = { confirm = Pair("Remove $name from this workspace?", suspend { client.removePerson(workspaceId, key) }) }, enabled = busy != key) {
                                            Icon(Icons.Default.PersonRemove, "Remove")
                                        }
                                    } else AssistChip(onClick = {}, label = { Text(CodronRoles.label(r)) })
                                }
                            }
                            if (people.isEmpty()) item {
                                Text("Only the owner has access right now.", Modifier.fillMaxWidth().padding(8.dp),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (myRole != CodronRoles.OWNER && data?.optString("via") == "person") item {
                                OutlinedButton(onClick = {
                                    confirm = Pair("Leave “$workspaceName”? You'll lose access until someone adds you again.", suspend {
                                        client.leave(workspaceId); onDismiss(); onLeft()
                                    })
                                }) {
                                    Icon(Icons.AutoMirrored.Filled.Logout, null); Spacer(Modifier.width(6.dp)); Text("Leave workspace")
                                }
                            }
                        }

                        1 -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            item {
                                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)) {
                                    Text(
                                        "Everyone in a team gets the team's role here (team viewers stay viewers). With Editor or Admin, the team's AI can also start tasks in this workspace from the team chat.",
                                        Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            if (canManage) item {
                                ElevatedCard(shape = RoundedCornerShape(16.dp)) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("Share with a team", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                            RoleMenu(teamRole, myRole) { teamRole = it }
                                        }
                                        if (available.isEmpty()) Text("No teams you manage are left to add.", style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        available.forEach { t ->
                                            val id = t.optString("id")
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(t.optString("name"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text("${t.optInt("memberCount")} members", style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                FilledTonalButton(onClick = { perform(id, "Team added.") { client.addTeam(workspaceId, id, teamRole) } }, enabled = busy != id) {
                                                    if (busy == id) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text("Share")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (teams.isEmpty()) item {
                                Text("No teams have access yet.", Modifier.fillMaxWidth().padding(8.dp),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            items(teams, key = { it.optString("teamId") }) { t ->
                                val id = t.optString("teamId")
                                val r = t.optString("role")
                                PersonRow(t.optString("name"), "@${t.optString("username")} · ${t.optInt("memberCount")} members", Icons.Default.Groups, invited = false) {
                                    if (editable(r)) {
                                        RoleMenu(r, myRole, enabled = busy != id) { nr -> perform(id, "Team role updated.") { client.updateTeam(workspaceId, id, nr) } }
                                        IconButton(onClick = { confirm = Pair("Remove team ${t.optString("name")} from this workspace?", suspend { client.removeTeam(workspaceId, id) }) }) {
                                            Icon(Icons.Default.DeleteOutline, "Remove team")
                                        }
                                    } else AssistChip(onClick = {}, label = { Text(CodronRoles.label(r)) })
                                }
                            }
                        }

                        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (activity.isEmpty()) item {
                                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.height(8.dp))
                                    Text("Nothing here yet. Sharing, publishing and tasks started by others show up here.",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            items(activity, key = { it.optString("id") }) { a ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                                    Text(a.optString("text"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    Spacer(Modifier.width(8.dp))
                                    Text(ago(a.optString("at")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }

    limitFor?.let { p ->
        var v by remember(p) { mutableStateOf(if (p.isNull("spendLimit")) "" else "%.0f".format(p.optDouble("spendLimit"))) }
        AlertDialog(
            onDismissRequest = { limitFor = null },
            title = { Text("Monthly limit for ${p.optString("name")}") },
            text = {
                Column {
                    Text("Credits this person can use in this workspace each month. Leave empty for no limit.",
                        style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(v, { s -> v = s.filter { it.isDigit() || it == '.' } }, singleLine = true, placeholder = { Text("No limit") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val l = CodronRoles.parseLimit(v)
                    if (l.isFailure) message = l.exceptionOrNull()?.message
                    else {
                        val key = p.optString("key"); limitFor = null
                        perform(key, "Limit updated.") { client.updatePersonLimit(workspaceId, key, l.getOrNull()) }
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { limitFor = null }) { Text("Cancel") } },
        )
    }

    confirm?.let { (text, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Are you sure?") },
            text = { Text(text) },
            confirmButton = {
                TextButton(onClick = { confirm = null; perform("confirm", "Done.") { action() } }) {
                    Text("Confirm", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PersonRow(
    name: String,
    subtitle: String?,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    invited: Boolean,
    trailing: @Composable RowScope.() -> Unit,
) {
    ElevatedCard(shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(38.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    when {
                        icon != null -> Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        invited -> Icon(Icons.Default.MailOutline, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        else -> Text(initials(name), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (invited) {
                        Spacer(Modifier.width(6.dp))
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.tertiaryContainer) {
                            Text("Invited", Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                subtitle?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
        }
    }
}

package com.bqsqwad.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bqsqwad.ai.core.WorkspaceApiClient
import kotlinx.coroutines.launch

data class PlanToolUi(val id: String, val name: String, val connected: Boolean)

/**
 * Plan-scoped connector handoff. Connection status is read from the authenticated
 * Worker endpoint; catalog presence alone is never shown as a live connection.
 */
@Composable
fun PlanToolsConnectScreen(
    tools: List<PlanToolUi>,
    api: WorkspaceApiClient,
    onConnect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val connectedById = remember { mutableStateMapOf<String, Boolean>() }
    val statusById = remember { mutableStateMapOf<String, String>() }
    val accountNameById = remember { mutableStateMapOf<String, String>() }
    var refreshing by remember { mutableStateOf(false) }

    val effectiveTools = remember(tools) {
        if (tools.isNotEmpty()) tools
        else listOf(
            PlanToolUi("github", "GitHub", false),
            PlanToolUi("slack", "Slack", false),
            PlanToolUi("email", "Email (BQ-7-Star)", false),
            PlanToolUi("custom_mcp", "Custom MCP Tools", false)
        )
    }

    suspend fun refresh() {
        refreshing = true
        effectiveTools.forEach { tool ->
            runCatching { api.connectorStatus(tool.id) }
                .onSuccess { response ->
                    val connected = response.optBoolean("connected", false)
                    connectedById[tool.id] = connected
                    if (connected) {
                        response.optString("accountName").trim().takeIf { it.isNotBlank() }?.let {
                            accountNameById[tool.id] = it
                        }
                        statusById[tool.id] = "Connected"
                    } else {
                        accountNameById.remove(tool.id)
                        statusById[tool.id] = "Not Connected"
                    }
                }
                .onFailure { error ->
                    val message = error.message.orEmpty()
                    val wasConnected = connectedById[tool.id] == true
                    statusById[tool.id] = when {
                        wasConnected -> "Connection confirmed earlier · status refresh unavailable"
                        message.contains("unsupported_connector") -> "Not yet supported by the secure connector service"
                        else -> "Not Connected"
                    }
                    if (!wasConnected && !message.contains("unsupported_connector")) {
                        connectedById[tool.id] = false
                    }
                }
        }
        refreshing = false
    }

    LaunchedEffect(effectiveTools.map { it.id }.joinToString("|")) { refresh() }

    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Connect tools", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Integrate external services securely. Live status is checked against your signed-in account credentials.",
            style = MaterialTheme.typography.bodyMedium
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            OutlinedButton(enabled = !refreshing, onClick = { scope.launch { refresh() } }) {
                Text(if (refreshing) "Checking…" else "Refresh status")
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            effectiveTools.forEach { tool ->
                val connected = connectedById[tool.id] ?: false
                val status = statusById[tool.id] ?: "Checking connection…"
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tool.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (connected) "● Connected" else "○ Not Connected",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (connected) Color(0xFF16834A) else MaterialTheme.colorScheme.error
                        )
                    }
                    if (accountNameById[tool.id] != null) {
                        Text(
                            "Account: ${accountNameById[tool.id]}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!status.startsWith("Not yet supported")) {
                        Button(onClick = { onConnect(tool.id) }) {
                            Text(if (connected) "Settings & Reconnect" else "Connect ${tool.name}")
                        }
                    }
                }
            }
        }
    }
}

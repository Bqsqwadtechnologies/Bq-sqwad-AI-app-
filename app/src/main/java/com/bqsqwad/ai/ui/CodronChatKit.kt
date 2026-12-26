package com.bqsqwad.ai.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bqsqwad.ai.core.CodronClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * BQ-Codron workspace chat pieces, designed to match Main Chat (same rounded,
 * glowing composer) and mirroring the website's components/codron/CodronChat.tsx:
 * plain-language activity instead of raw tool rows, suggestion chips, images,
 * and the Plan / Build switch.
 */

/** A11: a PDF, ZIP or text file ready to save into the workspace. */
data class CodronDoc(val name: String, val mime: String, val base64: String, val bytes: Int)

/** Reads a picked document; null when it is not a PDF/ZIP/text file or is over 10 MB. Error text in the pair. */
suspend fun loadCodronDoc(context: android.content.Context, uri: Uri): Pair<CodronDoc?, String?> = withContext(Dispatchers.IO) {
    runCatching {
        val cr = context.contentResolver
        var name = "file"
        cr.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0) ?: name
        }
        val mime = cr.getType(uri) ?: "application/octet-stream"
        val kind = com.bqsqwad.ai.core.CodronUploads.kind(name, mime)
            ?: return@runCatching null to "Attach a PDF, a ZIP or a text/code file."
        val data = cr.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024); var total = 0
            while (true) {
                val n = input.read(buf); if (n < 0) break
                total += n; if (total > com.bqsqwad.ai.core.CodronUploads.MAX_BYTES) return@runCatching null to "$name is larger than 10 MB."
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } ?: return@runCatching null to "That file couldn't be opened."
        val type = if (mime == "application/octet-stream") when (kind) { "pdf" -> "application/pdf"; "zip" -> "application/zip"; else -> "text/plain" } else mime
        CodronDoc(name, type, Base64.encodeToString(data, Base64.NO_WRAP), data.size) to null
    }.getOrElse { null to "That file couldn't be opened." }
}

/** An image ready to send: mime type, base64 data and a small preview. */
data class CodronImage(val mime: String, val base64: String, val preview: Bitmap)

/** Reads, downsizes (max 1600 px) and compresses a picked image; null when it can't be read. */
suspend fun loadCodronImage(context: android.content.Context, uri: Uri): CodronImage? = withContext(Dispatchers.IO) {
    runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
        val scale = minOf(1f, 1600f / maxOf(src.width, src.height))
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
        val data = out.toByteArray()
        if (data.size > 2_500_000) null else CodronImage("image/jpeg", Base64.encodeToString(data, Base64.NO_WRAP), bmp)
    }.getOrNull()
}

/** Plain-language label for each agent tool (same wording as the website). */
val CODRON_ACTIVITY_LABEL = mapOf(
    "list_files" to "Looked through the project", "read_file" to "Read a file", "write_file" to "Wrote a file",
    "edit_file" to "Updated a file", "run_command" to "Ran a step", "start_background" to "Started the app",
    "read_log" to "Checked progress", "wait" to "Waited for a step to finish", "search_code" to "Searched the project",
    "search_web" to "Searched the web", "fetch_url" to "Read a web page", "preview_url" to "Opened a live preview",
    "screenshot_preview" to "Looked at the app", "generate_asset" to "Created an image", "publish_site" to "Published the site",
    "checkpoint_create" to "Saved a version", "checkpoint_list" to "Checked saved versions", "checkpoint_restore" to "Restored a version",
    "run_tests" to "Ran the tests", "lint_and_fix" to "Tidied the code", "install_package" to "Added a package",
    "site_audit" to "Checked site quality", "github_import" to "Imported from GitHub", "github_push" to "Pushed to GitHub",
    "search_knowledge" to "Checked the library", "update_plan" to "Updated the plan", "finish_task" to "Finished",
    "ask_user" to "Asked you a question", "connected_accounts" to "Checked your accounts", "request_account" to "Asked for an account",
    "use_account" to "Used your account", "list_secrets" to "Checked project secrets", "request_secret" to "Asked for a secret",
)

fun codronActivityLabel(tool: String): String =
    CODRON_ACTIVITY_LABEL[tool] ?: tool.replace('_', ' ').replaceFirstChar { it.uppercase() }

/** One step of agent work, shown in plain language. ok = null while running. */
data class CodronStep(val name: String, val detail: String, val ok: Boolean?)

/** Short, friendly detail (file name, search words, site) — never commands or code. */
fun codronStepDetail(name: String, input: JSONObject): String = when (name) {
    "update_plan" -> input.optString("status_line")
    "search_web" -> input.optString("query")
    "fetch_url" -> runCatching { Uri.parse(input.optString("url")).host.orEmpty() }.getOrDefault("")
    "screenshot_preview" -> input.optString("device", "desktop")
    "write_file", "edit_file", "read_file", "generate_asset" -> input.optString("path").substringAfterLast('/')
    "request_account", "use_account" -> input.optString("service")
    else -> ""
}.take(80)

/** Collapsed "Worked through N steps" card, like a human update, with details on demand. */
@Composable
fun CodronActivityGroup(steps: List<CodronStep>, live: Boolean) {
    if (steps.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val running = live && steps.any { it.ok == null }
    Surface(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (running) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (running) codronActivityLabel(steps.last().name) + "…"
                    else "Worked through ${steps.size} step" + if (steps.size == 1) "" else "s",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, if (open) "Hide steps" else "Show steps", Modifier.size(18.dp))
            }
            if (open) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                steps.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        when (s.ok) {
                            null -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
                            true -> Icon(Icons.Default.CheckCircle, null, Modifier.size(14.dp), tint = Color(0xFF22C55E))
                            false -> Icon(Icons.Default.Cancel, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.error)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(codronActivityLabel(s.name), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                        if (s.detail.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            Text(s.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** Tappable next-step ideas. */
@Composable
fun CodronSuggestionChips(items: List<String>, enabled: Boolean, onPick: (String) -> Unit) {
    if (items.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { s ->
            SuggestionChip(
                onClick = { onPick(s) }, enabled = enabled, shape = RoundedCornerShape(50),
                icon = { Icon(Icons.Default.AutoAwesome, null, Modifier.size(14.dp)) },
                label = { Text(s, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp)) },
            )
        }
    }
}

/** Starting ideas per template (same as the website's starterSuggestions). */
fun codronStarterSuggestions(template: String): List<String> = when (template) {
    "phaser-game" -> listOf("Make a colourful 2D platformer with coins, enemies and three levels", "Build an endless runner that works with touch on phones", "Create a top-down space shooter with power-ups and a high score")
    "three-game" -> listOf("Build a 3D racing game with a simple track and a timer", "Make a 3D island I can walk around in first person", "Create a 3D marble maze that tilts with the arrow keys")
    "godot" -> listOf("Create a 2D platformer in the game engine and export it for the web", "Make a top-down RPG starter with a player, NPC and dialogue")
    "blender-3d" -> listOf("Create a low-poly sci-fi crate and export it as GLB", "Model a cartoon character, rig it and add a walk animation")
    "ml-training" -> listOf("Train a small image classifier on a sample dataset and report accuracy", "Build a sentiment model for short reviews and give me a demo page")
    "node-api" -> listOf("Build a to-do API with create, list, update and delete", "Make an API that shortens links and counts clicks")
    "python" -> listOf("Write a script that turns a CSV into a clean summary report", "Build a Telegram bot that answers questions from a FAQ")
    "mobile-pwa" -> listOf("Build a habit tracker app that works offline on my phone", "Make a simple expense tracker with charts, installable on Android")
    else -> listOf("Build a modern landing page for my business with a contact form", "Create a dashboard with charts, filters and a dark mode", "Make an online store page with a cart and checkout screen", "Build a personal portfolio with projects and a blog")
}

val CODRON_DEFAULT_FOLLOW_UPS = listOf(
    "Make it look more polished and professional",
    "Make it work great on phones",
    "Check everything works and fix any problems",
    "Explain what you built in simple words",
)

/**
 * The chat box: same look as Main Chat (white, rounded, glowing border), with
 * image attach, Plan/Build switch, Autopilot and send/stop.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodronComposer(
    value: String,
    onValueChange: (String) -> Unit,
    busy: Boolean,
    planMode: Boolean,
    onPlanModeChange: (Boolean) -> Unit,
    autopilot: Boolean,
    onAutopilotClick: () -> Unit,
    images: List<CodronImage>,
    onAttach: () -> Unit,
    onRemoveImage: (Int) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    docs: List<CodronDoc> = emptyList(),
    onAttachFile: (() -> Unit)? = null,
    onRemoveDoc: (Int) -> Unit = {},
) {
    val shape = RoundedCornerShape(26.dp)
    val currentValue by rememberUpdatedState(value)
    val voice = rememberCodronVoice { text ->
        onValueChange(listOf(currentValue.trim(), text).filter { it.isNotBlank() }.joinToString(" "))
    }
    val pulse by rememberInfiniteTransition(label = "codronComposer").animateFloat(
        0f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "codronComposerPulse",
    )
    val border = MaterialTheme.colorScheme.primary.copy(alpha = if (busy) 0.55f + pulse * 0.45f else 0.7f)
    Surface(
        modifier = Modifier.fillMaxWidth().border(2.dp, border, shape),
        shape = shape, color = Color.White, shadowElevation = 12.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            if (docs.isNotEmpty()) Row(Modifier.padding(4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                docs.forEachIndexed { i, d ->
                    InputChip(
                        selected = false, onClick = { onRemoveDoc(i) },
                        label = { Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp)) },
                        leadingIcon = { Icon(Icons.Default.Description, null, Modifier.size(16.dp)) },
                        trailingIcon = { Icon(Icons.Default.Close, "Remove ${d.name}", Modifier.size(16.dp)) },
                    )
                }
            }
            if (images.isNotEmpty()) Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                images.forEachIndexed { i, img ->
                    Box {
                        Image(img.preview.asImageBitmap(), "Attached image", Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                        Surface(Modifier.align(Alignment.TopEnd).size(20.dp).clickable { onRemoveImage(i) }, shape = CircleShape, color = Color.Black.copy(alpha = 0.7f)) {
                            Icon(Icons.Default.Close, "Remove image", tint = Color.White, modifier = Modifier.padding(3.dp))
                        }
                    }
                }
            }
            CodronVoiceStatus(voice)
            OutlinedTextField(
                value = value, onValueChange = onValueChange,
                placeholder = { Text(if (planMode) "Describe your idea — BQ-Codron will plan it first" else "Message BQ-Codron", color = Color.DarkGray) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp), minLines = 1, maxLines = 6,
                textStyle = LocalTextStyle.current.copy(color = Color.Black, fontWeight = FontWeight.Medium),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.Black, unfocusedTextColor = Color.Black,
                    focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                ),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = onAttach, enabled = !busy && images.size < 3, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.AddPhotoAlternate, "Attach an image", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
                if (onAttachFile != null) IconButton(onClick = onAttachFile, enabled = !busy && docs.size < com.bqsqwad.ai.core.CodronUploads.MAX_FILES, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.AttachFile, "Attach a PDF, ZIP or code file", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
                CodronVoiceButton(voice, enabled = !busy)
                SingleChoiceSegmentedButtonRow(Modifier.height(32.dp)) {
                    SegmentedButton(selected = planMode, onClick = { onPlanModeChange(true) }, shape = SegmentedButtonDefaults.itemShape(0, 2), icon = {}) {
                        Text("Plan", style = MaterialTheme.typography.labelSmall, color = Color.Black)
                    }
                    SegmentedButton(selected = !planMode, onClick = { onPlanModeChange(false) }, shape = SegmentedButtonDefaults.itemShape(1, 2), icon = {}) {
                        Text("Build", style = MaterialTheme.typography.labelSmall, color = Color.Black)
                    }
                }
                FilterChip(
                    selected = autopilot, onClick = onAutopilotClick, modifier = Modifier.height(32.dp),
                    leadingIcon = { Icon(Icons.Default.Bolt, null, Modifier.size(14.dp)) },
                    label = { Text("Autopilot", style = MaterialTheme.typography.labelSmall) },
                )
                Spacer(Modifier.weight(1f))
                if (busy) {
                    FilledIconButton(onClick = onStop, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.Stop, "Stop") }
                } else {
                    FilledIconButton(onClick = onSend, enabled = value.isNotBlank() || images.isNotEmpty(), modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.ArrowUpward, "Send")
                    }
                }
            }
        }
    }
}

/** Shown after a plan in Plan mode: Build starts the work. */
@Composable
fun CodronPlanReadyCard(enabled: Boolean, onBuild: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Checklist, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Plan ready", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("Tap Build to start, or reply with what to change.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Button(onClick = onBuild, enabled = enabled) { Text("Build") }
        }
    }
}

/** Secure form when BQ-Codron needs an API key; the value is stored encrypted and never shown again. */
@Composable
fun CodronSecretRequestCard(client: CodronClient, wsId: String, name: String, reason: String, onSaved: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var value by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    ElevatedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Key, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("BQ-Codron needs $name", fontWeight = FontWeight.SemiBold)
            }
            if (reason.isNotBlank()) Text(reason, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(name) },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Text("Stored encrypted for this project only. It is never shown in the chat.", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(enabled = !busy && value.isNotBlank(), onClick = {
                scope.launch {
                    busy = true; err = null
                    runCatching { client.saveSecret(wsId, name, value) }
                        .onSuccess { value = ""; onSaved(name) }
                        .onFailure { err = it.message ?: "Could not save it. Please try again." }
                    busy = false
                }
            }) { Text("Save securely") }
        }
    }
}

/** Project settings: encrypted secrets plus the project's own commands and standing instructions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodronSettingsDialog(client: CodronClient, wsId: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var secrets by remember { mutableStateOf<List<String>>(emptyList()) }
    var newName by remember { mutableStateOf("") }
    var newValue by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    val fields = remember { mutableStateMapOf<String, String>() }
    fun names(arr: JSONArray) = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name") }
    LaunchedEffect(wsId) {
        runCatching {
            secrets = names(client.secrets(wsId))
            val s = client.settings(wsId)
            listOf("folder", "devCommand", "buildCommand", "outputFolder", "instructions").forEach { fields[it] = s.optString(it) }
            fields["port"] = s.optInt("port", 0).takeIf { it > 0 }?.toString().orEmpty()
        }.onFailure { err = it.message ?: "Could not load project settings." }
        loading = false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Project settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TabRow(selectedTabIndex = tab) {
                    Tab(tab == 0, { tab = 0 }, text = { Text("Secrets") })
                    Tab(tab == 1, { tab = 1 }, text = { Text("Project") })
                }
                err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                when {
                    loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    tab == 0 -> {
                        Text("API keys and passwords your app needs. Stored encrypted, given to your app as environment variables, and never shown again.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (secrets.isEmpty()) Text("No secrets yet.", style = MaterialTheme.typography.bodySmall)
                        secrets.forEach { n ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Key, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(n, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("••••••", style = MaterialTheme.typography.labelSmall)
                                IconButton(onClick = { confirmDelete = n }, enabled = !busy) { Icon(Icons.Default.DeleteOutline, "Delete $n") }
                            }
                        }
                        OutlinedTextField(newName, { newName = it.uppercase().replace(Regex("[^A-Z0-9_]"), "_").take(64) },
                            Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name, e.g. API_KEY") })
                        OutlinedTextField(newValue, { newValue = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Value") },
                            visualTransformation = PasswordVisualTransformation())
                        Button(enabled = !busy && newName.isNotBlank() && newValue.isNotBlank(), onClick = {
                            scope.launch {
                                busy = true; err = null
                                runCatching { secrets = names(client.saveSecret(wsId, newName, newValue)); newName = ""; newValue = "" }
                                    .onFailure { err = it.message ?: "Could not save the secret." }
                                busy = false
                            }
                        }) { Text("Add secret") }
                    }
                    else -> {
                        Text("Optional. BQ-Codron works these out by itself; set them only to override.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        listOf(
                            "folder" to "Main folder", "devCommand" to "Start command", "buildCommand" to "Build command",
                            "outputFolder" to "Build output folder", "port" to "Preview port",
                        ).forEach { (k, label) ->
                            OutlinedTextField(fields[k].orEmpty(), { fields[k] = if (k == "port") it.filter(Char::isDigit).take(5) else it },
                                Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) })
                        }
                        OutlinedTextField(fields["instructions"].orEmpty(), { fields["instructions"] = it }, Modifier.fillMaxWidth(), minLines = 3,
                            label = { Text("Standing instructions") }, placeholder = { Text("For example: keep the green brand colour and make it work on phones.") })
                        Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                            scope.launch {
                                busy = true; err = null
                                val body = JSONObject()
                                listOf("folder", "devCommand", "buildCommand", "outputFolder", "instructions").forEach { body.put(it, fields[it].orEmpty()) }
                                body.put("port", fields["port"]?.toIntOrNull() ?: 0)
                                runCatching { client.saveSettings(wsId, body) }
                                    .onSuccess { err = null; onDismiss() }
                                    .onFailure { err = it.message ?: "Could not save settings." }
                                busy = false
                            }
                        }) { Text("Save settings") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
    confirmDelete?.let { n ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete $n?") },
            text = { Text("Apps that use it stop working until you add it again.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch {
                        busy = true
                        runCatching { secrets = names(client.deleteSecret(wsId, n)) }.onFailure { err = it.message ?: "Could not delete it." }
                        busy = false
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

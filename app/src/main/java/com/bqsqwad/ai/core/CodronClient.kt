package com.bqsqwad.ai.core

import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * BQ-Codron coding workspace client. Uses the website's native API
 * (/api/native/codron) and the shared agent stream (/api/codron/agent), so
 * billing, workspaces, conversations and task state match the website.
 */
class CodronClient {
    class CodronException(message: String, val status: Int, val code: String = "") : Exception(message)

    private val base get() = ApiConfig.websiteBaseUrl.trimEnd('/')

    /** [refresh] forces a new Firebase ID token (used once after a 401). */
    private fun authToken(refresh: Boolean = false): String {
        val user = FirebaseAuth.getInstance().currentUser ?: throw CodronException("Sign in is required.", 401)
        return Tasks.await(user.getIdToken(refresh)).token ?: throw CodronException("Sign in is required.", 401)
    }

    suspend fun call(op: String, body: JSONObject = JSONObject(), readTimeoutMs: Int = 150_000): JSONObject =
        try {
            try {
                callOnce(op, body, readTimeoutMs, refreshToken = false)
            } catch (e: CodronException) {
                // Expired sign-in: refresh the Firebase token once and retry.
                if (e.status == 401 && FirebaseAuth.getInstance().currentUser != null) callOnce(op, body, readTimeoutMs, refreshToken = true)
                else throw e
            }
        } catch (e: CodronException) {
            throw e
        } catch (e: java.net.SocketTimeoutException) {
            throw CodronException("That took too long to finish. Please try again.", 408, "timeout")
        } catch (e: IOException) {
            throw CodronException("Can't reach BQ-Codron. Check your internet connection and try again.", 0, "network")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw CodronException(GENERIC_ERROR, 0, "client")
        }

    private suspend fun callOnce(op: String, body: JSONObject, readTimeoutMs: Int, refreshToken: Boolean): JSONObject =
        withContext(Dispatchers.IO) {
            val token = authToken(refreshToken)
            val c = (URL("$base/api/native/codron").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                c.outputStream.use { it.write(body.put("op", op).toString().toByteArray()) }
                val status = c.responseCode
                val raw = (if (status in 200..299) c.inputStream else c.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    val j = runCatching { JSONObject(raw) }.getOrNull()
                    val err = j?.optString("message").orEmpty().ifBlank { j?.optString("error").orEmpty() }
                    throw CodronException(friendlyMessage(err, status), status, j?.optString("error").orEmpty())
                }
                JSONObject(raw.ifBlank { "{}" })
            } finally {
                c.disconnect()
            }
        }

    suspend fun pricing() = call("pricing")
    /** A11: save a PDF/ZIP/text attachment into the workspace's uploads/ folder. */
    suspend fun upload(workspaceId: String, name: String, mime: String, base64: String): JSONObject =
        call("upload", JSONObject().put("workspaceId", workspaceId).put("filename", name).put("mediaType", mime).put("base64", base64), readTimeoutMs = 300_000)

    /** A30: rename or move to a folder (owner only; does not wake the workspace). */
    suspend fun organize(workspaceId: String, name: String? = null, folder: String? = null): JSONObject {
        val body = JSONObject().put("workspaceId", workspaceId)
        name?.let { body.put("name", it) }
        folder?.let { body.put("folder", it) }
        return call("organize", body).optJSONObject("workspace") ?: JSONObject()
    }

    // A29 Trash (owner only): list, restore, delete for good, empty.
    suspend fun trash(): JSONArray = call("trash", JSONObject().put("action", "list")).optJSONArray("trash") ?: JSONArray()
    suspend fun restoreFromTrash(workspaceId: String) { call("trash", JSONObject().put("action", "restore").put("workspaceId", workspaceId)) }
    suspend fun deleteForever(workspaceId: String) { call("trash", JSONObject().put("action", "delete_forever").put("workspaceId", workspaceId)) }
    suspend fun emptyTrash() { call("trash", JSONObject().put("action", "empty")) }

    suspend fun list(): JSONArray = call("list").optJSONArray("workspaces") ?: JSONArray()
    /** Server replies { workspace: {...} }; older servers wrapped it twice, so unwrap either shape. */
    suspend fun create(name: String, template: String): JSONObject {
        var ws = call("create", JSONObject().put("name", name).put("template", template)).optJSONObject("workspace") ?: JSONObject()
        if (!ws.has("id")) ws.optJSONObject("workspace")?.let { ws = it }
        return ws
    }

    /** A28: copy a workspace (files and history; dependencies reinstall in the background). */
    suspend fun duplicate(source: JSONObject): Pair<JSONObject, String?> {
        val res = call(
            "create",
            JSONObject().put("name", "Copy of ${source.optString("name")}".take(80))
                .put("template", source.optString("template")).put("copyFrom", source.optString("id")),
        )
        val ws = res.optJSONObject("workspace") ?: JSONObject()
        return ws to res.optString("notice").takeIf { it.isNotBlank() }
    }

    suspend fun action(workspaceId: String, action: String, extra: JSONObject = JSONObject()): JSONObject =
        call("action", extra.put("workspaceId", workspaceId).put("action", action))

    suspend fun session(workspaceId: String, action: String = "get", includeMessages: Boolean = false): JSONObject =
        call("session", JSONObject().put("workspaceId", workspaceId).put("action", action).put("includeMessages", includeMessages))

    /** Publish to the web (same feature and price as the website). Returns the published site. */
    suspend fun publish(workspaceId: String, slug: String?, folder: String?): JSONObject {
        val extra = JSONObject()
        if (!slug.isNullOrBlank()) extra.put("slug", slug.trim().lowercase())
        if (!folder.isNullOrBlank()) extra.put("folder", folder.trim())
        return call("action", extra.put("workspaceId", workspaceId).put("action", "publish"), readTimeoutMs = 660_000)
            .optJSONObject("site") ?: JSONObject()
    }
    suspend fun site(workspaceId: String): JSONObject? = action(workspaceId, "site").optJSONObject("site")
    suspend fun unpublish(workspaceId: String) { action(workspaceId, "unpublish") }
    /** Find in files (same as the website): matching lines with file and line number. */
    suspend fun searchCode(workspaceId: String, query: String, matchCase: Boolean = false, regex: Boolean = false): JSONObject =
        action(workspaceId, "search", JSONObject().put("query", query.take(200)).put("matchCase", matchCase).put("regex", regex))
    /** Put an earlier published version back live (free and instant). Returns the updated site. */
    // A33/A34/A35: published-site insights (same actions as the website).
    suspend fun siteStats(workspaceId: String): JSONObject = action(workspaceId, "site_stats").optJSONObject("stats") ?: JSONObject()
    suspend fun siteErrors(workspaceId: String): JSONArray = action(workspaceId, "site_errors").optJSONArray("errors") ?: JSONArray()
    suspend fun clearSiteErrors(workspaceId: String) { action(workspaceId, "site_errors_clear") }
    suspend fun saveSiteSeo(workspaceId: String, seo: CodronSiteExtras.Seo): JSONObject =
        action(workspaceId, "site_seo_set", JSONObject().put("seo", JSONObject()
            .put("title", seo.title).put("description", seo.description).put("imageUrl", seo.imageUrl)
            .put("hidden", seo.hidden).put("errorReports", seo.errorReports))).optJSONObject("site") ?: JSONObject()

    suspend fun siteRollback(workspaceId: String, version: Int): JSONObject =
        call("action", JSONObject().put("workspaceId", workspaceId).put("action", "site_rollback").put("version", version))
            .optJSONObject("site") ?: JSONObject()

    // ---- Developer tools (same actions as the website's Versions and Tools panels) ----

    /** Saved versions, newest first: { version, sha, createdAt, label }. */
    suspend fun checkpoints(workspaceId: String): JSONArray =
        action(workspaceId, "checkpoints").optJSONArray("checkpoints") ?: JSONArray()

    suspend fun saveCheckpoint(workspaceId: String, label: String): JSONObject =
        action(workspaceId, "checkpoint", JSONObject().put("label", label.take(120))).optJSONObject("checkpoint") ?: JSONObject()

    /** Restores every file; the server saves the current state as a new version first. */
    suspend fun restoreCheckpoint(workspaceId: String, version: Int) {
        call("action", JSONObject().put("workspaceId", workspaceId).put("action", "restore").put("version", version), readTimeoutMs = 180_000)
    }

    suspend fun runTests(workspaceId: String, filter: String? = null): JSONObject {
        val extra = JSONObject().put("workspaceId", workspaceId).put("action", "run_tests")
        if (!filter.isNullOrBlank()) extra.put("filter", filter.trim().take(120))
        return call("action", extra, readTimeoutMs = 660_000).optJSONObject("tests") ?: JSONObject()
    }

    suspend fun lint(workspaceId: String, fix: Boolean): JSONObject =
        call("action", JSONObject().put("workspaceId", workspaceId).put("action", "lint").put("fix", fix), readTimeoutMs = 360_000)
            .optJSONObject("lint") ?: JSONObject()

    suspend fun install(workspaceId: String, packages: List<String>, dev: Boolean): JSONObject =
        call(
            "action",
            JSONObject().put("workspaceId", workspaceId).put("action", "install")
                .put("packages", JSONArray(packages.take(20))).put("dev", dev),
            readTimeoutMs = 660_000,
        ).optJSONObject("install") ?: JSONObject()

    suspend fun audit(workspaceId: String): JSONObject = action(workspaceId, "audit").optJSONObject("audit") ?: JSONObject()

    suspend fun githubImport(workspaceId: String, repo: String, branch: String?) {
        val extra = JSONObject().put("workspaceId", workspaceId).put("action", "github_import").put("repo", repo.trim())
        if (!branch.isNullOrBlank() && branch.trim() != "main") extra.put("branch", branch.trim())
        call("action", extra, readTimeoutMs = 360_000)
    }

    /** Returns the repository web address on success. */
    suspend fun githubPush(workspaceId: String, repo: String, branch: String, message: String): String =
        call(
            "action",
            JSONObject().put("workspaceId", workspaceId).put("action", "github_push").put("repo", repo.trim())
                .put("branch", branch.trim().ifBlank { "main" }).put("message", message.trim().ifBlank { "Update from BQ-Codron" }),
            readTimeoutMs = 360_000,
        ).optString("url")

    // ---- Two-way Git sync (same actions as the website) ----

    /** { linked, providerName, repo, branch, auto, live, pendingPull, url, lastSync: { at, summary } } */
    suspend fun gitSyncGet(workspaceId: String): JSONObject =
        action(workspaceId, "git_sync_get").optJSONObject("sync") ?: JSONObject()

    suspend fun gitSyncConnect(
        workspaceId: String, provider: String, create: Boolean, repo: String, name: String,
        isPrivate: Boolean, branch: String, bitbucketWorkspace: String,
    ): JSONObject {
        val extra = JSONObject().put("workspaceId", workspaceId).put("action", "git_sync_connect")
            .put("provider", provider).put("create", create).put("branch", branch.trim().ifBlank { "main" })
        if (create) {
            if (name.isNotBlank()) extra.put("name", name.trim().take(64))
            extra.put("private", isPrivate)
            if (provider == "bitbucket") extra.put("bitbucketWorkspace", bitbucketWorkspace.trim())
        } else extra.put("repo", repo.trim())
        return call("action", extra, readTimeoutMs = 360_000).optJSONObject("sync") ?: JSONObject()
    }

    suspend fun gitSyncNow(workspaceId: String): JSONObject =
        call("action", JSONObject().put("workspaceId", workspaceId).put("action", "git_sync_now"), readTimeoutMs = 360_000)
            .optJSONObject("sync") ?: JSONObject()

    suspend fun gitSyncAuto(workspaceId: String, auto: Boolean): JSONObject =
        action(workspaceId, "git_sync_auto", JSONObject().put("auto", auto)).optJSONObject("sync") ?: JSONObject()

    suspend fun gitSyncDisconnect(workspaceId: String): JSONObject =
        action(workspaceId, "git_sync_disconnect").optJSONObject("sync") ?: JSONObject()

    // ---- Problems, Console and per-file review (same actions as the website) ----

    /** Type and lint problems: { problems: [{file,line,column,severity,message,source}], summary, checked }. */
    suspend fun problems(workspaceId: String): JSONObject =
        call("action", JSONObject().put("workspaceId", workspaceId).put("action", "problems"), readTimeoutMs = 360_000)

    /** Newest output of the running app: { log, updatedAt, lines: [...], problems: [...] }. Retries brief network drops. */
    suspend fun console(workspaceId: String, lines: Int = 300): JSONObject =
        withRetry(attempts = 2, shouldRetry = { it is CodronException && it.code == "network" }) {
            action(workspaceId, "console", JSONObject().put("lines", lines.coerceIn(20, 400)))
        }.optJSONObject("console") ?: JSONObject()

    /** Undo one file (a version is saved first on the server). */
    suspend fun discardFile(workspaceId: String, path: String): JSONObject =
        action(workspaceId, "discard_file", JSONObject().put("path", path))

    /** Keep reviewed files (saves them as the new baseline). */
    suspend fun keepFiles(workspaceId: String, paths: List<String>): Int =
        action(workspaceId, "keep_files", JSONObject().put("paths", JSONArray(paths.take(200)))).optInt("kept")

    /** A15: wake the workspace (or keep it awake) after the idle notice. */
    suspend fun keepAlive(workspaceId: String) { action(workspaceId, "keepalive") }

    /** A16: live preview link with retry and backoff on brief network drops (never on billing errors). */
    suspend fun previewWithRetry(workspaceId: String, port: Int): String =
        withRetry(attempts = 3, initialDelayMs = 1_000, shouldRetry = { it is CodronException && (it.code == "network" || it.code == "timeout") }) {
            action(workspaceId, "preview", JSONObject().put("port", port)).optString("url")
        }

    // --- Project secrets and settings (values are write-only; only names come back) ---
    suspend fun secrets(workspaceId: String): JSONArray = action(workspaceId, "secrets").optJSONArray("secrets") ?: JSONArray()
    suspend fun saveSecret(workspaceId: String, name: String, value: String): JSONArray =
        action(workspaceId, "secret_set", JSONObject().put("name", name).put("value", value)).optJSONArray("secrets") ?: JSONArray()
    suspend fun deleteSecret(workspaceId: String, name: String): JSONArray =
        action(workspaceId, "secret_delete", JSONObject().put("name", name)).optJSONArray("secrets") ?: JSONArray()
    suspend fun settings(workspaceId: String): JSONObject = action(workspaceId, "settings").optJSONObject("settings") ?: JSONObject()
    suspend fun saveSettings(workspaceId: String, settings: JSONObject): JSONObject =
        action(workspaceId, "settings_set", JSONObject().put("settings", settings)).optJSONObject("settings") ?: settings

    /** Screenshot of the running preview at a device size; returns a data: URL image (or throws a friendly error). */
    suspend fun screenshot(workspaceId: String, device: String, port: Int?): JSONObject {
        val extra = JSONObject().put("device", device)
        if (port != null) extra.put("port", port)
        return call("action", extra.put("workspaceId", workspaceId).put("action", "screenshot"), readTimeoutMs = 200_000)
    }

    // ---- Sharing: people, teams, roles, monthly limits and activity (same as the website) ----

    suspend fun sharing(action: String, workspaceId: String? = null, extra: JSONObject = JSONObject()): JSONObject {
        if (workspaceId != null) extra.put("workspaceId", workspaceId)
        return call("sharing", extra.put("action", action))
    }
    suspend fun people(workspaceId: String): JSONObject = sharing("people", workspaceId)
    suspend fun activity(workspaceId: String): JSONArray = sharing("activity", workspaceId).optJSONArray("activity") ?: JSONArray()
    suspend fun shareableTeams(): JSONArray = sharing("my_teams").optJSONArray("teams") ?: JSONArray()

    /** Returns true when an invite was saved (the person has no account yet). */
    suspend fun addPerson(workspaceId: String, email: String, role: String, spendLimit: Double?): Boolean =
        sharing(
            "add_person", workspaceId,
            JSONObject().put("email", email).put("role", role).put("spendLimit", spendLimit ?: JSONObject.NULL),
        ).optBoolean("invited")

    suspend fun updatePersonRole(workspaceId: String, key: String, role: String) {
        sharing("update_person", workspaceId, JSONObject().put("key", key).put("role", role))
    }
    suspend fun updatePersonLimit(workspaceId: String, key: String, spendLimit: Double?) {
        sharing("update_person", workspaceId, JSONObject().put("key", key).put("spendLimit", spendLimit ?: JSONObject.NULL))
    }
    suspend fun removePerson(workspaceId: String, key: String) { sharing("remove_person", workspaceId, JSONObject().put("key", key)) }
    suspend fun leave(workspaceId: String) { sharing("leave", workspaceId) }
    suspend fun addTeam(workspaceId: String, teamId: String, role: String) {
        sharing("add_team", workspaceId, JSONObject().put("teamId", teamId).put("role", role))
    }
    suspend fun updateTeam(workspaceId: String, teamId: String, role: String) {
        sharing("update_team", workspaceId, JSONObject().put("teamId", teamId).put("role", role))
    }
    suspend fun removeTeam(workspaceId: String, teamId: String) { sharing("remove_team", workspaceId, JSONObject().put("teamId", teamId)) }

    // ---- Workspace notifications (same as the website's Notifications tab) ----

    /** This person's notifications for one workspace, newest first, plus the unread count. */
    suspend fun workspaceNotifications(workspaceId: String): JSONObject = sharing("notifications", workspaceId)
    suspend fun markWorkspaceNotificationsRead(workspaceId: String, ids: List<String>? = null) {
        val extra = JSONObject()
        if (!ids.isNullOrEmpty()) extra.put("ids", JSONArray(ids.take(100)))
        sharing("notifications_read", workspaceId, extra)
    }
    suspend fun notifyPrefs(workspaceId: String): CodronNotify.Prefs =
        prefsFrom(sharing("notify_prefs", workspaceId).optJSONObject("prefs"))
    suspend fun saveNotifyPrefs(workspaceId: String, prefs: CodronNotify.Prefs): CodronNotify.Prefs {
        val topics = JSONObject()
        prefs.topics.forEach { (k, v) -> topics.put(k, v) }
        val body = JSONObject().put("prefs", JSONObject().put("muted", prefs.muted).put("topics", topics))
        return prefsFrom(sharing("notify_prefs_set", workspaceId, body).optJSONObject("prefs"))
    }
    private fun prefsFrom(o: JSONObject?): CodronNotify.Prefs {
        if (o == null) return CodronNotify.Prefs()
        val t = o.optJSONObject("topics")
        val topics = CodronNotify.TOPICS.associateWith { k -> if (t != null && t.has(k)) t.optBoolean(k, true) else true }
        return CodronNotify.normalize(o.optBoolean("muted", false), topics)
    }

    suspend fun accountCatalog(): JSONArray = call("account_catalog").optJSONArray("services") ?: JSONArray()
    suspend fun accounts(action: String, service: String? = null, values: Map<String, String>? = null): JSONArray {
        val body = JSONObject().put("action", action)
        if (service != null) body.put("service", service)
        if (values != null) body.put("values", JSONObject(values))
        return call("accounts", body).optJSONArray("connected") ?: JSONArray()
    }

    /** Live events from one agent segment (for display; the server saves the authoritative conversation). */
    sealed class AgentEvent {
        data class Text(val delta: String) : AgentEvent()
        data class Tool(val id: String, val name: String, val detail: String, val done: Boolean, val failed: Boolean = false) : AgentEvent()
        data class Error(val message: String) : AgentEvent()
    }

    /**
     * Run one agent segment. [history] is the saved UI-message list; the new user
     * text is appended. Streams the AI SDK UI-message SSE format.
     */
    suspend fun runAgent(
        workspaceId: String,
        history: JSONArray,
        text: String,
        autopilot: Boolean,
        hours: Int,
        maxCredits: Double,
        mode: String = "build",
        publish: Boolean = false,
        images: List<Pair<String, String>> = emptyList(),
        onEvent: (AgentEvent) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val messages = JSONArray()
        val start = maxOf(0, history.length() - 39)
        for (i in start until history.length()) messages.put(history.get(i))
        messages.put(
            JSONObject().put("id", UUID.randomUUID().toString()).put("role", "user")
                .put("parts", JSONArray().apply {
                    // Images first (mime type, base64), then the request text — same shape as the website.
                    images.take(3).forEach { (mime, b64) ->
                        put(JSONObject().put("type", "file").put("mediaType", mime).put("url", "data:$mime;base64,$b64"))
                    }
                    put(JSONObject().put("type", "text").put("text", text))
                })
        )
        val body = JSONObject()
            .put("id", workspaceId)
            .put("trigger", "submit-message")
            .put("messages", messages)
            .put("workspaceId", workspaceId)
            .put("requestId", UUID.randomUUID().toString())
            .put("mode", if (mode == "plan") "plan" else "build")
            .put("publish", publish)
            .put("autopilot", JSONObject().put("enabled", autopilot).put("hours", hours).put("maxCredits", maxCredits))
        fun open(refresh: Boolean): HttpURLConnection {
            val token = authToken(refresh)
            return (URL("$base/api/codron/agent").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 180_000 // a single tool step (install, build) can be quiet for a while
                doOutput = true
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "text/event-stream")
            }.also { conn -> conn.outputStream.use { it.write(body.toString().toByteArray()) } }
        }
        var c = open(refresh = false)
        try {
            var status = c.responseCode
            if (status == 401) {
                // Expired sign-in: nothing ran yet, so refresh the token once and retry.
                c.disconnect()
                c = open(refresh = true)
                status = c.responseCode
            }
            if (status !in 200..299) {
                val raw = c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val j = runCatching { JSONObject(raw) }.getOrNull()
                val code = j?.optString("error").orEmpty()
                val msg = j?.optString("message").orEmpty()
                throw CodronException(friendlyMessage(msg.ifBlank { code }, status), status, code)
            }
            val toolNames = HashMap<String, String>()
            val toolDetail = HashMap<String, String>()
            c.inputStream.bufferedReader().use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") continue
                    val ev = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    when (ev.optString("type")) {
                        "text-delta" -> onEvent(AgentEvent.Text(ev.optString("delta")))
                        "tool-input-available" -> {
                            val id = ev.optString("toolCallId")
                            val name = ev.optString("toolName")
                            val input = ev.optJSONObject("input") ?: JSONObject()
                            val detail = listOf("path", "command", "query", "url", "port", "service", "question", "status_line")
                                .firstNotNullOfOrNull { k -> input.opt(k)?.toString()?.takeIf { it.isNotBlank() } }.orEmpty()
                            toolNames[id] = name; toolDetail[id] = detail
                            onEvent(AgentEvent.Tool(id, name, detail.take(120), done = false))
                        }
                        "tool-output-available" -> {
                            val id = ev.optString("toolCallId")
                            onEvent(AgentEvent.Tool(id, toolNames[id].orEmpty(), toolDetail[id].orEmpty().take(120), done = true))
                        }
                        "tool-output-error" -> {
                            val id = ev.optString("toolCallId")
                            onEvent(AgentEvent.Tool(id, toolNames[id].orEmpty(), toolDetail[id].orEmpty().take(120), done = true, failed = true))
                        }
                        "error" -> onEvent(AgentEvent.Error(friendlyMessage(ev.optString("errorText"), 500)))
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }

    companion object {
        const val GENERIC_ERROR = "Something went wrong. Please try again."
        private val TECHNICAL = Regex(
            "(\\bat\\s+\\S+\\(|Exception|TypeError|ReferenceError|SyntaxError|ECONN|ETIMEDOUT|ENOTFOUND|fetch failed|googleapis|sandbox id|undefined|unexpected token|JSON|\\{\"|<html|<!doctype|status code|HTTP \\d{3}|Bearer\\s)",
            RegexOption.IGNORE_CASE,
        )

        /** Plain-language message for people; never shows stack traces, JSON or server internals. */
        fun friendlyMessage(raw: String?, status: Int): String {
            val t = raw.orEmpty().trim()
            return when {
                status == 401 -> "Your session has ended. Please sign in again."
                status == 429 -> "BQ-Codron is busy right now. Please wait a moment and try again."
                status == 408 || status == 504 -> "That took too long to finish. Please try again."
                t.startsWith("The production build failed") -> t.take(900)
                t.isBlank() -> if (status >= 500) "BQ-Codron is having trouble right now. Please try again shortly." else GENERIC_ERROR
                TECHNICAL.containsMatchIn(t) || t.length > 280 -> GENERIC_ERROR
                else -> t
            }
        }

        /** Same text as the website's CODRON_BUILD_APPROVED (sent when the user taps Build on a plan). */
        const val BUILD_APPROVED = "The plan looks good. Build it now, step by step, and verify it works."

        const val AUTOPILOT_CONTINUE =
            "[autopilot] Continue the task. Re-read .codron/TASK.md for the plan and progress, then carry out the next steps. Call finish_task when everything is done and verified."
    }
}

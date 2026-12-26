package com.bqsqwad.ai.core

/**
 * Main Chat (BQ-Codron model) → BQ-Codron Workspace hand-off. Mirrors the website's
 * src/lib/codron-handoff.ts. Choosing the BQ-Codron model means "talk to my
 * workspace": each message goes straight to the workspace agent. The first
 * message of a chat starts a new workspace; later ones continue in it.
 */
object CodronHandoff {
    private const val PREFS = "bq_codron_chat_ws"

    /** Workspace a Main Chat conversation is linked to on this device, if any. */
    fun chatWorkspace(context: android.content.Context, chatKey: String?): String? =
        chatKey?.takeIf { it.isNotBlank() }?.let {
            context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getString(it, null)
        }

    fun rememberChatWorkspace(context: android.content.Context, chatKey: String?, workspaceId: String) {
        if (chatKey.isNullOrBlank() || workspaceId.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        val editor = prefs.edit().putString(chatKey, workspaceId)
        val keys = prefs.all.keys.toList()
        if (keys.size > 100) keys.take(keys.size - 100).forEach { editor.remove(it) }
        editor.apply()
    }

    private val buildVerb = Regex(
        "\\b(build|create|make|develop|code|program|write|generate|scaffold|set ?up|start|design|implement|deploy|train|model|rig|export|clone|fix|debug|refactor|add|port)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val projectNoun = Regex(
        "\\b(app|apps|application|website|web ?site|web ?app|landing page|page|dashboard|game|games|api|backend|server|bot|chatbot|script|tool|cli|extension|plugin|project|repo|repository|program|software|saas|platform|store|shop|portal|3d|model|neural|dataset|godot|unity|blender|phaser|three\\.?js|react|next\\.?js|vue|svelte|node|express|python|flask|django|fastapi|android|ios|mobile)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val question = Regex("^(what|why|how does|explain|define|who|when|is|are|can you explain)\\b", RegexOption.IGNORE_CASE)
    private val strongBuild = Regex("\\b(build|create|make)\\b", RegexOption.IGNORE_CASE)

    fun looksLikeProjectRequest(text: String): Boolean {
        val t = text.trim()
        if (t.length < 12) return false
        if (question.containsMatchIn(t) && !strongBuild.containsMatchIn(t)) return false
        return buildVerb.containsMatchIn(t) && projectNoun.containsMatchIn(t)
    }

    fun guessTemplate(text: String): String {
        val t = text.lowercase()
        fun has(p: String) = Regex(p).containsMatchIn(t)
        return when {
            has("\\bgodot\\b") -> "godot"
            has("\\bblender\\b|\\brig(ging)?\\b|\\b3d model\\b|\\bmesh\\b") -> "blender-3d"
            has("\\b(train|fine[- ]?tune|neural|pytorch|dataset|machine learning|ml model)\\b") -> "ml-training"
            has("\\b(3d game|three\\.?js|webgl|first[- ]person)\\b") -> "three-game"
            has("\\b(game|platformer|arcade|phaser|2d)\\b") -> "phaser-game"
            has("\\b(api|backend|server|express|webhook)\\b") && !has("\\b(website|app|page|dashboard)\\b") -> "node-api"
            has("\\b(python|flask|django|fastapi|scraper|bot|script|automation)\\b") -> "python"
            has("\\bvue\\b") -> "vue-vite"
            has("\\bsvelte\\b") -> "svelte-vite"
            has("\\b(full[- ]?stack|front ?end and back ?end|with (an )?api)\\b") -> "fullstack"
            has("\\b(mobile|android|ios|phone|pwa)\\b") -> "mobile-pwa"
            has("\\b(static site|plain html|html css|simple static)\\b") -> "static-site"
            else -> "react-vite"
        }
    }

    private val stop = setOf("please", "can", "could", "you", "build", "create", "make", "for", "with", "the", "and", "that", "this", "want", "need", "help", "develop", "write", "code")

    fun suggestName(text: String): String {
        val words = text.replace(Regex("[^\\p{L}\\p{N}\\s-]"), " ").split(Regex("\\s+"))
            .filter { it.length > 2 && it.lowercase() !in stop }.take(4).joinToString(" ")
        val name = words.ifBlank { "My project" }
        return (name.first().uppercaseChar() + name.drop(1)).take(60)
    }

    /* A22: "Open in BQ-Codron" and "Publish" on Main Chat code answers (same rules as the website). */
    data class CodeBlock(val lang: String, val code: String, val file: String?)

    private val FENCE = Regex("(?:^|\\n)([^\\n]*)\\n?(```|~~~)([^\\n]*)\\n([\\s\\S]*?)\\n\\2")
    private val FILE = Regex("\\.[A-Za-z0-9]{1,6}$")
    private val ABOVE = Regex("[`*]*([\\w./-]+\\.[A-Za-z0-9]{1,6})[`*:]*\\s*$")

    fun codeBlocks(markdown: String): List<CodeBlock> = FENCE.findAll(markdown).mapNotNull { m ->
        val info = m.groupValues[3].trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val lang = info.firstOrNull().orEmpty()
        val fromInfo = info.drop(1).firstOrNull { FILE.containsMatchIn(it) } ?: lang.takeIf { FILE.containsMatchIn(it) }
        val code = m.groupValues[4]
        if (code.trim().lines().size < 3 && code.length < 80) null
        else CodeBlock(if (fromInfo == lang) "" else lang.lowercase(), code, fromInfo ?: ABOVE.find(m.groupValues[1])?.groupValues?.get(1))
    }.toList()

    fun hasProjectCode(markdown: String): Boolean = codeBlocks(markdown).isNotEmpty()

    fun codeHandoffPrompt(answer: String, publish: Boolean, question: String? = null): String {
        val intro = if (publish) "Set up this code from my chat as a project, make sure it runs, then publish it as a website and give me the link."
        else "Set up this code from my chat as a project, install what it needs and run it so I can see it in the preview."
        val ask = question?.trim()?.takeIf { it.isNotEmpty() }?.let { "\n\nWhat I originally asked: ${it.take(600)}" }.orEmpty()
        val body = StringBuilder()
        for (b in codeBlocks(answer)) {
            val chunk = "\n\n" + (b.file?.let { "File $it:\n" } ?: "") + "```${b.lang}\n${b.code}\n```"
            if (body.length + chunk.length > 7000) { body.append("\n\n(More code was in the chat answer; ask me if you need it.)"); break }
            body.append(chunk)
        }
        return (intro + ask + body).take(8000)
    }
}

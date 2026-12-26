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
}

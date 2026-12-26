package com.bqsqwad.ai.core

import org.json.JSONObject

/**
 * A11: PDF, ZIP and text/code attachments in workspace chat. Same rules as the
 * website's src/lib/codron-uploads.ts: the files are saved into the workspace's
 * uploads/ folder and the agent is told where they are.
 */
object CodronUploads {
    const val MAX_BYTES = 10 * 1024 * 1024
    const val MAX_FILES = 4
    private val TEXT_EXT = Regex("\\.(txt|md|csv|json|ya?ml|xml|html?|css|js|jsx|ts|tsx|py|kt|java|gd|rs|go|rb|php|sql|sh|toml|ini)$", RegexOption.IGNORE_CASE)

    /** "pdf", "zip", "text" or null when the file is not accepted. */
    fun kind(name: String, mime: String?): String? {
        val n = name.lowercase(); val m = mime.orEmpty()
        return when {
            m == "application/pdf" || n.endsWith(".pdf") -> "pdf"
            m.contains("zip") || n.endsWith(".zip") -> "zip"
            m.startsWith("text/") || TEXT_EXT.containsMatchIn(n) -> "text"
            else -> null
        }
    }

    /** Line appended to the message so the agent knows what was attached. */
    fun describe(results: List<JSONObject>): String {
        if (results.isEmpty()) return ""
        val lines = results.map { u ->
            val name = u.optString("name"); val path = u.optString("path"); val ex = u.optString("extracted")
            when (u.optString("kind")) {
                "zip" -> {
                    val e = u.optJSONArray("entries")
                    val list = (0 until (e?.length() ?: 0)).map { e!!.optString(it) }
                    "- $name: unpacked into ${ex.ifBlank { path }}" +
                        if (list.isNotEmpty()) " (${list.size}${if (list.size >= 40) "+" else ""} files, e.g. ${list.take(5).joinToString(", ")})" else ""
                }
                "pdf" -> "- $name: saved at $path" + if (ex.isNotBlank()) "; its text is in $ex" else ""
                else -> "- $name: saved at $path"
            }
        }
        return "\n\n[Attached files, saved in the workspace — read them with your file tools]\n" + lines.joinToString("\n")
    }
}

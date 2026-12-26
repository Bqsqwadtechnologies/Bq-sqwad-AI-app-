package com.bqsqwad.ai.core

import org.json.JSONArray
import org.json.JSONObject

/** A32 comments on files/lines. Same rules as the website's src/lib/codron-comments.ts. */
object CodronComments {
    const val MAX_CHARS = 1000

    data class Comment(
        val id: String, val path: String, val line: Int, val text: String,
        val authorUid: String, val authorName: String, val at: String,
        val resolved: Boolean, val resolvedBy: String?,
    )

    fun cleanText(raw: String): String =
        raw.replace(Regex("[\\u0000-\\u0008\\u000b-\\u001f\\u007f]"), "")
            .replace(Regex("\\n{3,}"), "\n\n").trim().take(MAX_CHARS)

    fun parse(a: JSONArray?): List<Comment> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o: JSONObject ->
            Comment(
                o.optString("id"), o.optString("path"), o.optInt("line", 0), o.optString("text"),
                o.optString("authorUid"), o.optString("authorName", "Someone"), o.optString("at"),
                o.optBoolean("resolved", false), o.optString("resolvedBy").ifBlank { null },
            )
        }.filter { it.id.isNotBlank() && it.path.isNotBlank() }
    }

    /** Comments for one file, open first then by line and time. */
    fun forFile(list: List<Comment>, path: String): List<Comment> =
        list.filter { it.path == path }.sortedWith(compareBy<Comment>({ it.resolved }, { it.line }, { it.at }))

    fun canResolve(c: Comment, myUid: String, role: String): Boolean = c.authorUid == myUid || CodronRoles.can(role, "edit")
    fun canDelete(c: Comment, myUid: String, role: String): Boolean = c.authorUid == myUid || CodronRoles.can(role, "settings")
}

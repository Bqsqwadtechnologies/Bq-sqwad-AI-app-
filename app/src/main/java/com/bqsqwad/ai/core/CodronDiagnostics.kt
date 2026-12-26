package com.bqsqwad.ai.core

import org.json.JSONArray

/**
 * Pure helpers for the BQ-Codron Problems, Console and Changes review screens.
 * Same rules as the website's src/lib/codron-diagnostics.ts (the server does
 * the error parsing; the app reads its results and the git status/diff).
 */
object CodronDiagnostics {
    data class Problem(
        val file: String, val line: Int, val column: Int,
        val severity: String, val message: String, val source: String,
    ) {
        val isError get() = severity != "warning"
    }

    data class ChangedFile(val path: String, val kind: String)

    private val SOURCE_LABEL = mapOf(
        "types" to "Types", "lint" to "Lint", "build" to "Build", "runtime" to "Runtime", "python" to "Python",
    )

    fun sourceLabel(source: String): String = SOURCE_LABEL[source] ?: "Check"

    fun problems(arr: JSONArray?): List<Problem> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val file = o.optString("file")
            if (file.isBlank()) null else Problem(
                file, o.optInt("line", 1).coerceAtLeast(1), o.optInt("column", 1).coerceAtLeast(1),
                if (o.optString("severity") == "warning") "warning" else "error",
                o.optString("message").take(300), o.optString("source"),
            )
        }
    }

    /** Errors first, then by file and line, grouped by file (same order as the website). */
    fun grouped(list: List<Problem>): List<Pair<String, List<Problem>>> =
        list.sortedWith(compareBy<Problem>({ !it.isError }, { it.file }, { it.line }))
            .groupBy { it.file }.toList()

    fun summary(list: List<Problem>): String {
        if (list.isEmpty()) return "No problems found."
        val e = list.count { it.isError }
        val w = list.size - e
        val f = list.map { it.file }.toSet().size
        return "$e error${if (e == 1) "" else "s"} and $w warning${if (w == 1) "" else "s"} in $f file${if (f == 1) "" else "s"}."
    }

    /** Parse `git status --short` lines. Kinds: added, modified, deleted, renamed. */
    fun changedFiles(status: String): List<ChangedFile> =
        status.lines().mapNotNull { raw ->
            if (raw.length < 4) return@mapNotNull null
            val code = raw.substring(0, 2)
            var path = raw.substring(3).trim()
            if (" -> " in path) path = path.substringAfter(" -> ")
            path = path.trim('"')
            if (path.isBlank()) return@mapNotNull null
            val kind = when {
                'R' in code -> "renamed"
                'D' in code -> "deleted"
                '?' in code || 'A' in code -> "added"
                else -> "modified"
            }
            ChangedFile(path, kind)
        }

    /** Split a unified diff into one chunk per file, keyed by the new path. */
    fun diffByFile(diff: String): Map<String, List<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        var current: MutableList<String>? = null
        val header = Regex("^diff --git a/(.+?) b/(.+)$")
        for (line in diff.lines()) {
            val m = header.find(line)
            if (m != null) {
                current = mutableListOf()
                out[m.groupValues[2].trim()] = current
                continue
            }
            if (line.startsWith("index ")) continue
            current?.add(line)
        }
        return out.mapValues { (_, v) -> v.dropLastWhile { it.isEmpty() } }
    }

    fun kindLabel(kind: String): String = when (kind) {
        "added" -> "New"; "deleted" -> "Deleted"; "renamed" -> "Renamed"; else -> "Changed"
    }

    /** Problem for one console line, found by matching it against the parsed list. */
    fun problemForLine(line: String, list: List<Problem>): Problem? {
        if (line.isBlank()) return null
        return list.firstOrNull { p -> line.contains(p.file.substringAfterLast('/')) && line.contains(p.line.toString()) }
    }
}

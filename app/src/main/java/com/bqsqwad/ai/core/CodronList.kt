package com.bqsqwad.ai.core

import org.json.JSONObject

/** A30: workspace list search, sort and folders. Same rules as the website's src/lib/codron-list.ts. */
object CodronList {
    enum class Sort(val label: String) { Recent("Last used"), Name("Name"), Created("Newest") }

    fun cleanFolder(value: String?): String =
        (value ?: "").replace(Regex("[\\u0000-\\u001f]"), "").replace(Regex("\\s+"), " ").trim().take(40)

    fun folders(items: List<JSONObject>): List<String> {
        val seen = LinkedHashMap<String, String>()
        items.forEach { cleanFolder(it.optString("folder")).takeIf { f -> f.isNotEmpty() }?.let { f -> seen.putIfAbsent(f.lowercase(), f) } }
        return seen.values.sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    /** folder = null shows all; "" shows workspaces without a folder. Every search word must match. */
    fun filter(items: List<JSONObject>, query: String, folder: String?, sort: Sort, label: (String) -> String = { it }): List<JSONObject> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val f = folder?.let { cleanFolder(it).lowercase() }
        val out = items.filter { ws ->
            if (f != null && cleanFolder(ws.optString("folder")).lowercase() != f) return@filter false
            val t = ws.optString("template")
            val hay = "${ws.optString("name")} ${label(t)} $t ${ws.optString("folder")}".lowercase()
            words.all { hay.contains(it) }
        }
        return when (sort) {
            Sort.Name -> out.sortedWith { a, b -> naturalCompare(a.optString("name"), b.optString("name")) }
            Sort.Created -> out.sortedByDescending { it.optString("createdAt") }
            Sort.Recent -> out.sortedByDescending { it.optString("lastActiveAt") }
        }
    }

    /** Case-insensitive compare where "shop 2" comes before "shop 10". */
    internal fun naturalCompare(a: String, b: String): Int {
        val re = Regex("\\d+|\\D+")
        val x = re.findAll(a.lowercase()).map { it.value }.toList()
        val y = re.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]; val q = y[i]
            val c = if (p[0].isDigit() && q[0].isDigit()) (p.toBigInteger().compareTo(q.toBigInteger())) else p.compareTo(q)
            if (c != 0) return c
        }
        return x.size - y.size
    }
}

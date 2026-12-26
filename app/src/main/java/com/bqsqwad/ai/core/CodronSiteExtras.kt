package com.bqsqwad.ai.core

import java.net.URLEncoder

/**
 * Published-site extras. Same rules as the website's src/lib/codron-site-extras.ts:
 * A8 share targets, A33 visitor error "fix" prompt, A35 search & sharing checks.
 * Visitor counts (A34) are summarised on the server; the app only draws them.
 */
object CodronSiteExtras {
    data class Seo(
        val title: String = "",
        val description: String = "",
        val imageUrl: String = "",
        val hidden: Boolean = false,
        val errorReports: Boolean = true,
    )

    data class ShareTarget(val id: String, val label: String, val url: String)

    data class ErrorReport(val message: String, val source: String, val line: Int, val page: String, val count: Int, val lastAt: String)

    private fun clean(v: String, max: Int) = v.replace(Regex("[\\u0000-\\u001f\\u007f]+"), " ").replace(Regex("\\s+"), " ").trim().take(max)

    fun normalize(seo: Seo): Seo {
        var img = clean(seo.imageUrl, 500)
        if (img.isNotEmpty() && !Regex("^https://[^\\s\"'<>]+$", RegexOption.IGNORE_CASE).matches(img) && !Regex("^[\\w./-]+$").matches(img)) img = ""
        if (img.contains("..")) img = ""
        return seo.copy(title = clean(seo.title, 70), description = clean(seo.description, 160), imageUrl = img)
    }

    fun seoProblem(seo: Seo): String? = when {
        seo.title.isNotEmpty() && seo.title.length < 3 -> "Use at least 3 characters for the page title."
        seo.description.isNotEmpty() && seo.description.length < 10 -> "Write at least 10 characters for the description, or leave it empty."
        else -> null
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun shareTargets(url: String, title: String): List<ShareTarget> {
        val text = if (title.isNotEmpty()) "$title — $url" else url
        return listOf(
            ShareTarget("whatsapp", "WhatsApp", "https://wa.me/?text=${enc(text)}"),
            ShareTarget("x", "X", "https://x.com/intent/post?text=${enc(title.ifEmpty { "Take a look" })}&url=${enc(url)}"),
            ShareTarget("facebook", "Facebook", "https://www.facebook.com/sharer/sharer.php?u=${enc(url)}"),
            ShareTarget("telegram", "Telegram", "https://t.me/share/url?url=${enc(url)}&text=${enc(title)}"),
            ShareTarget("email", "Email", "mailto:?subject=${enc(title.ifEmpty { "My website" })}&body=${enc(text)}"),
        )
    }

    fun errorFixPrompt(errors: List<ErrorReport>): String {
        val lines = errors.take(10).joinToString("\n") { e ->
            val where = if (e.source.isNotEmpty()) " (${e.source}${if (e.line > 0) ":${e.line}" else ""})" else ""
            "- ${e.message}$where on ${e.page}, seen ${e.count}×"
        }
        return "Visitors of my published site hit these errors:\n$lines\nFind the cause in the code, fix it and check the preview. Don't publish yet."
    }
}

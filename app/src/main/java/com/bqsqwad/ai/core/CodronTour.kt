package com.bqsqwad.ai.core

/** A50 first-run tour of a BQ-Codron workspace. Same steps as the website's src/lib/codron-tour.ts. */
object CodronTour {
    const val VERSION = 1
    const val PREFS = "bq_codron_tour"
    const val KEY = "bq-codron-tour-v$VERSION"

    data class Step(val tab: String, val title: String, val body: String)

    val STEPS = listOf(
        Step("agent", "Tell BQ-Codron what to build",
            "Describe your website, app, game or tool in plain words. BQ-Codron plans it, writes the code, runs it and fixes errors, and tells you what it did."),
        Step("code", "Your files",
            "Every file BQ-Codron writes is here. Open one to read or edit it, search across files, and leave comments for your team."),
        Step("preview", "Try it live",
            "See your app running while it's being built, on a desktop, tablet or phone size."),
        Step("changes", "Review changes",
            "Check what changed in each file and keep or undo it. Versions lets you go back to any earlier point."),
        Step("publish", "Put it on the web",
            "Publish with one tap and share the link. See visitors, errors they hit and how your site looks in search results."),
    )

    fun shouldShow(seen: String?, canChat: Boolean): Boolean = canChat && seen != "done"

    fun clamp(i: Int): Int = i.coerceIn(0, STEPS.size - 1)
}

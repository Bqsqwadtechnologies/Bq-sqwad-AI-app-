package com.bqsqwad.ai.core

/**
 * BQ-Codron workspace notifications (mirror of the website's
 * src/lib/codron-notify.ts). Each person chooses, per workspace, which topics
 * they hear about or mutes the workspace. The server stores and enforces the
 * choices; the app only shows them.
 */
object CodronNotify {
    const val TASKS = "tasks"
    const val SHARING = "sharing"
    const val PUBLISHING = "publishing"
    const val ACTIVITY = "activity"

    val TOPICS = listOf(TASKS, SHARING, PUBLISHING, ACTIVITY)

    val TOPIC_LABEL = mapOf(
        TASKS to "Tasks",
        SHARING to "Sharing and roles",
        PUBLISHING to "Publishing",
        ACTIVITY to "Teammates' work",
    )

    val TOPIC_DESCRIPTION = mapOf(
        TASKS to "When BQ-Codron finishes a task, needs your answer or pauses.",
        SHARING to "When people or teams are added, removed or get a new role.",
        PUBLISHING to "When the site goes live, is updated or taken offline.",
        ACTIVITY to "When someone starts a task, restores a version or changes settings.",
    )

    data class Prefs(val muted: Boolean = false, val topics: Map<String, Boolean> = TOPICS.associateWith { true }) {
        fun wants(topic: String): Boolean = !muted && topics[topic] != false
        fun withTopic(topic: String, on: Boolean): Prefs =
            if (topic in TOPICS) copy(topics = topics + (topic to on)) else this
    }

    /** Any stored or server value becomes a complete, valid set (unknown topics are dropped). */
    fun normalize(muted: Any?, topics: Map<String, Any?>?): Prefs {
        val t = TOPICS.associateWith { topic -> topics?.get(topic) != false }
        return Prefs(muted = muted == true, topics = t)
    }

    /** Workspace tabs a notification link may open (same names as the website). */
    val DEEP_LINK_TABS = listOf(
        "agent", "code", "terminal", "preview", "changes", "publish", "versions", "tools", "search", "notifications", "console",
    )

    private val WS_LINK = Regex("^/codron\\?(?:[^#]*&)?ws=([A-Za-z0-9_-]{6,64})(?:[&#]|$)")

    /** Workspace id inside a /codron?ws=<id> link, or null. */
    fun workspaceIdFromLink(link: String?): String? = WS_LINK.find(link.orEmpty())?.groupValues?.get(1)

    /** Tab inside a /codron?…&tab=<name> link, or null when it isn't a known tab. */
    fun tabFromLink(link: String?): String? {
        val m = Regex("[?&]tab=([a-z]+)").find(link.orEmpty()) ?: return null
        return m.groupValues[1].takeIf { it in DEEP_LINK_TABS }
    }
}

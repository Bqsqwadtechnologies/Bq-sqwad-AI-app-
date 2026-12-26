package com.bqsqwad.ai.core

/**
 * Two-way Git sync, same rules as the website's `codron-gitsync.ts`: link a
 * workspace to GitHub, GitLab, Bitbucket or any HTTPS Git host; BQ-Codron
 * pushes after every task and pulls changes pushed to the repository. The
 * server does the real work; this only checks input and words the screen.
 */
object CodronGitSync {
    data class Provider(val id: String, val name: String, val canCreate: Boolean, val liveUpdates: Boolean, val repoHint: String)

    val PROVIDERS = listOf(
        Provider("github", "GitHub", true, true, "owner/repository"),
        Provider("gitlab", "GitLab", true, true, "group/project"),
        Provider("bitbucket", "Bitbucket", true, true, "workspace/repository"),
        Provider("git", "Other Git host", false, false, "https://git.example.com/you/project.git"),
    )

    fun provider(id: String): Provider = PROVIDERS.firstOrNull { it.id == id } ?: PROVIDERS[0]

    private val SAFE_PATH = Regex("^[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+){1,4}$")
    private val SAFE_BRANCH = Regex("^(?!-)(?!.*\\.\\.)[A-Za-z0-9._/-]{1,100}$")

    fun cleanBranch(raw: String?): String? {
        val b = raw?.trim().orEmpty().ifBlank { "main" }
        return b.takeIf { SAFE_BRANCH.matches(it) && !it.endsWith("/") && !it.endsWith(".lock") }
    }

    /** True when what the person typed looks like a repository for this host. */
    fun looksValid(providerId: String, input: String): Boolean {
        val raw = input.trim()
        if (raw.isEmpty() || raw.length > 300) return false
        if (providerId == "git") {
            if (!raw.startsWith("https://") || raw.substringAfter("https://").substringBefore("/").contains("@")) return false
            val path = raw.substringAfter("https://").substringAfter("/", "").removeSuffix(".git")
            return SAFE_PATH.matches(path)
        }
        val path = raw.replace(Regex("^https?://[^/]+/", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^git@[^:]+:", RegexOption.IGNORE_CASE), "").removeSuffix(".git").trimEnd('/')
        if (!SAFE_PATH.matches(path)) return false
        return providerId == "gitlab" || path.split("/").size == 2
    }
}

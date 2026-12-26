package com.bqsqwad.ai.core

/**
 * BQ-Codron workspace roles. Same rules as the website's codron-access.ts;
 * the server checks every action again, the app only hides what a role can't use.
 */
object CodronRoles {
    const val OWNER = "owner"
    const val ADMIN = "admin"
    const val EDITOR = "editor"
    const val VIEWER = "viewer"

    val ASSIGNABLE = listOf(ADMIN, EDITOR, VIEWER)

    private val RANK = mapOf(VIEWER to 1, EDITOR to 2, ADMIN to 3, OWNER to 4)

    private val MIN_ROLE = mapOf(
        "view" to VIEWER,
        "chat" to EDITOR,
        "edit" to EDITOR,
        "run" to EDITOR,
        "publish" to EDITOR,
        "secrets" to ADMIN,
        "settings" to ADMIN,
        "accounts" to ADMIN,
        "manage_people" to ADMIN,
        "delete" to OWNER,
    )

    fun normalize(role: String?): String = role?.lowercase()?.takeIf { it in RANK } ?: OWNER

    fun rank(role: String?): Int = RANK[role?.lowercase()] ?: 0

    fun can(role: String?, permission: String): Boolean {
        val r = RANK[role?.lowercase()] ?: return false
        val need = RANK[MIN_ROLE[permission] ?: return false] ?: return false
        return r >= need
    }

    /** Roles this person may hand out: owners give any, admins only below their own. */
    fun grantable(myRole: String): List<String> =
        if (myRole == OWNER) ASSIGNABLE else ASSIGNABLE.filter { rank(it) < rank(myRole) }

    fun label(role: String?): String = when (role?.lowercase()) {
        OWNER -> "Owner"
        ADMIN -> "Admin"
        EDITOR -> "Editor"
        VIEWER -> "Viewer"
        else -> "Member"
    }

    fun description(role: String?): String = when (role?.lowercase()) {
        OWNER -> "Full control, including deleting the workspace."
        ADMIN -> "Everything except deleting: people, teams, secrets, settings and GitHub."
        EDITOR -> "Chat with BQ-Codron, edit code, run, preview and publish."
        else -> "See files, changes, versions and progress. Can't change anything."
    }

    private val EMAIL = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")
    fun normalizeEmail(raw: String): String? = raw.trim().lowercase().takeIf { it.length <= 254 && EMAIL.matches(it) }

    /** Empty means no limit; otherwise a number of 0 or more. Returns null for invalid input. */
    fun parseLimit(raw: String): Result<Double?> {
        val t = raw.trim()
        if (t.isEmpty()) return Result.success(null)
        val n = t.toDoubleOrNull() ?: return Result.failure(IllegalArgumentException("Enter 0 or more, or leave it empty."))
        if (n < 0 || n > 1_000_000) return Result.failure(IllegalArgumentException("Enter 0 or more, or leave it empty."))
        return Result.success(n)
    }
}

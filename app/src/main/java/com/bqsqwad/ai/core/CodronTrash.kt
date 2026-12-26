package com.bqsqwad.ai.core

import java.time.Instant

/** A29 Trash: same rules as the website's src/lib/codron-trash.ts (30 days to restore). */
object CodronTrash {
    const val TRASH_DAYS = 30
    private const val DAY = 86_400_000L

    fun expiresAt(trashedAt: String): Long =
        runCatching { Instant.parse(trashedAt).toEpochMilli() + TRASH_DAYS * DAY }.getOrDefault(0L)

    fun daysLeft(trashedAt: String, now: Long): Int {
        val end = expiresAt(trashedAt)
        if (end == 0L) return 0
        return maxOf(0L, (end - now) / DAY).toInt()
    }

    fun isExpired(trashedAt: String, now: Long): Boolean {
        val end = expiresAt(trashedAt)
        return end != 0L && now >= end
    }

    fun label(trashedAt: String, now: Long): String {
        if (isExpired(trashedAt, now)) return "Being removed"
        val d = daysLeft(trashedAt, now)
        return when {
            d < 1 -> "Removed for good today"
            d == 1 -> "1 day left"
            else -> "$d days left"
        }
    }
}

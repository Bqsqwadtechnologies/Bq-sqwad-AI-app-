package com.bqsqwad.ai.core

/**
 * A15 idle auto-pause notice. Same rules as the website's src/lib/codron-idle.ts:
 * warn 2 minutes before the workspace's auto-stop window ends (or halfway for
 * short windows), then treat it as paused. Based on real taps and typing,
 * not on background refreshes.
 */
object CodronIdle {
    enum class Phase { Active, Warning, Idle }
    const val AUTO_STOP_MINUTES = 10
    private const val WARNING_LEAD_MS = 2 * 60_000L

    data class State(val phase: Phase, val secondsLeft: Int)

    fun state(lastInputAt: Long, now: Long, autoStopMinutes: Int = AUTO_STOP_MINUTES): State {
        val window = autoStopMinutes.coerceAtLeast(1) * 60_000L
        val quiet = (now - lastInputAt).coerceAtLeast(0)
        val left = window - quiet
        if (left <= 0) return State(Phase.Idle, 0)
        val warnAt = maxOf(window - WARNING_LEAD_MS, window / 2)
        return State(if (quiet >= warnAt) Phase.Warning else Phase.Active, ((left + 999) / 1000).toInt())
    }

    fun countdown(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }
}

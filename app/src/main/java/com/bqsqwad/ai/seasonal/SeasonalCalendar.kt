package com.bqsqwad.ai.seasonal

import java.util.Calendar
import kotlin.math.ceil

/** The seasonal moment the app is in, worked out from the user's own device clock and time zone. */
enum class SeasonPhase { NONE, CHRISTMAS, COUNTDOWN, CELEBRATION, NEW_YEAR }

/**
 * Yearly calendar for the BQ Sqwad seasonal decorations.
 *
 * - Christmas: from 15 December every year until the New Year countdown.
 * - Countdown: the last 20 seconds before midnight on 31 December (20 down to 1).
 * - Celebration: the first seconds of 1 January, when the Happy New Year splash shows.
 * - New Year: the rest of January and February. Decorations are gone from 1 March.
 */
object SeasonalCalendar {
    const val CHRISTMAS_START_DAY = 15
    const val COUNTDOWN_SECONDS = 20
    const val CELEBRATION_MILLIS = 12_000L

    fun phaseAt(now: Long = System.currentTimeMillis()): SeasonPhase {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val month = cal.get(Calendar.MONTH)
        val day = cal.get(Calendar.DAY_OF_MONTH)
        return when {
            month == Calendar.DECEMBER && day >= CHRISTMAS_START_DAY ->
                if (nextNewYearMillis(now) - now <= COUNTDOWN_SECONDS * 1000L) SeasonPhase.COUNTDOWN
                else SeasonPhase.CHRISTMAS
            month == Calendar.JANUARY || month == Calendar.FEBRUARY ->
                if (now - newYearStartMillis(cal.get(Calendar.YEAR)) < CELEBRATION_MILLIS) SeasonPhase.CELEBRATION
                else SeasonPhase.NEW_YEAR
            else -> SeasonPhase.NONE
        }
    }

    fun isChristmasLook(phase: SeasonPhase) = phase == SeasonPhase.CHRISTMAS || phase == SeasonPhase.COUNTDOWN
    fun isNewYearLook(phase: SeasonPhase) = phase == SeasonPhase.CELEBRATION || phase == SeasonPhase.NEW_YEAR

    fun yearOf(now: Long): Int = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)

    /** The year being welcomed: next year during December, the current year in January and February. */
    fun celebratedYear(now: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val year = cal.get(Calendar.YEAR)
        return if (cal.get(Calendar.MONTH) == Calendar.DECEMBER) year + 1 else year
    }

    fun newYearStartMillis(year: Int): Long = at(year, Calendar.JANUARY, 1, 0, 0, 0)

    fun nextNewYearMillis(now: Long): Long = newYearStartMillis(yearOf(now) + 1)

    fun secondsToNewYear(now: Long): Int =
        ceil((nextNewYearMillis(now) - now) / 1000.0).toInt().coerceAtLeast(0)

    fun christmasLetterMillis(year: Int): Long = at(year, Calendar.DECEMBER, CHRISTMAS_START_DAY, 9, 0, 0)

    fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month, day, hour, minute, second)
        }.timeInMillis
}

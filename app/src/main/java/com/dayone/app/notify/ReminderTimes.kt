package com.dayone.app.notify

import com.dayone.app.data.StreakCalculator
import java.time.LocalDateTime
import java.time.LocalTime

/** When reminders fire, as plain date maths with no Android in it so it can be tested. */
object ReminderTimes {

    const val MIN_NAG_MINUTES = 5

    /**
     * The next time [minuteOfDay] comes round on a scheduled weekday: today if it hasn't
     * passed yet, otherwise the next active day. Null when no days are selected.
     */
    fun nextOccurrence(now: LocalDateTime, minuteOfDay: Int, activeDaysMask: Int): LocalDateTime? {
        val time = timeOf(minuteOfDay)
        val from = if (now.toLocalDate().atTime(time).isAfter(now)) now.toLocalDate()
        else now.toLocalDate().plusDays(1)
        return StreakCalculator.nextActiveDay(from, activeDaysMask)?.atTime(time)
    }

    /**
     * The next repeat, or null once the day's cut-off has passed. "Stop at 00:00" reads as
     * the end of the day; taken literally it would be before the first reminder and quietly
     * switch repeats off.
     */
    fun nextNag(now: LocalDateTime, intervalMinutes: Int, untilMinuteOfDay: Int): LocalDateTime? {
        val next = now.plusMinutes(intervalMinutes.coerceAtLeast(MIN_NAG_MINUTES).toLong())
        val cutoff = if (untilMinuteOfDay <= 0) now.toLocalDate().plusDays(1).atStartOfDay()
        else now.toLocalDate().atTime(timeOf(untilMinuteOfDay))
        return next.takeUnless { it.isAfter(cutoff) || it.toLocalDate() != now.toLocalDate() }
    }

    private fun timeOf(minuteOfDay: Int): LocalTime {
        val minute = minuteOfDay.coerceIn(0, 24 * 60 - 1)
        return LocalTime.of(minute / 60, minute % 60)
    }
}

package com.dayone.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * A birthday is a calendar date, but it is stored as epoch millis - and the two ways it
 * has been written over the app's life don't agree:
 *
 * - 1.x stored midnight in the phone's own time zone.
 * - 2.x stores what the date picker returns, which is midnight **UTC**.
 *
 * Reading a UTC midnight in, say, New York lands on the evening before, so the date shown
 * (and the age burned into videos) was a day early anywhere west of Greenwich. Anything
 * that falls exactly on a UTC midnight is therefore read as UTC, and anything else as the
 * local midnight an old install wrote. New values are always written as UTC midnight.
 */
object Birthdays {

    private const val DAY_MILLIS = 86_400_000L

    fun toDate(millis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate {
        val storedAs = if (Math.floorMod(millis, DAY_MILLIS) == 0L) ZoneOffset.UTC else zone
        return Instant.ofEpochMilli(millis).atZone(storedAs).toLocalDate()
    }

    fun toMillis(date: LocalDate): Long = date.toEpochDay() * DAY_MILLIS

    /**
     * Whole years from two up. Under that, "Age 0" for twelve months running says nothing
     * about a baby, so it counts months, and days for the first month. Null before birth.
     */
    fun ageLabel(birth: LocalDate, on: LocalDate): String? {
        if (on.isBefore(birth)) return null
        val years = ChronoUnit.YEARS.between(birth, on)
        if (years >= 2) return "Age $years"
        val months = ChronoUnit.MONTHS.between(birth, on)
        if (months >= 1) return if (months == 1L) "1 month old" else "$months months old"
        val days = ChronoUnit.DAYS.between(birth, on)
        return if (days == 1L) "1 day old" else "$days days old"
    }
}

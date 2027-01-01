package com.dayone.app

import com.dayone.app.data.Birthdays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class BirthdaysTest {

    private val born: LocalDate = LocalDate.of(1990, 5, 17)

    @Test
    fun `a date picker birthday is the same day in every time zone`() {
        val stored = Birthdays.toMillis(born)
        listOf("America/Los_Angeles", "America/New_York", "UTC", "Europe/London", "Asia/Tokyo", "Pacific/Auckland")
            .forEach { assertEquals(it, born, Birthdays.toDate(stored, ZoneId.of(it))) }
    }

    @Test
    fun `a birthday stored by 1x as local midnight still reads correctly`() {
        listOf("America/Los_Angeles", "America/New_York", "Asia/Tokyo", "Asia/Kolkata").forEach {
            val zone = ZoneId.of(it)
            val stored = born.atStartOfDay(zone).toInstant().toEpochMilli()
            assertEquals(it, born, Birthdays.toDate(stored, zone))
        }
    }

    @Test
    fun `birthdays before 1970 survive the round trip`() {
        val old = LocalDate.of(1934, 1, 2)
        assertEquals(old, Birthdays.toDate(Birthdays.toMillis(old), ZoneId.of("America/New_York")))
    }

    @Test
    fun `age is in years for adults and finer for babies`() {
        assertEquals("Age 33", Birthdays.ageLabel(born, LocalDate.of(2024, 5, 16)))
        assertEquals("Age 34", Birthdays.ageLabel(born, LocalDate.of(2024, 5, 17)))
        assertEquals("0 days old", Birthdays.ageLabel(born, born))
        assertEquals("1 day old", Birthdays.ageLabel(born, born.plusDays(1)))
        assertEquals("1 month old", Birthdays.ageLabel(born, born.plusMonths(1)))
        assertEquals("23 months old", Birthdays.ageLabel(born, born.plusMonths(23)))
        assertEquals("Age 2", Birthdays.ageLabel(born, born.plusYears(2)))
    }

    @Test
    fun `no age before birth`() {
        assertNull(Birthdays.ageLabel(born, born.minusDays(1)))
    }
}

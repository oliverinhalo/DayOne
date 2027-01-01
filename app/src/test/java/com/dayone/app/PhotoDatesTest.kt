package com.dayone.app

import com.dayone.app.data.PhotoDates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PhotoDatesTest {

    private val today: LocalDate = LocalDate.of(2025, 3, 1)
    private fun read(name: String) = PhotoDates.fromFileName(name, latest = today)

    @Test
    fun `reads the names DayOne and common cameras use`() {
        val day = LocalDate.of(2024, 6, 1)
        listOf(
            "19875_2024-06-01.jpg", "IMG_20240601_083000.jpg", "PXL_20240601_083000123.jpg",
            "20240601083000.jpg", "20240601.jpg", "Screenshot_2024-06-01-08-30-00.png",
            "WhatsApp Image 2024-06-01 at 08.30.00.jpeg", "IMG-20240601-WA0001.jpg"
        ).forEach { assertEquals(it, day, read(it)) }
    }

    @Test
    fun `numbers that only look like dates are left alone`() {
        listOf(
            "1717230600123.jpg",        // milliseconds since 1970
            "IMG_20241399.jpg",         // month 13
            "20240230.jpg",             // 30 February
            "photo.jpg", "", "120240601.jpg"
        ).forEach { assertNull(it, read(it)) }
    }

    @Test
    fun `a date in the future is not a photo date`() {
        assertNull(read("IMG_20990101_000000.jpg"))
        assertEquals(today, read("2025-03-01.jpg"))
    }

    @Test
    fun `the first usable date wins`() {
        assertEquals(LocalDate.of(2024, 6, 1), read("2099-01-01_2024-06-01.jpg"))
    }
}

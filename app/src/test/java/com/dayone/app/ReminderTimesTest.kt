package com.dayone.app

import com.dayone.app.data.db.Weekdays
import com.dayone.app.notify.ReminderTimes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class ReminderTimesTest {

    private fun at(text: String): LocalDateTime = LocalDateTime.parse(text)

    @Test
    fun `today if the time is still ahead, otherwise tomorrow`() {
        assertEquals(at("2024-06-03T08:00"), ReminderTimes.nextOccurrence(at("2024-06-03T07:59"), 480, Weekdays.ALL))
        assertEquals(at("2024-06-04T08:00"), ReminderTimes.nextOccurrence(at("2024-06-03T08:00"), 480, Weekdays.ALL))
        assertEquals(at("2024-06-04T08:00"), ReminderTimes.nextOccurrence(at("2024-06-03T21:00"), 480, Weekdays.ALL))
    }

    @Test
    fun `rest days are stepped over`() {
        // 2024-06-07 is a Friday.
        assertEquals(at("2024-06-10T08:00"), ReminderTimes.nextOccurrence(at("2024-06-07T09:00"), 480, Weekdays.WEEKDAYS))
        assertEquals(at("2024-06-08T08:00"), ReminderTimes.nextOccurrence(at("2024-06-07T09:00"), 480, Weekdays.WEEKENDS))
    }

    @Test
    fun `no days means no reminder`() {
        assertNull(ReminderTimes.nextOccurrence(at("2024-06-07T09:00"), 480, 0))
    }

    @Test
    fun `repeats stop at the cut-off`() {
        assertEquals(at("2024-06-03T08:45"), ReminderTimes.nextNag(at("2024-06-03T08:00"), 45, 1320))
        assertEquals(at("2024-06-03T22:00"), ReminderTimes.nextNag(at("2024-06-03T21:15"), 45, 1320))
        assertNull(ReminderTimes.nextNag(at("2024-06-03T21:16"), 45, 1320))
    }

    @Test
    fun `repeats never run into the next day`() {
        assertNull(ReminderTimes.nextNag(at("2024-06-03T23:30"), 45, 1439))
        assertNull(ReminderTimes.nextNag(at("2024-06-03T23:30"), 45, 0))
    }

    @Test
    fun `stopping at midnight means the end of the day`() {
        assertEquals(at("2024-06-03T08:45"), ReminderTimes.nextNag(at("2024-06-03T08:00"), 45, 0))
    }
}

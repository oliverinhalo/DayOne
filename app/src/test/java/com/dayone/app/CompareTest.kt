package com.dayone.app

import com.dayone.app.ui.screens.gapLabel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class CompareTest {

    private val start: LocalDate = LocalDate.of(2023, 1, 10)

    @Test
    fun `the gap is described the same way round either way`() {
        listOf(
            0L to "Same day", 1L to "1 day apart", 45L to "45 days apart",
            120L to "4 months apart", 365L to "1 year apart", 800L to "2 years, 2 months apart"
        ).forEach { (days, label) ->
            assertEquals(label, gapLabel(start, start.plusDays(days)))
            assertEquals(label, gapLabel(start.plusDays(days), start))
        }
    }
}

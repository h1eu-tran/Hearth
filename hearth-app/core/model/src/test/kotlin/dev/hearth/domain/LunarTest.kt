package dev.hearth.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LunarTest {
    private fun at(y: Int, m: Int, d: Int) = Lunar.of(LocalDate.of(y, m, d))

    @Test fun tetFallsOnTheFirstOfTheFirstMonth() {
        assertEquals(LunarDate(1, 1, 2024, false), at(2024, 2, 10))
        assertEquals(LunarDate(1, 1, 2025, false), at(2025, 1, 29))
        assertEquals(LunarDate(1, 1, 2026, false), at(2026, 2, 17))
    }

    @Test fun theDayBeforeTetBelongsToTheOldYear() {
        val eve = at(2025, 1, 28)
        assertEquals(12, eve.month)
        assertEquals(2024, eve.year)
    }

    @Test fun midAutumnAndLeapMonth() {
        // Trung thu 2025 was 6 October; 2025 has a leap sixth month starting 25 July.
        assertEquals(LunarDate(15, 8, 2025, false), at(2025, 10, 6))
        assertEquals(LunarDate(1, 6, 2025, true), at(2025, 7, 25))
    }

    @Test fun yearNames() {
        assertEquals("Ất Tỵ", LunarDate(1, 1, 2025, false).yearName)
        assertEquals("Bính Ngọ", LunarDate(1, 1, 2026, false).yearName)
    }

    @Test fun holidays() {
        assertEquals("Tết Nguyên đán", Holidays.on(LocalDate.of(2026, 2, 17)))
        assertEquals("Quốc khánh", Holidays.on(LocalDate.of(2026, 9, 2)))
        val next = Holidays.next(LocalDate.of(2026, 12, 14))!!
        assertTrue(next.name, next.date >= LocalDate.of(2026, 12, 14))
        assertEquals(LocalDate.of(2026, 12, 24), next.date)
    }
}

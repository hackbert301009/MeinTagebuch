package org.hackbert.lovetagebuch.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class SpecialDaysTest {
    private fun item(date: String, today: String, yearly: Boolean = true) = SpecialDayItem(
        SpecialDay(kind = SpecialKind.TOGETHER, title = "", epochDay = LocalDate.parse(date).toEpochDay(), yearly = yearly),
        LocalDate.parse(today)
    )

    private fun check(item: SpecialDayItem, since: Long, until: Long?, years: Int) =
        assertEquals(Triple(since, until, years), Triple(item.daysSince, item.daysUntil, item.years))

    @Test
    fun zaehltTageUndJahre() {
        check(item("2024-03-14", "2027-03-02"), 1083, 12, 3)
        check(item("2024-03-14", "2027-03-14"), 1095, 0, 3)
        check(item("2024-03-14", "2027-03-15"), 1096, 365, 4)
        check(item("2027-03-14", "2027-03-14"), 0, 0, 0)
        check(item("2027-03-14", "2027-03-10"), -4, 4, 0)
        check(item("2024-12-31", "2027-01-01"), 731, 364, 3)
    }

    @Test
    fun einmaligesIstDanachVorbei() {
        check(item("2027-03-14", "2027-03-13", yearly = false), -1, 1, 0)
        check(item("2027-03-14", "2027-03-14", yearly = false), 0, 0, 0)
        val past = item("2027-03-14", "2027-03-20", yearly = false)
        check(past, 6, null, 0)
        assertNull(past.next)
    }

    @Test
    fun schalttagHatJedesJahrEinenTermin() {
        check(item("2024-02-29", "2027-02-28"), 1095, 0, 3)
        check(item("2024-02-29", "2027-03-01"), 1096, 365, 4)
        assertEquals(LocalDate.parse("2028-02-29"), item("2024-02-29", "2027-03-01").next)
    }
}

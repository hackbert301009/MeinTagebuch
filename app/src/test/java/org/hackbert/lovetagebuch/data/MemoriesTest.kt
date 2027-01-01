package org.hackbert.lovetagebuch.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class MemoriesTest {
    private fun item(text: String, day: String, hour: Int = 12) = DiaryItem(
        DiaryEntry(
            text = text,
            createdAt = LocalDate.parse(day).atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        ),
        partnerName = null
    )

    private fun find(today: String, vararg items: DiaryItem) = Memory.find(items.toList(), LocalDate.parse(today))
    private fun search(query: String, vararg texts: String) =
        DiarySearch.filter(texts.map { item(it, "2026-05-01") }, query, null).map { it.entry.text }

    @Test
    fun erinnertAnDenAeltestenJahrestag() {
        val memory = find(
            "2027-03-14", item("letztes Jahr", "2026-03-14"), item("abends", "2024-03-14", 20),
            item("morgens", "2024-03-14", 8), item("anderer Tag", "2020-03-15"), item("halbes Jahr", "2026-09-14")
        )!!
        assertEquals("morgens", memory.item.entry.text)
        assertEquals(3 to 0, memory.years to memory.months)
        assertEquals(LocalDate.parse("2024-03-14"), memory.day)
    }

    @Test
    fun imErstenJahrZaehlenMonate() {
        val items = arrayOf(item("sechs", "2026-09-14"), item("eins", "2027-02-14"))
        assertEquals(6, find("2027-03-14", *items)!!.months)
        assertEquals(1, find("2027-03-14", items[1])!!.months)
        assertNull(find("2027-03-15", *items))
    }

    @Test
    fun heuteUndZukunftSindKeineErinnerung() {
        assertNull(find("2027-03-14", item("heute", "2027-03-14"), item("Uhr verstellt", "2028-03-14")))
        assertNull(find("2027-03-14"))
    }

    @Test
    fun schalttagUndMonatsende() {
        val leap = item("Schalttag", "2024-02-29")
        assertEquals(3, find("2027-02-28", leap)!!.years)
        assertEquals(4, find("2028-02-29", leap)!!.years)
        assertNull(find("2028-02-28", leap))
        assertEquals(1, find("2027-02-28", item("31. Januar", "2027-01-31"))!!.months)
    }

    @Test
    fun sucheFindetUnabhaengigVonSchreibweise() {
        val texts = arrayOf("Liebe Grüße vom See", "GRÜSSE aus Köln", "Café am Morgen")
        assertEquals(texts.take(2), search("grüße", *texts))
        assertEquals(texts.take(2), search("grusse", *texts))
        assertEquals(texts.take(1), search("  see   LIEBE ", *texts))
        assertEquals(texts.takeLast(1), search("cafe", *texts))
        assertTrue(search("see köln", *texts).isEmpty())
        assertEquals(texts.toList(), search("   ", *texts))
        // Sonderzeichen sind Text, kein Muster.
        assertEquals(listOf("100 % (echt)"), search("% (", "100 % (echt)", "100 Prozent"))
    }

    @Test
    fun tagGiltVonMitternachtBisMitternacht() {
        val items = listOf(item("davor", "2026-04-30", 23), item("früh", "2026-05-01", 0), item("spät", "2026-05-01", 23), item("danach", "2026-05-02", 0))
        val day = LocalDate.parse("2026-05-01")
        assertEquals(listOf("früh", "spät"), DiarySearch.filter(items, "", day).map { it.entry.text })
        assertEquals(listOf("spät"), DiarySearch.filter(items, "spät", day).map { it.entry.text })
        assertSame(items, DiarySearch.filter(items, "", null))
    }

    @Test
    fun vieleJahreBleibenFluessig() {
        val text = "Heute war ein schöner Tag mit Kaffee, Spaziergang und vielen Grüßen. ".repeat(10)
        val start = LocalDate.parse("2017-01-01")
        val items = (0L until 3650).map { item("$it $text", start.plusDays(it).toString()) }
        DiarySearch.filter(items, "warmlaufen", null)
        val before = System.nanoTime()
        assertEquals(1, DiarySearch.filter(items, "1234 kaffee", null).size)
        Memory.find(items, LocalDate.parse("2027-01-01"))
        val millis = (System.nanoTime() - before) / 1_000_000
        println("Zehn Jahre durchsucht in $millis ms")
        assertTrue("Dauert $millis ms", millis < 1_000)
    }
}

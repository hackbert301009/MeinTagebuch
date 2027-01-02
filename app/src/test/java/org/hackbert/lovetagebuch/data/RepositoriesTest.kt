package org.hackbert.lovetagebuch.data

import kotlinx.coroutines.flow.first
import org.hackbert.lovetagebuch.memoryDatabase
import org.hackbert.lovetagebuch.runApp
import org.hackbert.lovetagebuch.testApp
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class RepositoriesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val db = memoryDatabase()
    private var now = at(2026, 3, 10, 12, 0)

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int) =
        LocalDateTime.of(year, month, day, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @After
    fun close() = db.close()

    @Test
    fun eintraegeStehenNeuesteZuerst() = runApp {
        val diary = DiaryRepository(db) { now++ }
        diary.create("  erster  ", shared = false)
        diary.create("zweiter", shared = false)
        assertEquals(listOf("zweiter", "erster"), diary.items.first().map { it.entry.text })
        assertTrue(diary.items.first().all { it.isPrivate })
    }

    @Test
    fun bearbeitenBehaeltDatumUndLoeschenLaesstSichZuruecknehmen() = runApp {
        val diary = DiaryRepository(db) { now }
        val entry = diary.create("vorher", shared = false)
        now += 60_000
        diary.update(entry.id, "nachher")
        val changed = diary.get(entry.id)!!
        assertEquals("nachher", changed.text)
        assertEquals(entry.createdAt, changed.createdAt)

        val old = diary.delete(entry.id)!!
        assertNull(diary.get(entry.id))
        diary.restore(old)
        assertEquals("nachher", diary.get(entry.id)!!.text)
    }

    @Test
    fun jedeAenderungBekommtEineNeueRevisionAuchWennDieUhrZurueckspringt() = runApp {
        val diary = DiaryRepository(db) { now }
        val entry = diary.create("a", shared = false)
        now -= 3_600_000
        diary.update(entry.id, "b")
        assertTrue(diary.get(entry.id)!!.updatedAt > entry.updatedAt)
    }

    @Test
    fun gedankenZaehlenProTagBisMitternacht() = runApp {
        val thoughts = ThoughtRepository(db) { now }
        now = at(2026, 3, 9, 23, 59)
        thoughts.think()
        now = at(2026, 3, 10, 0, 0)
        assertEquals(0, thoughts.today.first().mine)
        thoughts.think()
        thoughts.think()
        assertEquals(2, thoughts.today.first().mine)
        assertEquals(3, thoughts.total.first())
        assertEquals(listOf(DayCount("2026-03-10", 2), DayCount("2026-03-09", 1)), thoughts.days.first())
    }

    @Test
    fun fotosWerdenUnveraendertKopiertUndBeimLoeschenEntfernt() = runApp {
        val folder = File(temp.root, "photos")
        val photos = PhotoRepository(db, folder)
        val bytes = ByteArray(200_000) { it.toByte() }
        val photo = photos.add { bytes.inputStream() }
        photos.describe(photo.id, " am See ")
        assertEquals("am See", photos.get(photo.id)!!.description)
        assertArrayEquals(bytes, photos.file(photo).readBytes())
        photos.delete(photo.id)
        assertEquals(emptyList<Photo>(), photos.photos.first())
        assertEquals(0, folder.listFiles()!!.size)
    }

    @Test
    fun abgebrochenesKopierenHinterlaesstNichts() = runApp {
        val folder = File(temp.root, "photos")
        val photos = PhotoRepository(db, folder)
        val broken = object : InputStream() {
            private var left = 50_000
            override fun read(): Int = if (left-- > 0) 1 else throw IOException("Karte entfernt")
        }
        for (source in listOf<() -> InputStream?>({ broken }, { null }, { ByteArray(0).inputStream() })) {
            try {
                photos.add(open = source)
                fail("Hätte scheitern müssen")
            } catch (_: IOException) {
            }
        }
        assertEquals(emptyList<Photo>(), photos.photos.first())
        assertEquals(0, folder.listFiles()!!.size)
    }

    @Test
    fun entwuerfeUeberlebenBisSieVerworfenWerden() {
        val preferences = Preferences(testApp)
        preferences.saveDraft("neu", "angefangen")
        assertEquals("angefangen", Preferences(testApp).draft("neu"))
        preferences.saveDraft("neu", "  ")
        assertNull(preferences.draft("neu"))
        preferences.myName = "  " + "x".repeat(60)
        assertEquals(40, preferences.myName.length)
    }
}

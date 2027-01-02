package org.hackbert.lovetagebuch.data

import kotlinx.coroutines.flow.first
import org.hackbert.lovetagebuch.memoryDatabase
import org.hackbert.lovetagebuch.runApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class EntryPhotosTest {
    @get:Rule
    val temp = TemporaryFolder()
    private val db = memoryDatabase()
    private var now = 1_000L
    private val photos by lazy { PhotoRepository(db, File(temp.root, "photos")) { now++ } }
    private val diary = DiaryRepository(db) { now++ }

    @After
    fun tearDown() = db.close()

    private suspend fun add(owner: String? = null) = photos.add(owner) { byteArrayOf(1).inputStream() }.id
    private suspend fun gallery() = photos.photos.first().map { it.id }
    private suspend fun shown() = diary.items.first().map { item -> item.photos.sortedBy { it.createdAt }.map { it.id } }

    @Test
    fun entwurfWirdErstBeimSpeichernSichtbar() = runApp {
        val loose = add()
        val draft = Photo.draftOwner(null)
        val picked = listOf(add(draft), add(draft))
        assertEquals(listOf(loose), gallery())
        assertEquals(picked, photos.ofEntry(null).first().map { it.id })

        val entry = diary.create("am See", shared = false, draftOf = draft)
        assertEquals(listOf(picked), shown())
        assertEquals(3, gallery().size)
        assertTrue(photos.ofEntry(null).first().isEmpty())
        assertEquals(picked, photos.ofEntry(entry.id).first().map { it.id })
    }

    @Test
    fun bearbeitenNimmtHinzuUndLoestHeraus() = runApp {
        val entry = diary.create("alt", shared = false)
        val first = add(Photo.draftOwner(entry.id))
        assertTrue(diary.update(entry.id, "neu"))
        val second = add(Photo.draftOwner(entry.id))
        assertEquals("Noch nicht gespeichert", listOf(listOf(first)), shown())
        assertTrue(diary.update(entry.id, "neuer", removedPhotos = setOf(first)))
        assertEquals(listOf(listOf(second)), shown())
        assertEquals("Bleibt in der Galerie", setOf(first, second), gallery().toSet())
    }

    @Test
    fun loeschenLaesstFotosInDerGalerieUndRueckgaengigBringtSieZurueck() = runApp {
        val entry = diary.create("weg", shared = false)
        val saved = add(Photo.draftOwner(entry.id))
        diary.update(entry.id, "weg")
        val unsaved = add(Photo.draftOwner(entry.id))
        val old = diary.delete(entry.id)!!
        assertEquals(setOf(saved, unsaved), gallery().toSet())
        diary.restore(old)
        assertEquals(listOf(listOf(saved)), shown())
        photos.delete(saved)
        assertEquals(listOf(emptyList<String>()), shown())
    }

    @Test
    fun verwaisterEntwurfTauchtInDerGalerieAuf() = runApp {
        val lost = add(Photo.draftOwner("gibt-es-nicht"))
        assertEquals(listOf(lost), gallery())
        add(Photo.draftOwner(null))
        assertEquals(listOf(lost), gallery())
    }

    @Test
    fun sucheFindetAuchBeschreibungen() = runApp {
        diary.create("Urlaub", shared = false, draftOf = Photo.draftOwner(null).also { photos.describe(add(it), "Leuchtturm") })
        diary.create("Alltag", shared = false)
        val items = diary.items.first()
        assertEquals(listOf("Urlaub"), DiarySearch.filter(items, "leuchtturm", null).map { it.entry.text })
        assertEquals(1, DiarySearch.filter(items, "urlaub leucht", null).size)
        assertNull(DiarySearch.filter(items, "urlaubleucht", null).firstOrNull())
    }
}

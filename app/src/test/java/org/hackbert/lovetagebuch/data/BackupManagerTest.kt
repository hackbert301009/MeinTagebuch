package org.hackbert.lovetagebuch.data

import kotlinx.coroutines.flow.first
import org.hackbert.lovetagebuch.memoryDatabase
import org.hackbert.lovetagebuch.runApp
import org.hackbert.lovetagebuch.testApp
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class BackupManagerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private inner class Device(name: String) {
        val db = memoryDatabase()
        val folder = File(temp.root, name)
        val photos = PhotoRepository(db, File(folder, "photos"))
        val preferences = Preferences(
            testApp.createAttributionContext(null).let { base ->
                object : android.content.ContextWrapper(base) {
                    override fun getSharedPreferences(file: String, mode: Int) =
                        base.getSharedPreferences("$name-$file", mode)
                }
            }
        )
        val diary = DiaryRepository(db)
        val backup = BackupManager(db, photos, preferences)
        suspend fun export() = ByteArrayOutputStream().also { bytes -> backup.export { bytes } }.toByteArray()
        suspend fun import(bytes: ByteArray) = backup.import(File(folder, "cache")) { bytes.inputStream() }
    }

    private val couple = Space("paar", SpaceStatus.ACTIVE, "ich", "du", "Tom", createdAt = 1)

    private suspend fun Device.fill(): ByteArray {
        db.spaces().save(couple)
        db.diary().save(DiaryEntry("a", text = "privat 🌸\n\"zwei\" Zeilen", createdAt = 10))
        db.diary().save(DiaryEntry("b", "paar", true, "von mir", 20, syncState = SyncState.SYNCED))
        db.diary().save(DiaryEntry("c", "paar", false, "von Tom", 30, syncState = SyncState.SYNCED))
        db.thoughts().insert(Thought("t", createdAt = 40))
        preferences.myName = "Lena"
        preferences.aboutMe = "Mag Kaffee"
        photos.describe(photos.add { byteArrayOf(1, 2, 3).inputStream() }.id, "am See")
        return export()
    }

    @Test
    fun allesKommtAufEinemNeuenHandyWiederAn() = runApp {
        val file = Device("alt").fill()
        val device = Device("neu")
        assertEquals(BackupManager.Summary(3, 1), device.import(file))

        val items = device.diary.items.first()
        assertEquals(listOf("von Tom", "von mir", "privat 🌸\n\"zwei\" Zeilen"), items.map { it.entry.text })
        assertEquals("Tom", items.first().partnerName)
        assertFalse(items.first().entry.isMine)
        assertTrue(items.all { it.entry.syncState == SyncState.LOCAL })
        val photo = device.photos.photos.first().single()
        assertEquals("am See", photo.description)
        assertArrayEquals(byteArrayOf(1, 2, 3), device.photos.file(photo).readBytes())
        assertEquals(1, device.db.thoughts().all().size)
        assertEquals("Lena", device.preferences.myName)
        assertEquals("Mag Kaffee", device.preferences.aboutMe)
        // Die Verbindung selbst lässt sich nicht aus einer Datei wiederbeleben.
        assertNull(device.db.spaces().current())
    }

    @Test
    fun zweimalEinlesenVerdoppeltNichts() = runApp {
        val device = Device("neu")
        val file = Device("alt").fill()
        device.import(file)
        assertEquals(BackupManager.Summary(0, 0), device.import(file))
        assertEquals(3, device.diary.items.first().size)
        assertEquals(1, device.db.thoughts().all().size)
    }

    @Test
    fun fehlendeBilddateienKommenZurueck() = runApp {
        // So sieht es nach einer Google-Sicherung aus: Datenbank da, Bilder nicht.
        val device = Device("alt")
        val file = device.fill()
        val photo = device.photos.photos.first().single()
        device.photos.describe(photo.id, "neuer Text")
        device.photos.file(photo).delete()
        assertEquals(BackupManager.Summary(0, 1), device.import(file))
        val restored = device.photos.photos.first().single()
        assertEquals("neuer Text", restored.description)
        assertArrayEquals(byteArrayOf(1, 2, 3), device.photos.file(restored).readBytes())
    }

    @Test
    fun neueresAufDemHandyBleibt() = runApp {
        val device = Device("alt")
        val file = device.fill()
        device.diary.update("a", "später geändert")
        device.import(file)
        assertEquals("später geändert", device.diary.get("a")!!.text)
    }

    @Test
    fun geloeschterGeteilterEintragKommtNurPrivatZurueck() = runApp {
        val device = Device("alt")
        val file = device.fill()
        device.diary.delete("b")
        device.db.diary().delete("b")
        repeat(2) { device.import(file) }
        val restored = device.diary.items.first().filter { it.entry.text == "von mir" }
        assertEquals(1, restored.size)
        assertTrue(restored.single().isPrivate)
        assertEquals(SyncState.LOCAL, restored.single().entry.syncState)
    }

    @Test
    fun fremdeOderKaputteDateienAendernNichts() = runApp {
        val good = Device("alt").fill()
        val device = Device("neu")
        val bad = mapOf(
            "kein ZIP" to "Hallo".toByteArray(),
            "leer" to ByteArray(0),
            "abgeschnitten" to good.copyOf(good.size / 2),
            "ohne Daten" to zip("photos/x.img" to "x"),
            "kein JSON" to zip("data.json" to "{kaputt"),
            "neuere Version" to zip("data.json" to "{\"format\": 99}"),
            "Felder fehlen" to zip("data.json" to "{\"format\": 1, \"entries\": [{}]}")
        )
        for ((name, bytes) in bad) {
            try {
                device.import(bytes)
                fail("Angenommen: $name")
            } catch (_: InvalidBackupException) {
            }
        }
        assertEquals(0, device.diary.items.first().size)
        assertEquals(0, device.photos.photos.first().size)
    }

    @Test
    fun pfadeInDerDateiKoennenNichtAusbrechen() = runApp {
        val device = Device("neu")
        val photo = JSONObject().put("id", "../../boese").put("description", "").put("createdAt", 1)
        val data = JSONObject().put("format", 1).put("connections", org.json.JSONArray())
            .put("entries", org.json.JSONArray()).put("thoughts", org.json.JSONArray())
            .put("photos", org.json.JSONArray().put(photo))
        try {
            device.import(zip("../../boese.img" to "x", "photos/../../boese.img" to "x", "data.json" to data.toString()))
            fail("Angenommen")
        } catch (_: InvalidBackupException) {
        }
        assertTrue(temp.root.walk().none { it.name.startsWith("boese") })
    }

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()
}

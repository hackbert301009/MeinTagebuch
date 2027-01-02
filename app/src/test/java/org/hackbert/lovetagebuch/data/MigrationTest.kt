package org.hackbert.lovetagebuch.data

import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.flow.first
import org.hackbert.lovetagebuch.runApp
import org.hackbert.lovetagebuch.testApp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Baut die Datenbank einer älteren App-Version nach und öffnet sie mit der heutigen. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {

    private fun createOld(version: Int, fill: SQLiteDatabase.() -> Unit) {
        val schema = JSONObject(File("schemas/${AppDatabase::class.java.name}/$version.json").readText()).getJSONObject("database")
        val file = testApp.getDatabasePath(AppDatabase.FILE_NAME).apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.fill()
            db.version = version
        }
    }

    @Test
    fun version1BehaeltAlles() = runApp {
        createOld(1) {
            execSQL("INSERT INTO spaces VALUES ('paar','ACTIVE','ich','du','Tom',NULL,1,5,6)")
            execSQL("INSERT INTO entries VALUES ('a','private',1,'mein Text',10,10,0,'LOCAL')")
            execSQL("INSERT INTO entries VALUES ('b','paar',0,'von Tom',20,20,0,'SYNCED')")
            execSQL("INSERT INTO thoughts VALUES ('t','private',1,30,'LOCAL')")
            execSQL("INSERT INTO photos VALUES ('p','p.img','am See',40)")
        }
        val db = AppDatabase.open(testApp)
        try {
            val items = db.diary().observeAll().first()
            assertEquals(listOf("von Tom", "mein Text"), items.map { it.entry.text })
            assertEquals("Tom", items.first().partnerName)
            assertEquals(1, db.thoughts().all().size)
            val photo = db.photos().observeGallery().first().single()
            assertEquals("am See", photo.description)
            assertNull(photo.entryId)
            db.specialDays().save(SpecialDay(kind = SpecialKind.OTHER, title = "neu", epochDay = 1))
            db.photos().save(photo.copy(entryId = "a"))
            assertEquals(listOf("p"), db.diary().observeAll().first().last().photos.map { it.id })
        } finally {
            db.close()
        }
    }
}

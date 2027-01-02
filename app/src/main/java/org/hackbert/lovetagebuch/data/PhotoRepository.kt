package org.hackbert.lovetagebuch.data

import android.database.SQLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/** Fotos liegen im geschützten App-Ordner, in der Datenbank steht nur der Dateiname. */
class PhotoRepository(
    private val db: AppDatabase,
    val folder: File,
    private val clock: () -> Long = System::currentTimeMillis
) {
    val photos: Flow<List<Photo>> = db.photos().observeGallery()

    fun file(photo: Photo) = File(folder, photo.fileName)

    suspend fun get(id: String): Photo? = db.photos().get(id)

    /** Bilder eines Eintrags, auch die gerade erst ausgewählten. */
    fun ofEntry(entryId: String?): Flow<List<Photo>> =
        db.photos().observeOwnedBy(listOfNotNull(entryId, Photo.draftOwner(entryId)))

    /** Kopiert erst vollständig und trägt das Bild danach ein. So bleibt nie ein halbes Foto zurück. */
    suspend fun add(owner: String? = null, open: () -> InputStream?): Photo = withContext(Dispatchers.IO) {
        folder.mkdirs()
        val id = UUID.randomUUID().toString()
        val target = File(folder, "$id.img")
        val temp = File(folder, "$id.tmp")
        try {
            val copied = (open() ?: throw IOException("Bild nicht lesbar")).use { input ->
                temp.outputStream().use { input.copyTo(it) }
            }
            if (copied == 0L || !temp.renameTo(target)) throw IOException("Bild nicht gespeichert")
            val photo = Photo(id = id, fileName = target.name, createdAt = clock(), entryId = owner)
            try {
                db.photos().save(photo)
            } catch (e: SQLException) {
                target.delete()
                throw e
            }
            photo
        } finally {
            temp.delete()
        }
    }

    suspend fun describe(id: String, description: String) {
        val photo = db.photos().get(id) ?: return
        db.photos().save(photo.copy(description = description.trim()))
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        val photo = db.photos().get(id) ?: return@withContext
        db.photos().delete(id)
        file(photo).delete()
    }
}

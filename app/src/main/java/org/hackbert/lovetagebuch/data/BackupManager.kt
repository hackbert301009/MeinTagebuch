package org.hackbert.lovetagebuch.data

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Die Datei ist keine Sicherung dieser App, beschädigt oder stammt aus einer neueren Version. */
class InvalidBackupException(cause: Throwable? = null) : Exception(cause)

/**
 * Sichert alles in eine ZIP-Datei: `data.json` und die Originalfotos unter `photos/`.
 * Beim Einlesen wird ergänzt, nie überschrieben: Was auf dem Gerät neuer ist, bleibt.
 */
class BackupManager(
    private val db: AppDatabase,
    private val photos: PhotoRepository,
    private val preferences: Preferences,
    private val clock: () -> Long = System::currentTimeMillis
) {
    data class Summary(val entries: Int, val photos: Int)

    private val mutex = Mutex()

    /** Auch das Öffnen kann dauern, etwa wenn die Datei in der Cloud liegt. */
    suspend fun export(open: () -> OutputStream?): Summary = withContext(Dispatchers.IO) {
        mutex.withLock {
            val output = open() ?: throw FileNotFoundException()
            val content = db.withTransaction {
                Content(db.spaces().all(), db.diary().all(), db.thoughts().all(), db.photos().all())
            }
            val present = content.photos.filter { photos.file(it).isFile }
            ZipOutputStream(output.buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(DATA))
                zip.write(content.copy(photos = present).toJson().toString(2).toByteArray())
                zip.closeEntry()
                for (photo in present) {
                    zip.putNextEntry(ZipEntry(PHOTOS + photo.id + PHOTO_SUFFIX))
                    photos.file(photo).inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            Summary(content.entries.size, present.size)
        }
    }

    /** @return wie viel neu dazugekommen ist */
    suspend fun import(workFolder: File, open: () -> InputStream?): Summary = withContext(Dispatchers.IO) {
        mutex.withLock {
            val input = open() ?: throw FileNotFoundException()
            val temp = File(workFolder, "import").apply { deleteRecursively(); mkdirs() }
            try {
                restore(unpack(input, temp), temp)
            } catch (e: JSONException) {
                throw InvalidBackupException(e)
            } finally {
                temp.deleteRecursively()
            }
        }
    }

    /** Liest erst alles vollständig ein. Eine kaputte Datei ändert dadurch nichts. */
    private fun unpack(input: InputStream, temp: File): JSONObject {
        var json: String? = null
        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name == DATA) {
                        json = zip.readBytes().decodeToString()
                    } else {
                        // Nur bekannte Namen: Pfade wie „../“ kommen so gar nicht erst an.
                        val id = PHOTO_NAME.matchEntire(entry.name)?.groupValues?.get(1) ?: continue
                        File(temp, id).outputStream().use { zip.copyTo(it) }
                    }
                }
            }
        } catch (e: IllegalArgumentException) {
            throw InvalidBackupException(e)
        } catch (e: java.util.zip.ZipException) {
            throw InvalidBackupException(e)
        } catch (e: java.io.EOFException) {
            throw InvalidBackupException(e)
        }
        val root = JSONObject(json ?: throw InvalidBackupException())
        if (root.optInt("format") != FORMAT) throw InvalidBackupException()
        return root
    }

    private suspend fun restore(root: JSONObject, temp: File): Summary {
        val content = Content.fromJson(root)
        val added = mutableListOf<File>()
        try {
            // Nach einer Google-Sicherung stehen Fotos in der Datenbank, deren Dateien fehlen.
            val known = db.photos().all().associateBy { it.id }
            val newPhotos = content.photos
                .filter { File(temp, it.id).isFile }
                .filter { photo -> known[photo.id]?.let { !photos.file(it).isFile } ?: true }
                .map { known[it.id] ?: it }
            photos.folder.mkdirs()
            for (photo in newPhotos) {
                val target = photos.file(photo)
                File(temp, photo.id).copyTo(target, overwrite = true)
                added += target
            }
            val entries = db.withTransaction {
                val currentId = db.spaces().current()?.id
                content.spaces.forEach { if (db.spaces().get(it.id) == null) db.spaces().save(it) }
                content.thoughts.forEach { db.thoughts().insert(it) }
                newPhotos.forEach { db.photos().save(it) }
                content.entries.count { restoreEntry(it, currentId) }
            }
            if (preferences.myName.isBlank()) preferences.myName = root.optString("myName")
            if (preferences.aboutMe.isBlank()) preferences.aboutMe = root.optString("aboutMe")
            return Summary(entries, newPhotos.size)
        } catch (e: Exception) {
            added.forEach { it.delete() }
            throw e
        }
    }

    private suspend fun restoreEntry(entry: DiaryEntry, currentSpaceId: String?): Boolean {
        val local = db.diary().get(entry.id)
        // Immer dieselbe neue Kennung, sonst entstünde bei jedem Einlesen eine weitere Kopie.
        val privateId = UUID.nameUUIDFromBytes("privat:${entry.id}".toByteArray()).toString()
        val restored = when {
            local == null && entry.spaceId != currentSpaceId -> entry
            // Einträge der bestehenden Verbindung liefert der Server. Fehlt ein eigener dort, wurde er
            // gelöscht: Dann kommt er als privat zurück, statt ungefragt wieder geteilt zu werden.
            local == null && entry.isMine && db.diary().get(privateId) == null ->
                entry.copy(id = privateId, spaceId = PRIVATE_SPACE)
            local != null && !local.deleted && local.spaceId == PRIVATE_SPACE && entry.spaceId == PRIVATE_SPACE &&
                entry.updatedAt > local.updatedAt -> entry
            else -> return false
        }
        db.diary().save(restored)
        return true
    }

    private data class Content(
        val spaces: List<Space>,
        val entries: List<DiaryEntry>,
        val thoughts: List<Thought>,
        val photos: List<Photo>
    ) {
        companion object
    }

    private fun Content.toJson() = JSONObject()
        .put("format", FORMAT)
        .put("exportedAt", clock())
        .put("myName", preferences.myName)
        .put("aboutMe", preferences.aboutMe)
        .put("connections", spaces.toArray { put("id", it.id).put("partnerName", it.partnerName).put("createdAt", it.createdAt) })
        .put("entries", entries.toArray {
            put("id", it.id).put("connection", it.spaceId).put("mine", it.isMine).put("text", it.text)
                .put("createdAt", it.createdAt).put("updatedAt", it.updatedAt)
        })
        .put("thoughts", thoughts.toArray {
            put("id", it.id).put("connection", it.spaceId).put("mine", it.isMine).put("createdAt", it.createdAt)
        })
        .put("photos", photos.toArray { put("id", it.id).put("description", it.description).put("createdAt", it.createdAt) })

    private fun Content.Companion.fromJson(root: JSONObject) = Content(
        spaces = root.list("connections") {
            Space(
                id = it.id(),
                status = SpaceStatus.ENDED,
                myUid = "",
                partnerName = it.getString("partnerName"),
                createdAt = it.getLong("createdAt")
            )
        },
        entries = root.list("entries") {
            DiaryEntry(
                id = it.id(),
                spaceId = it.id("connection"),
                isMine = it.getBoolean("mine"),
                text = it.getString("text"),
                createdAt = it.getLong("createdAt"),
                updatedAt = it.getLong("updatedAt")
            )
        },
        thoughts = root.list("thoughts") {
            Thought(it.id(), it.id("connection"), it.getBoolean("mine"), it.getLong("createdAt"))
        },
        photos = root.list("photos") {
            val id = it.id()
            Photo(id, id + PHOTO_SUFFIX, it.getString("description"), it.getLong("createdAt"))
        }
    )

    private fun <T> List<T>.toArray(fill: JSONObject.(T) -> Unit) =
        JSONArray().also { array -> forEach { item -> array.put(JSONObject().apply { fill(item) }) } }

    private fun <T> JSONObject.list(key: String, read: (JSONObject) -> T): List<T> {
        val array = getJSONArray(key)
        return List(array.length()) { read(array.getJSONObject(it)) }
    }

    private fun JSONObject.id(key: String = "id"): String =
        getString(key).also { if (!it.matches(ID)) throw InvalidBackupException() }

    companion object {
        const val FORMAT = 1
        private const val DATA = "data.json"
        private const val PHOTOS = "photos/"
        private const val PHOTO_SUFFIX = ".img"
        private val ID = Regex("[A-Za-z0-9-]{1,64}")
        private val PHOTO_NAME = Regex("photos/([A-Za-z0-9-]{1,64})\\.img")
    }
}

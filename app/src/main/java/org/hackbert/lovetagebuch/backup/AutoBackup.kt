package org.hackbert.lovetagebuch.backup

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.hackbert.lovetagebuch.data.BackupManager
import org.hackbert.lovetagebuch.data.Preferences
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Legt jede Woche eine vollständige Sicherung in einen Ordner, den man selbst ausgesucht hat.
 * Die drei neuesten bleiben liegen. Gelöscht wird erst, wenn die neue vollständig ist.
 */
class AutoBackup(
    private val context: Context,
    private val backup: BackupManager,
    private val preferences: Preferences,
    private val clock: () -> Long = System::currentTimeMillis,
    private val openFolder: (Uri) -> DocumentFile? = { DocumentFile.fromTreeUri(context, it) }
) {
    private val resolver: ContentResolver = context.contentResolver
    private val mutex = Mutex()

    val isOn: Boolean get() = preferences.autoBackupFolder != null

    val isDue: Boolean
        get() {
            // Auch wenn jemand die Uhr zurückgestellt hat, soll es irgendwann weitergehen.
            val age = clock() - preferences.autoBackupLast
            return isOn && (preferences.autoBackupFailed || age !in 0 until INTERVAL.toMillis())
        }

    /** Ohne dauerhafte Erlaubnis wäre der Ordner nach dem nächsten Neustart nicht mehr erreichbar. */
    fun turnOn(folder: Uri) {
        resolver.takePersistableUriPermission(folder, ACCESS)
        val old = preferences.autoBackupFolder
        preferences.autoBackupFolder = folder.toString()
        preferences.autoBackupPartial = null
        if (old != null && old != folder.toString()) release(old.toUri())
    }

    /** Vorhandene Sicherungen bleiben im Ordner. */
    fun turnOff() {
        preferences.autoBackupFolder?.let { release(it.toUri()) }
        preferences.autoBackupFolder = null
        preferences.autoBackupPartial = null
        preferences.autoBackupFailed = false
        preferences.autoBackupLast = 0
    }

    /** @return null, wenn es nicht geklappt hat. Die älteren Sicherungen sind dann unberührt. */
    suspend fun run(): BackupManager.Summary? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val summary = try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Jeder Speicheranbieter meldet Fehler anders. Keiner davon darf die App beenden.
                Log.w("AutoBackup", "Sicherung fehlgeschlagen", e)
                null
            }
            preferences.autoBackupFailed = summary == null
            if (summary != null) preferences.autoBackupLast = clock()
            summary
        }
    }

    private suspend fun write(): BackupManager.Summary {
        val folder = preferences.autoBackupFolder?.toUri()?.let(openFolder)
        if (folder == null || !folder.canWrite()) throw IOException("Ordner nicht erreichbar")
        // Wurde die App beim letzten Mal mittendrin beendet, liegt dort noch eine halbe Datei.
        preferences.autoBackupPartial?.let { name -> folder.findFile(name)?.delete() }

        val prefix = "$PREFIX${preferences.deviceTag}-"
        val name = prefix + TIME.format(Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault())) + ".zip"
        preferences.autoBackupPartial = name
        val file = folder.createFile("application/zip", name) ?: throw IOException("Datei nicht angelegt")
        // Manche Anbieter vergeben einen etwas anderen Namen.
        file.name?.let { preferences.autoBackupPartial = it }
        val summary = try {
            backup.export { resolver.openOutputStream(file.uri, "wt") }
        } catch (e: Exception) {
            runCatching { file.delete() }
            throw e
        }
        preferences.autoBackupPartial = null

        // Nur eigene Dateien: Im selben Ordner kann auch das Handy des Partners sichern.
        // Nach dem Datum darf etwas stehen, denn manche Anbieter hängen „(1)“ oder ein zweites „.zip“ an.
        val pattern = Regex(Regex.escape(prefix) + "\\d{4}-\\d{2}-\\d{2}-\\d{6}.*\\.zip")
        folder.listFiles().filter { it.name?.matches(pattern) == true }
            .sortedByDescending { it.name }.drop(KEEP).forEach { it.delete() }
        return summary
    }

    private fun release(folder: Uri) {
        try {
            resolver.releasePersistableUriPermission(folder, ACCESS)
        } catch (_: SecurityException) {
            // War schon weg, zum Beispiel weil der Ordner gelöscht wurde.
        }
    }

    companion object {
        const val KEEP = 3
        const val PREFIX = "love-tagebuch-auto-"
        val INTERVAL: Duration = Duration.ofDays(7)
        private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")
    }
}

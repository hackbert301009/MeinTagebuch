package org.hackbert.lovetagebuch.backup

import android.app.NotificationManager
import android.Manifest
import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.flow.first
import org.hackbert.lovetagebuch.data.BackupManager
import org.hackbert.lovetagebuch.runApp
import org.hackbert.lovetagebuch.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class AutoBackupTest {
    @get:Rule
    val temp = TemporaryFolder()
    private val app = testApp
    private var now = 1_800_000_000_000L
    private val backup by lazy {
        AutoBackup(app, app.backup, app.preferences, { now }) { DocumentFile.fromFile(File(it.path!!)) }
    }
    private val folder by lazy { temp.newFolder("sicherungen") }
    private fun files() = folder.list()!!.sorted()

    @After
    fun tearDown() = app.db.close()

    @Test
    fun behaeltDreiStaendeUndNurEigene() = runApp {
        File(folder, "urlaub.zip").writeText("fremd")
        val partner = "love-tagebuch-auto-abcdef-2020-01-01-000000.zip"
        File(folder, partner).writeText("anderes Handy")
        app.diary.create("wichtig", shared = false)
        assertFalse(backup.isDue)
        backup.turnOn(Uri.fromFile(folder))
        assertTrue(backup.isDue)
        repeat(5) {
            assertEquals(BackupManager.Summary(1, 0), backup.run())
            assertFalse(backup.isDue)
            now += Duration.ofDays(7).toMillis()
            assertTrue(backup.isDue)
        }
        val own = files().filter { app.preferences.deviceTag in it }
        assertEquals("$own", 3, own.size)
        assertTrue("urlaub.zip" in files() && partner in files())
        // Die neueste lässt sich wirklich einlesen.
        app.db.diary().delete(app.diary.items.first().single().entry.id)
        assertEquals(1, app.backup.import(temp.newFolder()) { File(folder, own.last()).inputStream() }.entries)
    }

    @Test
    fun fehlschlagLaesstAltesLiegenUndMeldetSichEinmal() = runApp {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        app.autoBackup.turnOn(Uri.fromFile(folder))
        assertNotNull(app.autoBackup.run())
        val kept = File(temp.root, "woanders")
        assertTrue(folder.renameTo(kept))
        app.preferences.autoBackupLast = 0

        suspend fun work() = TestListenableWorkerBuilder<BackupWorker>(app).build().doWork()
        assertEquals(ListenableWorker.Result.success(), work())
        assertTrue(app.preferences.autoBackupFailed)
        assertEquals(
            "Automatische Sicherung hat nicht geklappt",
            shadowOf(manager).allNotifications.single().extras.getString("android.title")
        )
        manager.cancelAll()
        work()
        assertEquals("Kein tägliches Nörgeln", 0, shadowOf(manager).allNotifications.size)
        assertEquals(1, kept.list()!!.size)

        // Der Ordner ist wieder da: Es geht von selbst weiter.
        assertTrue(kept.renameTo(folder))
        Thread.sleep(1_100)
        work()
        assertFalse(app.preferences.autoBackupFailed)
        assertEquals(2, files().size)
    }

    @Test
    fun halbeDateiVerschwindetBeimNaechstenMal() = runApp {
        backup.turnOn(Uri.fromFile(folder))
        val half = "love-tagebuch-auto-${app.preferences.deviceTag}-2026-12-31-120000.zip"
        File(folder, half).writeText("abgebrochen")
        app.preferences.autoBackupPartial = half
        assertNotNull(backup.run())
        assertFalse(half in files())
        assertEquals(1, files().size)
        assertNull(app.preferences.autoBackupPartial)
    }

    @Test
    fun ausschaltenBehaeltDieDateien() = runApp {
        backup.turnOn(Uri.fromFile(folder))
        backup.run()
        backup.turnOff()
        assertFalse(backup.isOn || backup.isDue)
        assertEquals(1, files().size)
        assertNull("Ohne Ordner keine Sicherung", backup.run())
    }

    @Test
    fun arbeitLaeuftNurWennEingeschaltet() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        fun active() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(BackupWorker.NAME).get()
            .any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
        BackupWorker.schedule(app, on = true)
        assertTrue(active())
        BackupWorker.schedule(app, on = false)
        assertFalse(active())
    }
}

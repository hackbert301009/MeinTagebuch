package org.hackbert.lovetagebuch.sync

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import org.hackbert.lovetagebuch.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class SyncWorkerTest {
    private val app = testApp
    private val tom = Phone(FakeRemote(app.server))
    private val notifications
        get() = shadowOf(app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).allNotifications

    @Before
    fun connect() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val code = CoupleRepository.findCode(tom.couples.invite("Tom"))!!
        app.couples.accept(app.couples.lookUp(code), "Lena")
        tom.sync.syncOnce()
        Unit
    }

    @After
    fun tearDown() {
        tom.destroy()
        app.db.close()
    }

    private fun think(times: Int) = runBlocking {
        repeat(times) { tom.thoughts.think() }
        tom.sync.syncOnce()
    }

    private fun work() = runBlocking { TestListenableWorkerBuilder<SyncWorker>(app).build().doWork() }

    @Test
    fun meldetNeueGedankenEinmalUndVerraetAufDemSperrbildschirmNichts() {
        think(2)
        assertEquals(ListenableWorker.Result.success(), work())
        val notification = notifications.single()
        assertEquals("Tom hat 2 Mal an dich gedacht 💕", notification.extras.getString("android.title"))
        assertEquals("Es gibt etwas Neues", notification.publicVersion.extras.getString("android.title"))
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancelAll()
        work()
        assertEquals(0, notifications.size)
    }

    @Test
    fun ohneErlaubnisKommtDerGedankeTrotzdemInDieApp() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        think(1)
        assertEquals(ListenableWorker.Result.success(), work())
        assertEquals(0, notifications.size)
        assertEquals(1, runBlocking { app.db.thoughts().all().size })
    }

    @Test
    @Config(sdk = [26])
    fun meldetAuchAufAltemAndroid() {
        think(1)
        work()
        assertEquals("Tom denkt an dich 💕", notifications.single().extras.getString("android.title"))
    }

    @Test
    fun ohneNetzWirdEsSpaeterNochEinmalVersucht() {
        (app.remote as FakeRemote).online.value = false
        assertEquals(ListenableWorker.Result.retry(), work())
    }

    @Test
    fun regelmaessigeArbeitLaeuftNurMitPartner() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        fun active() = WorkManager.getInstance(app).getWorkInfosForUniqueWork("sync-regelmaessig").get()
            .any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
        assertFalse(active())
        SyncWorker.schedule(app, connected = true)
        assertTrue(active())
        SyncWorker.schedule(app, connected = false)
        assertFalse(active())
    }
}

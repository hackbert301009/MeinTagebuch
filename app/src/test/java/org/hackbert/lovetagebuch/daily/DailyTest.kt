package org.hackbert.lovetagebuch.daily

import android.Manifest
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.data.SpecialDay
import org.hackbert.lovetagebuch.data.SpecialKind
import org.hackbert.lovetagebuch.runApp
import org.hackbert.lovetagebuch.testApp
import org.hackbert.lovetagebuch.ui.waitFor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class DailyTest {
    private val app = testApp
    private val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private var now = LocalDateTime.parse("2027-03-13T08:59")
    private val reminders = Reminders(app, app.specialDays, app.preferences) {
        now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    @After
    fun tearDown() = app.db.close()

    private suspend fun day(title: String, date: String, remind: Boolean = true) =
        SpecialDay(kind = SpecialKind.OTHER, title = title, epochDay = LocalDate.parse(date).toEpochDay(), remind = remind)
            .also { app.specialDays.save(it) }

    private fun shown() = shadowOf(manager).allNotifications.map { it.extras.getString("android.title") }.toSet()
        .also { manager.cancelAll() }

    private fun scheduled() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(DayWorker.NAME).get()
        .filter { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }

    @Test
    fun erinnertAmVortagUndAmTagGenauEinmal() = runApp {
        day("Jahrestag", "2024-03-14")
        day("ohne Glocke", "2024-03-14", remind = false)
        day("später", "2024-03-20")
        reminders.check()
        assertEquals("Vor neun ist Ruhe", emptySet<String>(), shown())
        now = now.plusMinutes(1)
        reminders.check()
        assertEquals(setOf("Morgen: Jahrestag"), shown())
        reminders.check()
        assertEquals(emptySet<String>(), shown())
        // Das Handy lag nachts im Energiesparmodus, Android weckt die App erst am Abend.
        now = LocalDateTime.parse("2027-03-14T21:30")
        reminders.check()
        assertEquals(setOf("Heute: Jahrestag"), shown())
        now = LocalDateTime.parse("2027-03-15T10:00")
        reminders.check()
        assertEquals(emptySet<String>(), shown())
    }

    @Test
    fun nenntDenJahrestagBeimNamen() = runApp {
        app.specialDays.save(
            SpecialDay(kind = SpecialKind.TOGETHER, title = "", epochDay = LocalDate.parse("2024-03-14").toEpochDay(), remind = true)
        )
        now = now.plusHours(1)
        reminders.check()
        assertEquals(setOf("Morgen: 3. Jahrestag"), shown())
    }

    @Test
    fun sperrbildschirmVerraetNichts() = runApp {
        day("Geheimer Plan", "2024-03-13")
        now = now.plusHours(1)
        reminders.check()
        val public = shadowOf(manager).allNotifications.single().publicVersion
        assertEquals("Es gibt etwas Neues", public.extras.getString("android.title"))
    }

    @Test
    fun weckzeitPasstZuBedarfUndZeitumstellung() {
        fun at(time: String) = ZonedDateTime.of(LocalDateTime.parse(time), ZoneId.of("Europe/Berlin"))
        assertNull(DayWorker.delay(at("2027-01-01T08:00"), reminders = false, widget = false))
        assertEquals(Duration.ofHours(1), DayWorker.delay(at("2027-01-01T08:00"), reminders = true, widget = true))
        assertEquals(Duration.ofHours(24), DayWorker.delay(at("2027-01-01T09:00"), reminders = true, widget = false))
        assertEquals(Duration.ofHours(15).plusSeconds(5), DayWorker.delay(at("2027-01-01T09:00"), reminders = true, widget = true))
        // In der Nacht zum 28. März 2027 fehlt eine Stunde.
        assertEquals(Duration.ofHours(23), DayWorker.delay(at("2027-03-27T09:00"), reminders = true, widget = false))
    }

    @Test
    fun plantSichSelbstWeiterUndHoertOhneBedarfAuf() = runApp {
        DayWorker.schedule(app)
        assertEquals(0, scheduled().size)
        val day = day("Jahrestag", "2024-03-14")
        DayWorker.schedule(app)
        val first = scheduled().single().id
        DayWorker.schedule(app, ExistingWorkPolicy.KEEP)
        assertEquals("Der App-Start stört nicht", first, scheduled().single().id)
        assertEquals(ListenableWorker.Result.success(), TestListenableWorkerBuilder<DayWorker>(app).build().doWork())
        assertTrue(scheduled().isNotEmpty())
        app.specialDays.delete(day.id)
        DayWorker.schedule(app)
        assertEquals(0, scheduled().size)
    }

    private fun addWidget(): Int {
        val widgets = AppWidgetManager.getInstance(app)
        shadowOf(widgets).bindAppWidgetId(1, ComponentName(app, ThoughtWidget::class.java))
        ThoughtWidget().onUpdate(app, widgets, intArrayOf(1))
        return 1
    }

    private fun widgetText(id: Int, view: Int) =
        shadowOf(AppWidgetManager.getInstance(app)).getViewFor(id)?.findViewById<TextView>(view)?.text?.toString()

    @Test
    fun knopfImWidgetZaehltUndOeffnetNichts() {
        val id = addWidget()
        runBlocking { ThoughtWidget.refresh(app) }
        assertEquals("0 Mal", widgetText(id, R.id.widgetCount))
        assertEquals("💖 Ich denke an dich", widgetText(id, R.id.widgetButton))
        repeat(2) {
            ThoughtWidget().onReceive(app, Intent(app, ThoughtWidget::class.java).setAction(ThoughtWidget.ACTION_THINK))
        }
        waitFor("gezählt") { widgetText(id, R.id.widgetCount) == "2 Mal" }
        assertEquals(2, runBlocking { app.db.thoughts().all().size })
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun widgetKnopfSendetAnDenRichtigenEmpfaenger() {
        val view = ThoughtWidget.views(app, 1).apply(app, FrameLayout(app))
        view.findViewById<View>(R.id.widgetButton).performClick()
        val intent = shadowOf(app).broadcastIntents.last()
        assertEquals(ComponentName(app, ThoughtWidget::class.java), intent.component)
        assertEquals(ThoughtWidget.ACTION_THINK, intent.action)
    }
}

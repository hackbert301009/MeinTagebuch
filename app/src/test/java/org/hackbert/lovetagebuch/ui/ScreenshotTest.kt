package org.hackbert.lovetagebuch.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import androidx.appcompat.widget.SearchView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import com.google.android.material.appbar.MaterialToolbar
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.daily.ThoughtWidget
import org.hackbert.lovetagebuch.data.DiaryEntry
import org.hackbert.lovetagebuch.data.Photo
import org.hackbert.lovetagebuch.data.SpecialDay
import org.hackbert.lovetagebuch.data.SpecialKind
import org.hackbert.lovetagebuch.data.Thought
import org.hackbert.lovetagebuch.data.startMillis
import org.hackbert.lovetagebuch.sync.CoupleRepository
import org.hackbert.lovetagebuch.sync.FakeRemote
import org.hackbert.lovetagebuch.sync.Phone
import org.hackbert.lovetagebuch.testApp
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

/** Zeichnet jeden Bildschirm nach build/screenshots, damit Änderungen am Aussehen auffallen. */
@RunWith(RobolectricTestRunner::class)
class ScreenshotTest {
    private val app = testApp
    private val tom = Phone(FakeRemote(app.server))

    @After
    fun tearDown() {
        tom.destroy()
        app.db.close()
    }

    private fun fill() = runBlocking {
        // Robolectric muss das erste Bild auf dem Hauptthread laden, sonst stürzt seine Grafikbibliothek ab.
        val file = File(app.cacheDir, "erstes.jpg").apply { writeBytes(picture(Color.RED)) }
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file))

        app.preferences.myName = "Lena"
        app.preferences.aboutMe = "Kaffee am Morgen, lange Spaziergänge und schlechte Wortwitze."
        val code = CoupleRepository.findCode(tom.couples.invite("Tom"))!!
        app.couples.accept(app.couples.lookUp(code), "Lena")
        tom.sync.syncOnce()
        val hour = 3_600_000L
        val now = System.currentTimeMillis()
        app.db.diary().save(DiaryEntry(text = "Nur für mich: Überraschung zum Jahrestag planen 🎁", createdAt = now - 70 * hour))
        app.diary.create("Heute war unser erster gemeinsamer Ausflug an den See. Das Wasser war eiskalt und wir haben so gelacht.", true)
        tom.diary.create("Ich freu mich auf heute Abend 💕", true)
        repeat(3) { tom.thoughts.think() }
        tom.sync.syncOnce()
        app.sync.syncOnce()
        for (day in 1..5) repeat(day * 2 % 5 + 1) { app.db.thoughts().insert(Thought(createdAt = now - day * 24 * hour)) }
        listOf("Am See" to 0xFF80DEEA, "Erster Schnee" to 0xFFB39DDB, "" to 0xFFFFAB91).forEach { (text, color) ->
            app.photos.describe(app.photos.add { picture(color.toInt()).inputStream() }.id, text)
        }
        listOf(0xFFFFCC80, 0xFFA5D6A7, 0xFF90CAF9).forEach { color ->
            app.photos.add(Photo.draftOwner(null)) { picture(color.toInt()).inputStream() }
        }
        app.diary.create("Gerade erst geschrieben", true, Photo.draftOwner(null))
        fun day(kind: SpecialKind, title: String, date: LocalDate, remind: Boolean = false, yearly: Boolean = true) =
            SpecialDay(kind = kind, title = title, epochDay = date.toEpochDay(), remind = remind, yearly = yearly)
        val today = LocalDate.now()
        app.specialDays.save(day(SpecialKind.TOGETHER, "", today.minusDays(412), remind = true))
        app.specialDays.save(day(SpecialKind.BIRTHDAY, "Tom", today.minusYears(28).plusDays(12), remind = true))
        app.specialDays.save(day(SpecialKind.OTHER, "Erster Urlaub", today.minusDays(90), yearly = false))
        val space = app.couples.currentSpace()!!.id
        val lastYear = LocalDate.now().minusYears(1).startMillis() + 20 * hour
        app.db.diary().save(DiaryEntry(text = "Wir haben uns heute zum ersten Mal „Ich liebe dich“ gesagt. Ich war so aufgeregt!", spaceId = space, createdAt = lastYear))
    }

    private fun picture(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 900f, 600f, color, Color.WHITE, Shader.TileMode.CLAMP) }
        android.graphics.Canvas(bitmap).drawPaint(paint)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private inline fun <reified A : Activity> shoot(name: String, crossinline test: (A) -> Unit = {}) =
        ActivityScenario.launch<A>(Intent(app, A::class.java)).use { scenario ->
            scenario.onActivity { activity ->
                val end = System.nanoTime() + 400_000_000
                waitFor("Ruhe") { System.nanoTime() > end }
                test(activity)
                activity.window.decorView.capture(name)
                val scroll = activity.window.decorView.allViews().firstOrNull { it is ScrollView } as ScrollView?
                if (scroll != null && scroll.canScrollVertically(1)) {
                    scroll.scrollTo(0, scroll.getChildAt(0).height)
                    activity.window.decorView.capture("$name-unten")
                }
            }
        }

    private fun RecyclerView.hasImages() = allViews().filterIsInstance<ImageView>().count { it.drawable != null } >= 3

    @Test
    fun ohneInhalt() {
        shoot<MainActivity>("leer-start")
        shoot<DiaryListActivity>("leer-tagebuch")
        shoot<PartnerActivity>("leer-partner")
        shoot<SettingsActivity>("leer-einstellungen")
    }

    @Test
    fun mitInhalt() {
        fill()
        app.preferences.askedForNotifications = true
        shoot<MainActivity>("start") { waitFor("Partner") { it.text(R.id.partnerThoughtsText).contains("Tom") } }
        shoot<DiaryListActivity>("tagebuch")
        shoot<DiaryListActivity>("tagebuch-suche") { a ->
            a.view<MaterialToolbar>(R.id.toolbar).menu.findItem(R.id.actionSearch).expandActionView()
            (a.view<MaterialToolbar>(R.id.toolbar).menu.findItem(R.id.actionSearch).actionView as SearchView).setQuery("heute", false)
            waitFor("gefiltert") { a.view<RecyclerView>(R.id.diaryRecyclerView).childCount == 3 }
        }
        ActivityScenario.launch<DiaryListActivity>(DiaryListActivity.intent(app, LocalDate.now().minusYears(1))).use { scenario ->
            scenario.onActivity { a ->
                waitFor("Tag") { a.view<RecyclerView>(R.id.diaryRecyclerView).childCount == 1 }
                a.window.decorView.capture("tagebuch-tag")
            }
        }
        shoot<PhotoGalleryActivity>("fotos") { a -> waitFor("Bilder") { a.view<RecyclerView>(R.id.photoRecyclerView).hasImages() } }
        shoot<SpecialDaysActivity>("besondere-tage") { a -> waitFor("Tage") { a.view<RecyclerView>(R.id.daysRecyclerView).childCount == 3 } }
        ThoughtWidget.views(app, 3).apply(app, FrameLayout(app)).run {
            val density = resources.displayMetrics.density
            measure(View.MeasureSpec.makeMeasureSpec((220 * density).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((140 * density).toInt(), View.MeasureSpec.EXACTLY))
            layout(0, 0, measuredWidth, measuredHeight)
            capture("widget")
        }
        shoot<StatisticsActivity>("statistik")
        shoot<PartnerActivity>("partner")
        shoot<SettingsActivity>("einstellungen")
        app.lock.enabled = true
        app.lock.onLeave()
        shoot<LockActivity>("gesperrt")
        app.lock.enabled = false
        shoot<HilfeActivity>("hilfe")
        shoot<UeberMichActivity>("ueber-mich")
    }

    @Test
    fun dialoge() {
        fill()
        fun capture(name: String) = dialog!!.window!!.decorView.capture(name)
        shoot<DiaryListActivity>("dialog-hintergrund") {
            it.tap(R.id.addDiaryButton)
            waitForDialog("Mit Tom teilen")
            capture("dialog-eintrag")
        }
        shoot<DiaryListActivity>("dialog-hintergrund") { a ->
            waitFor("geladen") { a.view<RecyclerView>(R.id.diaryRecyclerView).childCount > 0 }
            EntryDialogFragment.show(a, runBlocking { app.diary.items.first() }.first { it.photos.isNotEmpty() }.entry.id)
            waitForDialog("Eintrag bearbeiten")
            waitFor("Bilder") { dialog!!.findViewById<RecyclerView>(R.id.entryPhotoStrip).hasImages() }
            capture("dialog-eintrag-fotos")
        }
        shoot<SpecialDaysActivity>("dialog-hintergrund") {
            it.tap(R.id.addDayButton)
            waitForDialog("Besonderen Tag eintragen")
            capture("dialog-besonderer-tag")
        }
        shoot<DiaryListActivity>("dialog-hintergrund") {
            waitFor("geladen") { it.view<MaterialToolbar>(R.id.toolbar).menu.findItem(R.id.actionCalendar).isVisible }
            it.view<MaterialToolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.actionCalendar, 0)
            waitForDialog("Tage mit Einträgen")
            capture("dialog-kalender")
        }
        shoot<PartnerActivity>("dialog-hintergrund") {
            it.tap(R.id.disconnectButtonCard)
            waitForDialog("Partner trennen?")
            capture("dialog-trennen")
            dialog!!.dismiss()
            it.tap(R.id.accountCard)
            waitForDialog("Konto sichern")
            capture("dialog-konto")
        }
        shoot<SettingsActivity>("dialog-hintergrund") {
            it.tap(R.id.ratingCard)
            waitForDialog("Wie gefällt dir die App?")
            capture("dialog-bewertung")
        }
        shoot<PhotoGalleryActivity>("dialog-hintergrund") { a ->
            waitFor("Bilder") { a.view<RecyclerView>(R.id.photoRecyclerView).hasImages() }
            a.view<RecyclerView>(R.id.photoRecyclerView).getChildAt(0).performClick()
            waitForDialog("Schließen")
            waitFor("Bild") { dialog!!.findViewById<ImageView>(R.id.dialogPhotoImage).drawable != null }
            capture("dialog-foto")
        }
    }
}

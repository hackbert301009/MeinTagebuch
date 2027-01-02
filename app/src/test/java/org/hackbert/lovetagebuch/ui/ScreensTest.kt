package org.hackbert.lovetagebuch.ui

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.WindowManager
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.RatingBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.hackbert.lovetagebuch.BuildConfig
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.data.DiaryEntry
import org.hackbert.lovetagebuch.data.PRIVATE_SPACE
import org.hackbert.lovetagebuch.daily.ThoughtWidget
import org.hackbert.lovetagebuch.data.SpaceStatus
import org.hackbert.lovetagebuch.data.SpecialDay
import org.hackbert.lovetagebuch.data.SpecialKind
import org.hackbert.lovetagebuch.data.startMillis
import org.hackbert.lovetagebuch.sync.CoupleRepository
import org.hackbert.lovetagebuch.sync.FakeRemote
import org.hackbert.lovetagebuch.sync.Phone
import org.hackbert.lovetagebuch.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.time.Duration
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class ScreensTest {
    private val app = testApp
    private val tom = Phone(FakeRemote(app.server))

    @Before
    fun setUp() = WorkManagerTestInitHelper.initializeTestWorkManager(app)

    @After
    fun tearDown() {
        tom.destroy()
        app.db.close()
    }

    private inline fun <reified A : Activity> on(intent: Intent = Intent(app, A::class.java), test: (ActivityScenario<A>, A) -> Unit) =
        ActivityScenario.launch<A>(intent).use { scenario ->
            lateinit var activity: A
            scenario.onActivity { activity = it }
            test(scenario, activity)
        }

    /** Dieser Bildschirm beendet sich selbst. Darauf wartet ActivityScenario vergeblich. */
    private fun invited(
        intent: Intent,
        test: (ActivityController<InviteAcceptActivity>, InviteAcceptActivity) -> Unit
    ) = Robolectric.buildActivity(InviteAcceptActivity::class.java, intent).use { test(it.setup(), it.get()) }

    /** Tom lädt ein, dieses Handy nimmt an. */
    private fun connect() = runBlocking {
        app.preferences.myName = "Lena"
        val code = CoupleRepository.findCode(tom.couples.invite("Tom"))!!
        app.couples.accept(app.couples.lookUp(code), "Lena")
        tom.sync.syncOnce()
    }

    private fun entries() = runBlocking { app.diary.items.first() }
    private fun status() = runBlocking { app.db.spaces().current()?.status }
    private val DiaryListActivity.cards get() = view<RecyclerView>(R.id.diaryRecyclerView)
    private fun nextIntent(): Intent? = shadowOf(app).nextStartedActivity

    // --- Startseite ---

    @Test
    fun bannerStehtFestUeberDemInhalt() = on<MainActivity> { _, main ->
        val banner: TextView = main.view(R.id.freeBanner)
        assertEquals("💝 Für immer kostenfrei und werbefrei", banner.text.toString())
        assertTrue(banner.isShown)
        assertFalse("Der Banner darf nicht mitscrollen", banner.parent.parent is android.widget.ScrollView)
        assertFalse(banner.isClickable)
        assertTrue(banner.height > 0 && banner.top == 0)
    }

    @Test
    fun gedankenZaehlenSofortHoch() = on<MainActivity> { _, main ->
        waitFor("Startwert") { main.text(R.id.thoughtCountText) == "0 Mal" }
        repeat(2) { main.tap(R.id.thoughtButton) }
        waitFor("zwei") { main.text(R.id.thoughtCountText) == "2 Mal" }
        waitFor("gesamt") { main.text(R.id.totalThoughtsText) == "Insgesamt: 2 Gedanken" }
        assertFalse(main.view<View>(R.id.partnerThoughtsText).isVisible)
    }

    @Test
    fun gedankenVomPartnerStehenAufDerStartseite() {
        connect()
        on<MainActivity> { _, main ->
            runBlocking {
                repeat(2) { tom.thoughts.think() }
                tom.sync.syncOnce()
                app.sync.syncOnce()
            }
            waitFor("Toms Gedanken") { main.text(R.id.partnerThoughtsText) == "💌 Tom hat heute 2 Mal an dich gedacht" }
            assertTrue(main.view<View>(R.id.partnerThoughtsText).isVisible)
        }
    }

    @Test
    fun nachBenachrichtigungenWirdErstMitPartnerUndNurEinmalGefragt() {
        on<MainActivity> { _, main ->
            waitFor("geladen") { main.text(R.id.thoughtCountText) == "0 Mal" }
            assertNull(shadowOf(main).lastRequestedPermission)
        }
        connect()
        on<MainActivity> { _, main ->
            waitFor("gefragt") { shadowOf(main).lastRequestedPermission != null }
            assertEquals(
                listOf(Manifest.permission.POST_NOTIFICATIONS),
                shadowOf(main).lastRequestedPermission.requestedPermissions.toList()
            )
        }
        assertTrue(app.preferences.askedForNotifications)
    }

    @Test
    fun alleKartenOeffnenIhrenBildschirm() = on<MainActivity> { _, main ->
        mapOf(
            R.id.settingsButton to SettingsActivity::class,
            R.id.statisticsCard to StatisticsActivity::class,
            R.id.diaryCard to DiaryListActivity::class,
            R.id.photosCard to PhotoGalleryActivity::class,
            R.id.daysCard to SpecialDaysActivity::class,
            R.id.partnerCard to PartnerActivity::class,
            R.id.hilfeCard to HilfeActivity::class,
            R.id.ueberMichCard to UeberMichActivity::class
        ).forEach { (card, target) ->
            main.tap(card)
            assertEquals(target.java.name, nextIntent()!!.component!!.className)
        }
    }

    // --- Tagebuch ---

    @Test
    fun schreibenMitImpulsUeberlebtDrehenUndSpeichert() = on<DiaryListActivity> { scenario, first ->
        waitFor("leer") { first.view<View>(R.id.emptyText).isVisible }
        first.tap(R.id.addDiaryButton)
        val form = waitForDialog("Neuer Eintrag")
        form.tap("Heute war…")
        val input: EditText = form.findViewById(R.id.entryEditText)
        assertEquals("Heute war ", input.text.toString())
        input.append("schön")

        scenario.recreate()
        val again = waitForDialog("Neuer Eintrag")
        assertEquals("Heute war schön", again.findViewById<EditText>(R.id.entryEditText).text.toString())
        again.tap("Speichern")
        waitFor("gespeichert") { entries().map { it.entry.text } == listOf("Heute war schön") }
        waitFor("Entwurf weg") { app.preferences.draft("entry_new") == null }
        scenario.onActivity { activity ->
            waitFor("in der Liste") { activity.cards.shows("Heute war schön") }
            assertFalse(activity.view<View>(R.id.emptyText).isVisible)
        }
    }

    @Test
    fun abgebrochenerTextIstBeimNaechstenMalNochDa() = on<DiaryListActivity> { _, activity ->
        activity.tap(R.id.addDiaryButton)
        waitForDialog("Neuer Eintrag").run {
            findViewById<EditText>(R.id.entryEditText).append("halb fertig")
            tap("Abbrechen")
        }
        waitFor("geschlossen") { dialog == null }
        activity.tap(R.id.addDiaryButton)
        val form = waitForDialog("Neuer Eintrag")
        waitFor("Entwurf") { form.findViewById<EditText>(R.id.entryEditText).text.toString() == "halb fertig" }
        form.findViewById<EditText>(R.id.entryEditText).setText("   ")
        form.tap("Speichern")
        assertTrue("Leeres wird nicht gespeichert", form.isShowing)
        assertEquals(0, entries().size)
    }

    @Test
    fun bearbeitenLoeschenUndZuruecknehmen() {
        runBlocking { app.diary.create("Original", shared = false) }
        on<DiaryListActivity> { _, activity ->
            waitFor("geladen") { activity.cards.shows("Original") }
            activity.cards.getChildAt(0).performClick()
            shadowOf(dialogList()).performItemClick(0)
            val form = waitForDialog("Eintrag bearbeiten")
            waitFor("Text") { form.findViewById<EditText>(R.id.entryEditText).text.toString() == "Original" }
            form.findViewById<EditText>(R.id.entryEditText).setText("Geändert")
            form.tap("Speichern")
            waitFor("geändert") { activity.cards.shows("Geändert") }

            activity.cards.getChildAt(0).performClick()
            shadowOf(dialogList()).performItemClick(1)
            waitForDialog("Diesen Eintrag löschen?").tap("Löschen")
            waitFor("gelöscht") { entries().isEmpty() && activity.window.decorView.shows("Eintrag gelöscht") }
            activity.window.decorView.allViews().first { it is TextView && it.text.toString() == "Rückgängig" }.performClick()
            waitFor("zurück") { entries().map { it.entry.text } == listOf("Geändert") }
        }
    }

    private fun dialogList() = (dialog as androidx.appcompat.app.AlertDialog).listView

    @Test
    fun geteilteUndPrivateEintraegeSindUnterscheidbar() {
        connect()
        on<DiaryListActivity> { _, activity ->
            waitFor("Partner geladen") { activity.view<androidx.appcompat.widget.Toolbar>(R.id.toolbar).subtitle == "Mit Tom" }
            for ((text, shared) in listOf("für uns" to true, "für mich" to false)) {
                activity.tap(R.id.addDiaryButton)
                val form = waitForDialog("Mit Tom teilen")
                form.findViewById<EditText>(R.id.entryEditText).append(text)
                val switch: android.widget.CompoundButton = form.findViewById(R.id.shareSwitch)
                assertTrue("Teilen ist voreingestellt", switch.isChecked)
                switch.isChecked = shared
                form.tap("Speichern")
                waitFor("gespeichert") { entries().any { it.entry.text == text } && dialog == null }
            }
            runBlocking {
                tom.diary.create("von Tom", shared = true)
                tom.sync.syncOnce()
            }
            waitFor("wartet") { activity.cards.shows("noch nicht gesendet") }
            runBlocking { app.sync.syncOnce() }
            waitFor("alles da") { activity.cards.shows("💑 Tom") && !activity.cards.shows("noch nicht gesendet") }
            assertTrue(activity.cards.shows("📝 Ich · 🔒 nur für mich"))
            runBlocking { tom.sync.syncOnce() }
            assertEquals(setOf("für uns", "von Tom"), runBlocking { tom.texts() }.toSet())

            // Auf Toms Eintrag gibt es nichts zu bearbeiten.
            val toms = activity.cards.allViews().first { it is TextView && it.text.toString() == "von Tom" }
            activity.cards.findContainingItemView(toms)!!.performClick()
            assertNull(dialog)
        }
    }

    @Test
    fun privaterEntwurfBleibtPrivat() {
        connect()
        on<DiaryListActivity> { _, activity ->
            fun open(): Pair<android.app.Dialog, android.widget.CompoundButton> {
                activity.tap(R.id.addDiaryButton)
                val form = waitForDialog("Mit Tom teilen")
                return form to form.findViewById(R.id.shareSwitch)
            }
            open().let { (form, share) ->
                assertTrue(share.isChecked)
                share.isChecked = false
                form.findViewById<EditText>(R.id.entryEditText).append("geheim")
                form.tap("Abbrechen")
            }
            waitFor("zu") { dialog == null }
            open().let { (form, share) ->
                assertEquals("geheim", form.findViewById<EditText>(R.id.entryEditText).text.toString())
                assertFalse("Der Entwurf war privat", share.isChecked)
                form.tap("Speichern")
            }
            waitFor("gespeichert") { entries().singleOrNull()?.isPrivate == true }
        }
    }

    @Test
    fun anderswoGeloeschterEintragVerliertDenTextNicht() {
        val id = runBlocking { app.diary.create("alt", shared = false).id }
        on<DiaryListActivity> { _, activity ->
            EntryDialogFragment.show(activity, id)
            val form = waitForDialog("Eintrag bearbeiten")
            waitFor("Text") { form.findViewById<EditText>(R.id.entryEditText).text.toString() == "alt" }
            form.findViewById<EditText>(R.id.entryEditText).append(" und viel Neues")
            runBlocking { app.db.diary().delete(id) }
            form.tap("Speichern")
            waitFor("erhalten") { entries().map { it.entry.text } == listOf("alt und viel Neues") }
        }
    }

    private fun write(text: String, day: LocalDate, spaceId: String = PRIVATE_SPACE) = runBlocking {
        app.db.diary().save(DiaryEntry(text = text, spaceId = spaceId, createdAt = day.startMillis() + 12 * 3_600_000))
    }

    private fun DiaryListActivity.shown() =
        cards.allViews().filter { it.id == R.id.entryText }.map { (it as TextView).text.toString() }.toList()

    private fun DiaryListActivity.searchView() =
        view<MaterialToolbar>(R.id.toolbar).menu.findItem(R.id.actionSearch).actionView as SearchView

    @Test
    fun sucheFiltertUndUeberstehtDrehen() {
        val day = LocalDate.now().minusDays(3)
        write("Am See gebadet", day)
        write("Pizza gebacken", day.minusDays(1))
        on<DiaryListActivity> { scenario, activity ->
            val item = activity.view<MaterialToolbar>(R.id.toolbar).menu.findItem(R.id.actionSearch)
            waitFor("geladen") { activity.shown().size == 2 && item.isVisible }
            item.expandActionView()
            activity.searchView().setQuery("SEE", false)
            waitFor("gefiltert") { activity.shown() == listOf("Am See gebadet") }

            scenario.recreate()
            lateinit var turned: DiaryListActivity
            scenario.onActivity { turned = it }
            waitFor("noch gefiltert") { turned.shown() == listOf("Am See gebadet") }
            repeat(20) { shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(5) }
            assertEquals("SEE", turned.searchView().query.toString())
            turned.searchView().setQuery("gibt es nicht", false)
            waitFor("nichts") { turned.text(R.id.emptyText) == "Nichts gefunden 🔍" && turned.view<View>(R.id.emptyText).isVisible }

            // Ein neuer Eintrag darf nicht hinter der Suche verschwinden.
            turned.tap(R.id.addDiaryButton)
            waitFor("wieder alle") { turned.shown().size == 2 }
            assertFalse(turned.view<MaterialToolbar>(R.id.toolbar).menu.findItem(R.id.actionSearch).isActionViewExpanded)
        }
    }

    @Test
    fun ohneEintraegeKeineSuche() = on<DiaryListActivity> { _, activity ->
        waitFor("leer") { activity.view<View>(R.id.emptyText).isVisible }
        assertFalse(activity.view<MaterialToolbar>(R.id.toolbar).menu.findItem(R.id.actionSearch).isVisible)
        assertFalse(activity.view<MaterialToolbar>(R.id.toolbar).menu.findItem(R.id.actionCalendar).isVisible)
    }

    @Test
    fun kalenderZeigtDenGewaehltenTag() {
        val day = LocalDate.now().minusDays(40)
        write("vor vierzig Tagen", day)
        write("gestern", LocalDate.now().minusDays(1))
        on<DiaryListActivity> { scenario, first ->
            waitFor("geladen") { first.shown().size == 2 }
            val menu = first.view<MaterialToolbar>(R.id.toolbar).menu
            assertTrue(menu.performIdentifierAction(R.id.actionCalendar, 0))
            first.supportFragmentManager.executePendingTransactions()
            // Der Kalender übersteht das Drehen und meldet sich danach noch.
            scenario.recreate()
            lateinit var activity: DiaryListActivity
            scenario.onActivity { activity = it }
            @Suppress("UNCHECKED_CAST")
            val picker = activity.supportFragmentManager.fragments.single { it is MaterialDatePicker<*> } as MaterialDatePicker<Long>
            waitFor("offen") { picker.dialog?.isShowing == true }
            val validator = EntryDays(longArrayOf(day.toEpochDay()))
            assertTrue(validator.isValid(EntryDays.toPicker(day)))
            assertFalse(validator.isValid(EntryDays.toPicker(day.plusDays(1))))
            val cell = picker.requireView().allViews().first { it.id == com.google.android.material.R.id.month_grid } as android.widget.GridView
            val month = cell.adapter
            val days = setOf(day, LocalDate.now().minusDays(1))
            fun at(position: Int) = (month.getItem(position) as Long?)?.let(EntryDays::fromPicker)
            // Ein Tag ohne Eintrag lässt sich nicht wählen.
            val emptyDay = (0 until month.count).first { at(it) != null && at(it) !in days }
            cell.performItemClick(cell, emptyDay, month.getItemId(emptyDay))
            assertNull(picker.selection)
            val index = (0 until month.count).first { at(it) in days }
            cell.performItemClick(cell, index, month.getItemId(index))
            picker.requireView().findViewById<View>(com.google.android.material.R.id.confirm_button).performClick()
            val chosen = EntryDays.fromPicker(picker.selection!!)
            val expected = if (chosen == day) "vor vierzig Tagen" else "gestern"
            waitFor("gefiltert auf $chosen") { activity.shown() == listOf(expected) }
            assertTrue(activity.view<View>(R.id.dayChip).isVisible)
            activity.tap(R.id.dayChip)
            waitFor("wieder alle") { activity.shown().size == 2 }
            assertFalse(activity.view<View>(R.id.dayChip).isVisible)
        }
    }

    // --- An diesem Tag ---

    @Test
    fun erinnerungFuehrtZumTag() {
        val day = LocalDate.now().minusYears(2)
        write("Unser erster Urlaub", day)
        write("Gestern", LocalDate.now().minusDays(1))
        on<MainActivity> { _, main ->
            waitFor("Karte") { main.view<View>(R.id.memoryCard).isVisible }
            assertEquals("Vor 2 Jahren", main.text(R.id.memoryTitle))
            assertEquals("Unser erster Urlaub", main.text(R.id.memoryText))
            main.tap(R.id.memoryCard)
        }
        on<DiaryListActivity>(nextIntent()!!) { scenario, activity ->
            waitFor("nur der Tag") { activity.shown() == listOf("Unser erster Urlaub") }
            activity.tap(R.id.dayChip)
            waitFor("alle") { activity.shown().size == 2 }
            scenario.recreate()
            scenario.onActivity { turned -> waitFor("bleibt so") { turned.shown().size == 2 } }
        }
    }

    @Test
    fun startseiteVerraetKeinePrivatenErinnerungen() {
        connect()
        write("Überraschung für Tom", LocalDate.now().minusYears(1))
        on<MainActivity> { _, main ->
            waitFor("Karte") { main.view<View>(R.id.memoryCard).isVisible }
            assertEquals("🔒 Ein Eintrag nur für dich", main.text(R.id.memoryText))
            assertEquals("Vor einem Jahr", main.text(R.id.memoryTitle))
        }
    }

    @Test
    fun ohneJahrestagKeineKarte() = on<MainActivity> { _, main ->
        waitFor("geladen") { main.text(R.id.thoughtCountText) == "0 Mal" }
        assertFalse(main.view<View>(R.id.memoryCard).isVisible)
    }

    // --- Fotos im Eintrag ---

    private fun image(name: String): Uri = "content://test/$name".toUri().also {
        shadowOf(app.contentResolver).registerInputStreamSupplier(it) { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }
    }

    private fun answer(activity: Activity, result: Intent) {
        val started = shadowOf(activity).nextStartedActivityForResult
        shadowOf(activity).receiveResult(started.intent, Activity.RESULT_OK, result)
    }

    private fun pick(vararg uris: Uri) = Intent().apply {
        clipData = ClipData.newRawUri(null, uris.first()).also { clip -> uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) } }
    }

    @Test
    fun fotosGehoerenZumEintrag() {
        connect()
        on<DiaryListActivity> { _, activity ->
            activity.tap(R.id.addDiaryButton)
            val form = waitForDialog("Mit Tom teilen")
            val strip: RecyclerView = form.findViewById(R.id.entryPhotoStrip)
            val info: View = form.findViewById(R.id.entryPhotoInfo)
            assertFalse(strip.isVisible || info.isVisible)
            form.findViewById<EditText>(R.id.entryEditText).append("Am See")
            form.findViewById<View>(R.id.entryAddPhoto).performClick()
            val broken = "content://test/weg".toUri()
            shadowOf(app.contentResolver).registerInputStreamSupplier(broken) {
                object : InputStream() {
                    override fun read() = throw FileNotFoundException("weg")
                }
            }
            answer(activity, pick(image("a"), image("b"), broken))
            waitFor("zwei Bilder") { strip.adapter!!.itemCount == 2 && info.isVisible }
            waitFor("Hinweis auf das dritte") { ShadowToast.getTextOfLatestToast() == "Das Bild ließ sich nicht laden. Versuch es mit einem anderen." }
            form.findViewById<CompoundButton>(R.id.shareSwitch).performClick()
            assertFalse("Ohne Teilen kein Hinweis", info.isVisible)
            assertEquals("Erst mit dem Speichern", 0, runBlocking { app.photos.photos.first().size })
            form.tap("Speichern")
            waitFor("gespeichert") { entries().singleOrNull()?.photos?.size == 2 }
            waitFor("zu sehen") { activity.cards.allViews().any { it.id == R.id.entryPhotos && it.isVisible } }
        }
        // Herausnehmen wirkt erst beim Speichern und löscht das Bild nicht.
        on<DiaryListActivity> { _, activity ->
            EntryDialogFragment.show(activity, entries().single().entry.id)
            val form = waitForDialog("Eintrag bearbeiten")
            val strip: RecyclerView = form.findViewById(R.id.entryPhotoStrip)
            waitFor("geladen") { strip.adapter!!.itemCount == 2 }
            waitFor("gezeichnet") { strip.childCount == 2 }
            strip.getChildAt(0).findViewById<View>(R.id.thumbRemove).performClick()
            waitFor("eins") { strip.adapter!!.itemCount == 1 }
            assertEquals(2, entries().single().photos.size)
            form.tap("Speichern")
            waitFor("gelöst") { entries().single().photos.size == 1 }
            assertEquals(2, runBlocking { app.photos.photos.first().size })
        }
    }

    // --- Besondere Tage ---

    @Test
    fun besondererTagErscheintAufDerStartseite() {
        on<MainActivity> { _, main ->
            waitFor("leer") { main.text(R.id.daysSubtitle) == "Jahrestag, Geburtstag und mehr" }
        }
        val since = LocalDate.now().minusDays(400)
        on<SpecialDaysActivity> { scenario, first ->
            waitFor("leer") { first.view<View>(R.id.emptyText).isVisible }
            first.tap(R.id.addDayButton)
            var form = waitForDialog("Besonderen Tag eintragen")
            form.tap("Speichern")
            assertTrue("Ohne Datum geht die Auswahl auf", form.isShowing)
            first.supportFragmentManager.executePendingTransactions()
            fun picker(activity: SpecialDaysActivity) = activity.supportFragmentManager.fragments
                .flatMap { it.childFragmentManager.fragments }.filterIsInstance<MaterialDatePicker<*>>().single()
            waitFor("Kalender") { picker(first).dialog?.isShowing == true }
            // Heute ist vorausgewählt. Nach dem Drehen muss die Bestätigung noch ankommen.
            scenario.recreate()
            lateinit var activity: SpecialDaysActivity
            scenario.onActivity { activity = it }
            waitFor("Kalender") { picker(activity).dialog?.isShowing == true }
            picker(activity).requireView().findViewById<View>(com.google.android.material.R.id.confirm_button).performClick()
            val fragment = activity.supportFragmentManager.fragments.filterIsInstance<SpecialDayDialogFragment>().single()
            form = fragment.requireDialog()
            waitFor("übernommen") { form.findViewById<TextView>(R.id.dayDateButton).text != "Datum wählen" }
            form.tap("Speichern")
            waitFor("gespeichert") { runBlocking { app.db.specialDays().all().size } == 1 }
            waitFor("Liste") { activity.view<RecyclerView>(R.id.daysRecyclerView).shows("Heute! 🎉") }

            val day = runBlocking { app.db.specialDays().all().single() }
            runBlocking { app.specialDays.save(day.copy(epochDay = since.toEpochDay(), yearly = false)) }
            waitFor("gezählt") { activity.view<RecyclerView>(R.id.daysRecyclerView).shows("Seit 400 Tagen zusammen") }
        }
        runBlocking {
            app.specialDays.save(SpecialDay(kind = SpecialKind.BIRTHDAY, title = "Tom", epochDay = LocalDate.now().plusDays(3).toEpochDay()))
        }
        on<MainActivity> { _, main ->
            waitFor("Zeile") { main.text(R.id.daysSubtitle) == "Seit 400 Tagen zusammen · Noch 3 Tage: Tom" }
        }
    }

    @Test
    fun erinnerungBrauchtErlaubnisUndLoeschenFragtNach() {
        runBlocking { app.specialDays.save(SpecialDay(id = "x", kind = SpecialKind.BIRTHDAY, title = "Tom", epochDay = 10_000)) }
        on<SpecialDaysActivity> { _, activity ->
            SpecialDayDialogFragment.show(activity, "x")
            val form = waitForDialog("Besonderen Tag ändern")
            waitFor("geladen") { form.findViewById<EditText>(R.id.dayTitleInput).text.toString() == "Tom" }
            val remind: CompoundButton = form.findViewById(R.id.dayRemind)
            remind.performClick()
            val asked = shadowOf(activity).lastRequestedPermission
            assertEquals(Manifest.permission.POST_NOTIFICATIONS, asked.requestedPermissions.single())
            activity.onRequestPermissionsResult(
                asked.requestCode, asked.requestedPermissions, intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED)
            )
            assertFalse("Ohne Erlaubnis wäre die Glocke gelogen", remind.isChecked)
            form.tap("Abbrechen")

            val list: RecyclerView = activity.view(R.id.daysRecyclerView)
            waitFor("Liste") { list.childCount == 1 }
            list.getChildAt(0).performClick()
            val menu = waitForDialog("Löschen") as androidx.appcompat.app.AlertDialog
            menu.listView.performItemClick(menu.listView.getChildAt(1), 1, 1)
            waitForDialog("„Tom“ löschen?").tap("Löschen")
            waitFor("weg") { activity.view<View>(R.id.emptyText).isVisible }
        }
    }

    // --- Automatische Sicherung ---

    @Test
    fun automatischeSicherungEinrichtenUndAusschalten() {
        runBlocking { app.diary.create("wichtig", shared = false) }
        val folder = File(app.cacheDir, "ordner").apply { mkdirs() }
        on<SettingsActivity> { _, activity ->
            waitFor("aus") { activity.text(R.id.autoBackupInfo) == "Jede Woche in einen Ordner deiner Wahl" }
            activity.tap(R.id.autoBackupCard)
            waitForDialog("nicht verschlüsselt").tap("Ordner wählen")
            answer(activity, Intent().setData(Uri.fromFile(folder)))
            waitForDialog("Gesichert: 1 Eintrag").tap("OK")
            assertEquals(1, folder.list()!!.size)
            waitFor("Stand") { activity.text(R.id.autoBackupInfo).startsWith("Zuletzt gesichert: ") }
            folder.deleteRecursively()
            fun choose(index: Int) {
                activity.tap(R.id.autoBackupCard)
                val menu = waitForDialog("Jetzt sichern") as androidx.appcompat.app.AlertDialog
                menu.listView.performItemClick(menu.listView.getChildAt(index), index, index.toLong())
            }
            choose(0)
            waitForDialog("Der Ordner ist nicht erreichbar").tap("OK")
            waitFor("Warnung") { activity.text(R.id.autoBackupInfo).startsWith("⚠️") }
            choose(2)
            waitFor("aus") { activity.text(R.id.autoBackupInfo) == "Jede Woche in einen Ordner deiner Wahl" }
            assertFalse(app.autoBackup.isOn)
        }
    }

    @Test
    fun glockeVersprichtNichtsOhneErlaubnis() {
        runBlocking { app.specialDays.save(SpecialDay(id = "x", kind = SpecialKind.BIRTHDAY, title = "Tom", epochDay = 10_000, remind = true)) }
        on<SpecialDaysActivity> { _, activity ->
            waitFor("stumm") { activity.view<RecyclerView>(R.id.daysRecyclerView).shows("Tom 🔕") }
            SpecialDayDialogFragment.show(activity, "x")
            val form = waitForDialog("Besonderen Tag ändern")
            waitFor("geladen") { form.findViewById<EditText>(R.id.dayTitleInput).text.toString() == "Tom" }
            assertFalse(form.findViewById<CompoundButton>(R.id.dayRemind).isChecked)
        }
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        on<SpecialDaysActivity> { _, activity ->
            waitFor("an") { activity.view<RecyclerView>(R.id.daysRecyclerView).shows("Tom 🔔") }
        }
    }

    @Test
    fun widgetLaesstSichAusDenEinstellungenHinzufuegen() {
        on<SettingsActivity> { _, activity -> assertFalse("Kann der Startbildschirm nicht", activity.view<View>(R.id.widgetCard).isVisible) }
        shadowOf(AppWidgetManager.getInstance(app)).setRequestPinAppWidgetSupported(true)
        on<SettingsActivity> { _, activity ->
            assertTrue(activity.view<View>(R.id.widgetCard).isVisible)
            activity.tap(R.id.widgetCard)
            assertTrue(ThoughtWidget.isUsed(app))
        }
    }

    // --- App-Sperre ---

    /** Auf dem Handy erledigt das beim Start ein ContentProvider aus dem Manifest, den Robolectric auslässt. */
    private fun watchProcess() {
        val companion = ProcessLifecycleOwner.Companion
        companion.javaClass.methods.single { it.name.startsWith("init") }.invoke(companion, app)
    }

    private fun Activity.isCovered() = !view<View>(android.R.id.content).isVisible

    @Test
    fun sperreLaesstSichNurMitAusweisSchalten() = on<SettingsActivity> { _, activity ->
        val switch: MaterialSwitch = activity.view(R.id.lockSwitch)
        activity.tap(R.id.lockCard)
        assertFalse(app.lock.enabled)
        app.unlocker.answer!!(false)
        assertFalse(switch.isChecked || app.lock.enabled)
        activity.tap(R.id.lockCard)
        app.unlocker.answer!!(true)
        assertTrue(switch.isChecked && app.lock.enabled)
        assertFalse("Gerade erst eingeschaltet", app.lock.isLocked)
        activity.tap(R.id.lockCard)
        app.unlocker.answer!!(false)
        assertTrue(switch.isChecked && app.lock.enabled)
        activity.tap(R.id.lockCard)
        app.unlocker.answer!!(true)
        assertFalse(switch.isChecked || app.lock.enabled)
    }

    @Test
    fun sperreBrauchtEineBildschirmsperre() = on<SettingsActivity> { _, activity ->
        app.unlocker.available = false
        activity.tap(R.id.lockCard)
        waitForDialog("Richte zuerst")
        assertFalse(app.lock.enabled)
    }

    @Test
    fun verlassenSperrtUndVerdecktAuchOffeneDialoge() {
        watchProcess()
        app.lock.enabled = true
        on<DiaryListActivity> { scenario, activity ->
            assertFalse(activity.isCovered())
            assertNull(nextIntent())
            activity.tap(R.id.addDiaryButton)
            val form = waitForDialog("Neuer Eintrag")
            scenario.moveToState(Lifecycle.State.CREATED)
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertTrue("Die App ist weg, also gesperrt", app.lock.isLocked)

            scenario.moveToState(Lifecycle.State.RESUMED)
            assertEquals(LockActivity::class.java.name, nextIntent()?.component?.className)
            assertTrue(activity.isCovered())
            assertFalse(form.window!!.decorView.isVisible)

            app.lock.unlock()
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertFalse(activity.isCovered())
            assertTrue(form.window!!.decorView.isVisible)
        }
    }

    @Test
    fun jederBildschirmIstNachDemStartGesperrt() {
        app.preferences.appLock = true
        listOf(
            MainActivity::class, DiaryListActivity::class, PhotoGalleryActivity::class, StatisticsActivity::class, SpecialDaysActivity::class,
            PartnerActivity::class, SettingsActivity::class, HilfeActivity::class, UeberMichActivity::class
        ).forEach { screen ->
            ActivityScenario.launch<AppCompatActivity>(Intent(app, screen.java)).use { scenario ->
                scenario.onActivity { assertTrue("${screen.simpleName} offen", it.isCovered()) }
                assertEquals(screen.simpleName, LockActivity::class.java.name, nextIntent()?.component?.className)
            }
        }
    }

    private fun lockScreen(test: (LockActivity) -> Unit) =
        Robolectric.buildActivity(LockActivity::class.java).use { test(it.setup().get()) }

    @Test
    fun sperrbildschirmOeffnetNurMitAusweis() {
        app.preferences.appLock = true
        lockScreen { activity ->
            app.unlocker.answer!!(false)
            assertTrue(app.lock.isLocked && !activity.isFinishing)
            activity.onBackPressedDispatcher.onBackPressed()
            assertTrue("Zurück führt nicht hinein", app.lock.isLocked && !activity.isFinishing)
            app.unlocker.answer = null
            activity.tap(R.id.unlockButton)
            app.unlocker.answer!!(true)
            assertTrue(!app.lock.isLocked && activity.isFinishing)
            assertTrue("Die Sperre bleibt eingeschaltet", app.lock.enabled)
        }
    }

    @Test
    fun ohneBildschirmsperreWirdNiemandAusgesperrt() {
        app.preferences.appLock = true
        app.unlocker.available = false
        lockScreen { assertTrue(it.isFinishing) }
        assertFalse(app.lock.enabled)
    }

    @Test
    @Config(sdk = [29])
    fun vorschaubildIstMitSperreVerborgen() {
        fun Activity.isSecure() = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        on<MainActivity> { _, main -> assertFalse(main.isSecure()) }
        app.lock.enabled = true
        on<MainActivity> { _, main -> assertTrue(main.isSecure()) }
    }

    // --- Partner ---

    @Test
    fun einladenFragtNachDemNamenUndTeiltDenLink() = on<PartnerActivity> { _, activity ->
        waitFor("bereit") { activity.text(R.id.partnerStatusText) == "Noch kein Partner verbunden" }
        activity.tap(R.id.inviteButtonCard)
        val form = waitForDialog("Wie heißt du?")
        form.tap("Weiter")
        assertTrue("Ohne Namen geht es nicht weiter", form.isShowing)
        form.findViewById<EditText>(R.id.myNameInput).setText("Lena")
        form.tap("Weiter")
        waitFor("wartet auf Partner") { activity.text(R.id.partnerStatusText).startsWith("Einladung verschickt") }
        lateinit var share: Intent
        waitFor("Teilen offen") { nextIntent()?.also { share = it } != null }
        val message = share.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!.getStringExtra(Intent.EXTRA_TEXT)!!
        val code = CoupleRepository.findCode(message)!!

        runBlocking { tom.couples.accept(tom.couples.lookUp(code), "Tom"); app.sync.syncOnce() }
        waitFor("verbunden") { activity.text(R.id.partnerStatusText) == "Verbunden mit: Tom" }
        assertFalse(activity.view<View>(R.id.inviteButtonCard).isVisible)
    }

    @Test
    fun einladungAusLinkAnnehmen() {
        val link = runBlocking { tom.couples.invite("Tom") }
        val intent = Intent(Intent.ACTION_VIEW, link.toUri()).setClass(app, InviteAcceptActivity::class.java)
        invited(intent) { _, activity ->
            val form = waitForDialog("Einladung von Tom")
            form.findViewById<EditText>(R.id.myNameInput).setText("Lena")
            form.tap("Annehmen")
            waitFor("fertig") { activity.isFinishing }
            assertEquals(SpaceStatus.ACTIVE, status())
            assertEquals("Verbunden mit Tom! 💕", ShadowToast.getTextOfLatestToast())
            assertEquals(MainActivity::class.java.name, nextIntent()!!.component!!.className)
        }
    }

    @Test
    fun ungueltigeEinladungErklaertSichUndEinNeuerLinkGreift() {
        val bad = InviteAcceptActivity.intent(app, "x".repeat(32))
        invited(bad) { controller, activity ->
            waitFor("Erklärung") { "abgelaufen" in activity.text(R.id.inviteStatus) }
            assertTrue(activity.view<View>(R.id.inviteClose).isVisible)
            val link = runBlocking { tom.couples.invite("Tom") }
            controller.newIntent(Intent(Intent.ACTION_VIEW, link.toUri()))
            waitForDialog("Einladung von Tom").tap("Abbrechen")
            assertTrue(activity.isFinishing)
            assertNull(status())
        }
    }

    @Test
    fun linkVonHandEinloesen() = on<PartnerActivity> { _, activity ->
        activity.tap(R.id.redeemCard)
        val form = waitForDialog("Einladung einlösen")
        form.findViewById<EditText>(R.id.codeInput).setText("quatsch")
        form.tap("Weiter")
        assertTrue(form.isShowing)
        val code = "a1".repeat(16)
        form.findViewById<EditText>(R.id.codeInput).setText("Schau mal: https://app.hackbert.org/invite?code=$code")
        form.tap("Weiter")
        assertEquals(CoupleRepository.linkFor(code), nextIntent()!!.dataString)
    }

    @Test
    fun trennenLaesstDieEintraegeDa() {
        connect()
        runBlocking { app.diary.create("unser Tag", shared = true) }
        on<PartnerActivity> { _, activity ->
            waitFor("verbunden") { activity.text(R.id.partnerStatusText) == "Verbunden mit: Tom" }
            activity.tap(R.id.disconnectButtonCard)
            waitForDialog("Ihr behaltet beide").tap("Trennen")
            waitFor("getrennt") { activity.text(R.id.partnerStatusText) == "Noch kein Partner verbunden" }
            waitFor("Meldung") { ShadowToast.getTextOfLatestToast() == "Verbindung getrennt" }
            assertEquals(listOf("unser Tag"), entries().map { it.entry.text })
        }
    }

    @Test
    fun trennenOhneInternetSagtWarum() {
        connect()
        (app.remote as FakeRemote).online.value = false
        on<PartnerActivity> { _, activity ->
            waitFor("verbunden") { activity.view<View>(R.id.disconnectButtonCard).isEnabled }
            activity.tap(R.id.disconnectButtonCard)
            waitForDialog("Partner trennen?").tap("Trennen")
            waitFor("Meldung") { ShadowToast.getTextOfLatestToast()?.startsWith("Keine Verbindung") == true }
            waitFor("wieder frei") { activity.view<View>(R.id.disconnectButtonCard).isEnabled }
            assertEquals(SpaceStatus.ACTIVE, status())
        }
    }

    @Test
    fun kontoSichernPrueftDieEingabe() {
        connect()
        on<PartnerActivity> { _, activity ->
            waitFor("Karte") { activity.text(R.id.accountTitle) == "Konto sichern" }
            activity.tap(R.id.accountCard)
            val form = waitForDialog("Konto sichern")
            val email: EditText = form.findViewById(R.id.emailInput)
            val password: EditText = form.findViewById(R.id.passwordInput)
            email.setText("lena@")
            password.setText("kurz")
            form.tap("Sichern")
            assertTrue(form.isShowing && email.error != null && password.error != null)
            email.setText("lena@example.com")
            password.setText("lang-genug")
            form.tap("Sichern")
            waitFor("gesichert") { activity.text(R.id.accountInfo) == "Gesichert mit lena@example.com" }
        }
    }

    // --- Einstellungen ---

    @Test
    fun sicherungSpeichernUndEinlesen() {
        runBlocking { app.diary.create("wichtig", shared = false) }
        val uri = "content://test/backup.zip".toUri()
        val file = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(uri, file)
        on<SettingsActivity> { _, activity ->
            activity.tap(R.id.exportCard)
            answer(activity, uri)
            waitForDialog("Gesichert: 1 Eintrag und 0 Fotos.").tap("OK")

            runBlocking { app.diary.delete(entries().single().entry.id) }
            shadowOf(app.contentResolver).registerInputStream(uri, ByteArrayInputStream(file.toByteArray()))
            activity.tap(R.id.importCard)
            answer(activity, uri)
            waitForDialog("Neu dazugekommen: 1 Eintrag").tap("OK")
            assertEquals(listOf("wichtig"), entries().map { it.entry.text })

            shadowOf(app.contentResolver).registerInputStream(uri, ByteArrayInputStream("kein zip".toByteArray()))
            activity.tap(R.id.importCard)
            answer(activity, uri)
            waitForDialog("keine gültige Sicherung")
        }
    }

    private fun answer(activity: Activity, uri: Uri) {
        val request = shadowOf(activity).nextStartedActivityForResult
        shadowOf(activity).receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(uri))
    }

    @Test
    fun kontoLoeschenLaesstDasTagebuchDa() {
        connect()
        runBlocking { app.diary.create("bleibt hier", shared = true); app.sync.syncOnce() }
        on<SettingsActivity> { _, activity ->
            waitFor("Karte") { activity.view<View>(R.id.deleteAccountCard).isVisible }
            activity.tap(R.id.deleteAccountCard)
            waitForDialog("Konto wirklich löschen?").tap("Löschen")
            waitForDialog("Konto und Serverdaten gelöscht")
            waitFor("Karte weg") { !activity.view<View>(R.id.deleteAccountCard).isVisible }
            assertNull(app.remote.uid)
            assertEquals(listOf("bleibt hier"), entries().map { it.entry.text })
        }
    }

    @Test
    fun bewertungBleibtGespeichert() = on<SettingsActivity> { _, activity ->
        activity.tap(R.id.ratingCard)
        val form = waitForDialog("Wie gefällt dir die App?")
        form.findViewById<RatingBar>(R.id.ratingBar).rating = 5f
        assertEquals("🥰 Ausgezeichnet!", form.findViewById<TextView>(R.id.ratingText).text.toString())
        form.tap("Speichern")
        assertEquals(5f, app.preferences.rating)
    }

    @Test
    @Config(sdk = [26, 36])
    fun spracheWechseltSofort() = on<SettingsActivity> { scenario, activity ->
        assertTrue(activity.view<android.widget.RadioButton>(R.id.radioGerman).isChecked)
        activity.view<android.widget.RadioButton>(R.id.radioEnglish).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("en", androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().toLanguageTags())
        scenario.recreate()
        androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.getEmptyLocaleList())
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp-port-xhdpi")
    fun englischIstVollstaendig() = on<MainActivity> { _, main ->
        assertEquals("💝 Free forever, and free of ads", main.text(R.id.freeBanner))
        main.tap(R.id.thoughtButton)
        waitFor("one") { main.text(R.id.thoughtCountText) == "1 time" }
    }

    // --- Übrige ---

    @Test
    fun hilfeWaehltDieRichtigenNummern() = on<HilfeActivity> { _, activity ->
        activity.tap(R.id.btnNummerGegenKummer)
        assertEquals("tel:116111", nextIntent()!!.dataString)
        activity.tap(R.id.btnTelefonSeelsorge)
        assertEquals("tel:08001110111", nextIntent()!!.dataString)
    }

    @Test
    fun ueberMichSpeichertUndZeigtDieEchteVersion() {
        on<UeberMichActivity> { _, activity ->
            activity.view<EditText>(R.id.aboutMeEditText).setText("Mag Kaffee")
            activity.tap(R.id.saveAboutMeButton)
            assertEquals("Version ${BuildConfig.VERSION_NAME}", activity.text(R.id.versionText))
        }
        on<UeberMichActivity> { _, activity -> assertEquals("Mag Kaffee", activity.text(R.id.aboutMeEditText)) }
    }

    /** Ab Android 15 zeichnen Apps unter die Leisten. Ältere Geräte sollen dabei nicht abstürzen. */
    @Test
    @Config(sdk = [26, 29, 33, 36])
    fun jederBildschirmStartetAufAllenAndroidVersionen() {
        listOf(
            MainActivity::class, DiaryListActivity::class, PhotoGalleryActivity::class, StatisticsActivity::class,
            PartnerActivity::class, SettingsActivity::class, HilfeActivity::class, UeberMichActivity::class
        ).forEach { screen ->
            ActivityScenario.launch<AppCompatActivity>(Intent(app, screen.java)).use { scenario ->
                shadowOf(android.os.Looper.getMainLooper()).idle()
                scenario.recreate()
                scenario.onActivity { assertFalse(it.isFinishing) }
            }
        }
    }
}

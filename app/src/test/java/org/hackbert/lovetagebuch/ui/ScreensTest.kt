package org.hackbert.lovetagebuch.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.EditText
import android.widget.RatingBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.hackbert.lovetagebuch.BuildConfig
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.data.SpaceStatus
import org.hackbert.lovetagebuch.sync.CoupleRepository
import org.hackbert.lovetagebuch.sync.FakeRemote
import org.hackbert.lovetagebuch.sync.Phone
import org.hackbert.lovetagebuch.testApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

@RunWith(RobolectricTestRunner::class)
class ScreensTest {
    private val app = testApp
    private val tom = Phone(FakeRemote(app.server))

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

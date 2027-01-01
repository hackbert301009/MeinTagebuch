package org.hackbert.lovetagebuch.sync

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import org.hackbert.lovetagebuch.data.DiaryRepository
import org.hackbert.lovetagebuch.data.PRIVATE_SPACE
import org.hackbert.lovetagebuch.data.Space
import org.hackbert.lovetagebuch.data.SpaceStatus
import org.hackbert.lovetagebuch.data.SyncState
import org.hackbert.lovetagebuch.data.ThoughtRepository
import org.hackbert.lovetagebuch.eventually
import org.hackbert.lovetagebuch.memoryDatabase
import org.hackbert.lovetagebuch.remote.Remote
import org.hackbert.lovetagebuch.remote.RemoteError
import org.hackbert.lovetagebuch.remote.RemoteException
import org.hackbert.lovetagebuch.runApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ein Handy mit eigener Datenbank und eigenem Konto. */
class Phone(val remote: Remote) {
    val db = memoryDatabase()
    val diary = DiaryRepository(db)
    val thoughts = ThoughtRepository(db)
    val sync = SyncEngine(db, remote)
    val couples = CoupleRepository(db, remote, sync)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    fun open() {
        job = sync.start(scope)
    }

    fun close() {
        job?.cancel()
    }

    suspend fun texts() = diary.items.first().map { it.entry.text }
    suspend fun status() = db.spaces().current()?.status
    suspend fun isConnected() = status() == SpaceStatus.ACTIVE
    suspend fun isDone() = db.diary().all().none { it.syncState == SyncState.PENDING }
    fun destroy() {
        scope.cancel()
    }
}

/**
 * Abläufe mit zwei Handys. Dieselben Tests laufen gegen den nachgebauten Server ([FakeScenarios]) und
 * gegen den echten Firebase-Emulator samt Zugriffsregeln ([EmulatorScenarios]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
abstract class CoupleScenarios {

    abstract fun remote(): Remote

    private val phones = mutableListOf<Phone>()
    protected fun phone() = Phone(remote()).also { phones += it }

    @After
    fun tearDown() = phones.forEach { it.destroy() }

    protected suspend fun connect(lena: Phone, tom: Phone) {
        val code = CoupleRepository.findCode(lena.couples.invite("Lena"))!!
        tom.couples.accept(tom.couples.lookUp(code), "Tom")
        lena.sync.syncOnce()
        assertTrue(lena.isConnected())
        assertTrue(tom.isConnected())
    }

    private suspend fun expectProblem(problem: InviteProblem, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: InviteException) {
            assertEquals(problem, e.problem)
            return
        }
        throw AssertionError("Erwartet: $problem")
    }

    private suspend fun expectError(vararg errors: RemoteError, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: RemoteException) {
            assertTrue("War ${e.error}", e.error in errors)
            return
        }
        throw AssertionError("Erwartet: ${errors.toList()}")
    }

    @Test
    fun einladenUndAnnehmenVerbindetBeideMitDenRichtigenNamen() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        assertEquals("Tom", lena.couples.currentSpace()!!.partnerName)
        assertEquals("Lena", tom.couples.currentSpace()!!.partnerName)
        assertNull(lena.couples.currentSpace()!!.inviteCode)
    }

    @Test
    fun beiGeoeffneterAppKommtAllesVonSelbstAn() = runApp {
        val lena = phone()
        val tom = phone()
        lena.open()
        val code = CoupleRepository.findCode(lena.couples.invite("Lena"))!!
        tom.couples.accept(tom.couples.lookUp(code), "Tom")
        tom.open()
        eventually("Lena sieht die Verbindung") { lena.isConnected() }

        val entry = lena.diary.create("Hallo Tom", shared = true)
        eventually("Eintrag bei Tom") { tom.texts() == listOf("Hallo Tom") }
        lena.diary.update(entry.id, "Hallo lieber Tom")
        eventually("Änderung bei Tom") { tom.texts() == listOf("Hallo lieber Tom") }
        tom.diary.create("Hallo Lena", shared = true)
        eventually("Antwort bei Lena") { "Hallo Lena" in lena.texts() }
        lena.diary.delete(entry.id)
        eventually("Gelöscht bei Tom") { tom.texts() == listOf("Hallo Lena") }

        tom.thoughts.think()
        eventually("Gedanke bei Lena") { lena.thoughts.today.first().fromPartner == 1 }
        assertEquals(0, lena.thoughts.total.first())
        eventually("Nichts mehr offen") { lena.isDone() && tom.isDone() }
    }

    @Test
    fun privateEintraegeVerlassenDasHandyNie() = runApp {
        val lena = phone()
        val tom = phone()
        lena.diary.create("vor der Verbindung", shared = true)
        connect(lena, tom)
        lena.diary.create("geheim", shared = false)
        val secret = lena.diary.create("erst geheim", shared = false)
        lena.sync.syncOnce()
        tom.sync.syncOnce()
        assertEquals(emptyList<String>(), tom.texts())

        lena.diary.update(secret.id, "jetzt geteilt", share = true)
        lena.sync.syncOnce()
        tom.sync.syncOnce()
        assertEquals(listOf("jetzt geteilt"), tom.texts())
        assertEquals(3, lena.texts().size)
    }

    @Test
    fun aenderungVorDemSendenUeberschreibtDerServerNicht() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        val entry = lena.diary.create("eins", shared = true)
        lena.sync.syncOnce()
        lena.diary.update(entry.id, "zwei")
        lena.sync.syncOnce()
        assertEquals(listOf("zwei"), lena.texts())
        tom.sync.syncOnce()
        assertEquals(listOf("zwei"), tom.texts())
    }

    @Test
    fun loeschenLaesstSichAuchNachDemSendenZuruecknehmen() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        val entry = lena.diary.create("bleibt doch", shared = true)
        lena.sync.syncOnce()
        val old = lena.diary.delete(entry.id)!!
        lena.sync.syncOnce()
        tom.sync.syncOnce()
        assertEquals(emptyList<String>(), tom.texts())
        lena.diary.restore(old)
        lena.sync.syncOnce()
        tom.sync.syncOnce()
        assertEquals(listOf("bleibt doch"), tom.texts())
    }

    @Test
    fun denEintragDesAnderenKannManWederAendernNochLoeschen() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        val entry = lena.diary.create("Lenas Text", shared = true)
        lena.sync.syncOnce()
        tom.sync.syncOnce()
        tom.diary.update(entry.id, "gefälscht")
        assertNull(tom.diary.delete(entry.id))
        assertEquals(listOf("Lenas Text"), tom.texts())
        assertTrue(tom.isDone())
    }

    @Test
    fun hintergrundabgleichZaehltJedenGedankenGenauEinmal() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        repeat(3) { tom.thoughts.think() }
        assertEquals(0, tom.sync.syncOnce())
        assertEquals(3, lena.sync.syncOnce())
        assertEquals(0, lena.sync.syncOnce())
        assertEquals(3, lena.thoughts.today.first().fromPartner)
    }

    @Test
    fun trennenNimmtNiemandemEtwasWeg() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        lena.diary.create("von Lena", shared = true)
        tom.diary.create("von Tom", shared = true)
        tom.sync.syncOnce()
        // Lena hat noch nicht gesendet und Toms Eintrag noch nicht geholt.
        lena.sync.disconnect()
        assertNull(lena.status())
        assertEquals(setOf("von Lena", "von Tom"), lena.texts().toSet())

        tom.sync.syncOnce()
        assertNull(tom.status())
        assertEquals(setOf("von Lena", "von Tom"), tom.texts().toSet())
        assertEquals(setOf("Lena"), tom.diary.items.first().mapNotNull { it.partnerName.takeIf { _ -> !it.entry.isMine } }.toSet())
        assertNull(tom.remote.myCoupleId())
        assertNull(lena.remote.myCoupleId())
    }

    @Test
    fun nachDemTrennenBleibtNeuesPrivatUndEinNeuanfangKlappt() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        val old = tom.diary.create("alt", shared = true)
        tom.sync.syncOnce()
        lena.sync.disconnect()
        tom.sync.syncOnce()

        assertEquals(PRIVATE_SPACE, lena.diary.create("danach", shared = true).spaceId)
        connect(tom, lena)
        tom.diary.update(old.id, "alt, geändert")
        tom.sync.syncOnce()
        lena.sync.syncOnce()
        assertTrue("alt" in lena.texts())
        assertFalse("alt, geändert" in lena.texts())
        tom.diary.create("neu", shared = true)
        tom.sync.syncOnce()
        lena.sync.syncOnce()
        assertTrue("neu" in lena.texts())
    }

    @Test
    fun beideTrennenGleichzeitig() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        lena.open()
        tom.open()
        lena.diary.create("A", shared = true)
        tom.diary.create("B", shared = true)
        eventually("beide haben alles") { lena.texts().size == 2 && tom.texts().size == 2 }
        lena.sync.disconnect()
        tom.sync.disconnect()
        eventually("beide fertig") { lena.status() == null && tom.status() == null }
        assertEquals(2, lena.texts().size)
        assertEquals(2, tom.texts().size)
    }

    @Test
    fun einladungGiltNurEinmalUndNichtFuerEinenSelbst() = runApp {
        val lena = phone()
        val tom = phone()
        val eve = phone()
        val code = CoupleRepository.findCode(lena.couples.invite("Lena"))!!
        expectProblem(InviteProblem.OWN_INVITE) { lena.couples.lookUp(code) }
        val stolen = eve.couples.lookUp(code)
        tom.couples.accept(tom.couples.lookUp(code), "Tom")
        expectProblem(InviteProblem.UNKNOWN_OR_EXPIRED) { eve.couples.lookUp(code) }
        expectError(RemoteError.DENIED) { eve.couples.accept(stolen, "Eve") }
        assertNull(eve.status())
        expectProblem(InviteProblem.ALREADY_CONNECTED) { tom.couples.invite("Tom") }
    }

    @Test
    fun neuerLinkMachtDenAltenUngueltig() = runApp {
        val lena = phone()
        val tom = phone()
        val first = CoupleRepository.findCode(lena.couples.invite("Lena"))!!
        val second = CoupleRepository.findCode(lena.couples.invite("Lena"))!!
        expectProblem(InviteProblem.UNKNOWN_OR_EXPIRED) { tom.couples.lookUp(first) }
        assertEquals("Lena", tom.couples.lookUp(second).creatorName)
        lena.sync.disconnect()
        assertNull(lena.status())
        expectProblem(InviteProblem.UNKNOWN_OR_EXPIRED) { tom.couples.lookUp(second) }
    }

    @Test
    fun habenBeideEingeladenZaehltDieAngenommeneEinladung() = runApp {
        val lena = phone()
        val tom = phone()
        val toms = CoupleRepository.findCode(tom.couples.invite("Tom"))!!
        connect(lena, tom)
        assertEquals("Lena", tom.couples.currentSpace()!!.partnerName)
        expectProblem(InviteProblem.UNKNOWN_OR_EXPIRED) { phone().couples.lookUp(toms) }
    }

    @Test
    fun gesichertesKontoHoltDasTagebuchAufEinNeuesHandy() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        val email = "lena-${System.nanoTime()}@example.com"
        lena.remote.secureAccount(email, "sehr-geheim")
        lena.diary.create("von Lena", shared = true)
        tom.diary.create("von Tom", shared = true)
        tom.thoughts.think()
        lena.sync.syncOnce()
        tom.sync.syncOnce()

        val newPhone = phone()
        newPhone.open()
        expectError(RemoteError.WRONG_LOGIN) { newPhone.couples.signInAndRestore(email, "falsch-geraten") }
        assertTrue(newPhone.couples.signInAndRestore(email, "sehr-geheim"))
        eventually("alles wieder da") { newPhone.texts().toSet() == setOf("von Lena", "von Tom") }
        assertEquals(listOf("von Lena"), newPhone.diary.items.first().filter { it.entry.isMine }.map { it.entry.text })

        newPhone.diary.create("vom neuen Handy", shared = true)
        eventually("gesendet") { newPhone.isDone() }
        tom.sync.syncOnce()
        assertTrue("vom neuen Handy" in tom.texts())
    }

    @Test
    fun kontoLoeschenRaeumtDenServerAufUndLaesstBeidenIhrTagebuch() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        val email = "lena-${System.nanoTime()}@example.com"
        lena.remote.secureAccount(email, "sehr-geheim")
        lena.diary.create("von Lena", shared = true)
        lena.sync.syncOnce()
        tom.sync.syncOnce()

        expectError(RemoteError.WRONG_LOGIN) { lena.sync.deleteAccount("falsch") }
        assertTrue(lena.isConnected())
        val coupleId = lena.couples.currentSpace()!!.id
        lena.sync.deleteAccount("sehr-geheim")
        assertNull(lena.remote.uid)
        assertNull(lena.status())
        assertEquals(listOf("von Lena"), lena.texts())
        assertEquals(emptyList<Any>(), tom.remote.readEntries(coupleId, 0))

        tom.sync.syncOnce()
        assertNull(tom.status())
        assertEquals(listOf("von Lena"), tom.texts())
        expectError(RemoteError.WRONG_LOGIN) { phone().couples.signInAndRestore(email, "sehr-geheim") }
    }

    @Test
    fun ohneDasAlteKontoLaesstSichTrotzdemTrennen() = runApp {
        val lena = phone()
        connect(lena, phone())
        lena.diary.create("bleibt", shared = true)
        lena.remote.deleteLogin()
        assertEquals(0, lena.sync.syncOnce())
        lena.sync.disconnect()
        assertNull(lena.status())
        assertEquals(listOf("bleibt"), lena.texts())
    }

    @Test
    fun angenommeneEinladungWirdNachVerbindungsabbruchWiedergefunden() = runApp {
        val lena = phone()
        val tom = phone()
        val code = CoupleRepository.findCode(lena.couples.invite("Lena"))!!
        // Der Server hat zugestimmt, aber die Antwort kam nie an: lokal steht noch nichts.
        tom.remote.acceptInvite(tom.couples.lookUp(code), "Tom")
        assertNull(tom.status())
        expectProblem(InviteProblem.ALREADY_CONNECTED) { tom.couples.lookUp(code) }
        assertTrue(tom.isConnected())
        assertNotNull(tom.couples.currentSpace()!!.partnerUid)
    }

    @Test
    fun verloreneAntwortBeimEinladenBlockiertNichts() = runApp {
        val lena = phone()
        val tom = phone()
        lena.couples.invite("Lena")
        val open = lena.couples.currentSpace()!!
        // Der Server hat den Code getauscht, Lenas Handy kennt aber noch den alten.
        lena.remote.createInvite(open.id, CoupleRepository.newCode(), open.inviteCode, "Lena")
        val code = CoupleRepository.findCode(lena.couples.invite("Lena"))!!
        tom.couples.accept(tom.couples.lookUp(code), "Tom")
        lena.sync.syncOnce()
        assertTrue(lena.isConnected())
    }

    @Test
    fun verloreneAntwortBeimZurueckziehenBlockiertNichts() = runApp {
        val lena = phone()
        repeat(2) { round ->
            lena.couples.invite("Lena")
            val open = lena.couples.currentSpace()!!
            lena.remote.withdrawInvite(open.id, open.inviteCode)
            if (round == 0) lena.sync.disconnect() else lena.sync.syncOnce()
            assertNull(lena.status())
        }
        connect(lena, phone())
    }

    @Test
    fun zurueckziehenNachdemDerPartnerSchonDaIst() = runApp {
        val lena = phone()
        val tom = phone()
        val code = CoupleRepository.findCode(lena.couples.invite("Lena"))!!
        tom.couples.accept(tom.couples.lookUp(code), "Tom")
        expectProblem(InviteProblem.ALREADY_CONNECTED) { lena.sync.disconnect() }
        assertTrue(lena.isConnected())
    }

    @Test
    fun aufEinemZweitenHandyBeendet() = runApp {
        val lena = phone()
        val second = phone()
        val third = phone()
        val tom = phone()
        connect(lena, tom)
        val email = "lena-${System.nanoTime()}@example.com"
        lena.remote.secureAccount(email, "sehr-geheim")
        lena.diary.create("bleibt", shared = true)
        lena.sync.syncOnce()
        for (other in listOf(second, third)) {
            other.couples.signInAndRestore(email, "sehr-geheim")
            other.sync.syncOnce()
        }
        lena.sync.disconnect()
        tom.sync.syncOnce()

        // Das Paar gibt es auf dem Server nicht mehr. Im Hintergrund und bei offener App fällt das auf.
        second.sync.syncOnce()
        assertNull(second.status())
        third.open()
        eventually("auch bei offener App") { third.status() == null }
        assertEquals(listOf("bleibt"), second.texts())
        assertEquals(listOf("bleibt"), third.texts())
        connect(second, tom)
    }

    @Test
    fun kontoLoeschenErreichtAuchFruehereVerbindungen() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        lena.diary.create("weg damit", shared = true)
        lena.thoughts.think()
        lena.sync.syncOnce()
        val coupleId = lena.couples.currentSpace()!!.id
        lena.sync.disconnect()
        assertEquals(1, tom.remote.readEntries(coupleId, 0).size)
        lena.sync.deleteAccount(null)
        assertEquals(0, tom.remote.readEntries(coupleId, 0).size)
        assertEquals(0, tom.remote.readThoughts(coupleId, 0).size)
        assertNull(lena.remote.uid)
    }

    @Test
    fun altesKontoBlockiertKeinenNeuanfang() = runApp {
        val lena = phone()
        lena.db.spaces().save(Space("altes-paar-0000-0000-0001", SpaceStatus.ENDING, "verlorenes-konto", createdAt = 1))
        connect(lena, phone())
    }

    @Test
    fun einladenUndAnnehmenGleichzeitigErgibtEineVerbindung() = runApp {
        val lena = phone()
        val tom = phone()
        val invite = tom.couples.lookUp(CoupleRepository.findCode(lena.couples.invite("Lena"))!!)
        listOf(
            async { runCatching { tom.couples.invite("Tom") } },
            async { tom.couples.accept(invite, "Tom") }
        ).awaitAll()
        assertEquals(1, tom.db.spaces().all().count { it.status != SpaceStatus.ENDED })
        assertEquals(invite.coupleId, tom.couples.currentSpace()!!.id)
        assertEquals(invite.coupleId, tom.remote.myCoupleId())
    }
}

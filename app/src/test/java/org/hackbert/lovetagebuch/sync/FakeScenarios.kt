package org.hackbert.lovetagebuch.sync

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.hackbert.lovetagebuch.eventually
import org.hackbert.lovetagebuch.remote.RemoteError
import org.hackbert.lovetagebuch.remote.RemoteException
import org.hackbert.lovetagebuch.runApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Dazu alles, wofür man die Verbindung gezielt unterbrechen muss. */
class FakeScenarios : CoupleScenarios() {
    private val server = FakeServer()
    override fun remote() = FakeRemote(server)

    private val Phone.net get() = (remote as FakeRemote).online

    @Test
    fun offlineGeschriebenesKommtAnSobaldWiederNetzDaIst() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        lena.open()
        tom.open()
        lena.net.value = false
        lena.diary.create("aus dem Funkloch", shared = true)
        lena.thoughts.think()
        delay(200)
        assertFalse(lena.isDone())
        assertEquals(emptyList<String>(), tom.texts())
        lena.net.value = true
        eventually("kommt an", seconds = 15) { tom.texts() == listOf("aus dem Funkloch") }
        eventually("Gedanke auch", seconds = 15) { tom.thoughts.today.first().fromPartner == 1 }
    }

    @Test
    fun aenderungWaehrendDesSendensGehtNichtUnter() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        val remote = lena.remote as FakeRemote
        lena.open()
        lateinit var id: String
        remote.beforeAnswer = {
            remote.beforeAnswer = {}
            lena.diary.update(id, "fertig")
            // Zeit genug, dass Room die Änderung meldet, während der Versand noch läuft.
            delay(300)
        }
        val started = lena.diary.create("halb", shared = false).also { id = it.id }
        lena.diary.update(started.id, "halb", share = true)
        eventually("letzter Stand gesendet") { lena.isDone() }
        tom.sync.syncOnce()
        assertEquals(listOf("fertig"), tom.texts())
    }

    @Test
    fun trennenOhneInternetAendertNichts() = runApp {
        val lena = phone()
        connect(lena, phone())
        lena.net.value = false
        try {
            lena.sync.disconnect()
            fail("Hätte scheitern müssen")
        } catch (e: RemoteException) {
            assertEquals(RemoteError.OFFLINE, e.error)
        }
        assertTrue(lena.isConnected())
        lena.net.value = true
        lena.sync.disconnect()
        assertNull(lena.status())
    }

    @Test
    fun nachBeidenAbschiedenIstDerServerLeer() = runApp {
        val lena = phone()
        val tom = phone()
        connect(lena, tom)
        lena.diary.create("weg vom Server", shared = true)
        lena.sync.disconnect()
        assertEquals(1, server.couples.value.size)
        tom.sync.syncOnce()
        assertEquals(0, server.couples.value.size)
        assertEquals(0, server.users.value.size)
        assertEquals(0, server.invites.value.size)
    }
}

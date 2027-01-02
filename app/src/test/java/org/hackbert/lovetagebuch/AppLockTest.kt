package org.hackbert.lovetagebuch

import org.hackbert.lovetagebuch.data.Preferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppLockTest {
    private var now = 1_000_000L
    private val preferences = Preferences(testApp)
    private fun lock() = AppLock(preferences) { now }

    @Test
    fun ohneSperreBleibtAllesOffen() {
        val lock = lock()
        assertFalse(lock.isLocked)
        lock.onLeave()
        lock.onReturn()
        assertFalse(lock.isLocked)
    }

    @Test
    fun einschaltenSperrtErstBeimVerlassen() {
        val lock = lock()
        lock.enabled = true
        assertFalse(lock.isLocked)
        lock.onLeave()
        assertTrue(lock.isLocked)
        lock.onReturn()
        assertTrue(lock.isLocked)
        lock.unlock()
        assertFalse(lock.isLocked)
    }

    @Test
    fun nachNeustartGesperrt() {
        lock().enabled = true
        assertTrue(lock().isLocked)
    }

    @Test
    fun auswahlVonFotosVerlangtKeinErneutesEntsperren() {
        val lock = lock().apply { enabled = true }
        lock.excuse()
        lock.onLeave()
        now += 60_000
        lock.onReturn()
        assertFalse(lock.isLocked)
        // Die Ausnahme gilt nur einmal.
        lock.onLeave()
        assertTrue(lock.isLocked)
    }

    @Test
    fun zuLangeInDerAuswahlSperrtDoch() {
        val lock = lock().apply { enabled = true }
        lock.excuse()
        lock.onLeave()
        now += 120_000
        lock.onReturn()
        assertTrue(lock.isLocked)
    }

    @Test
    fun abgebrocheneFrageHinterlaesstKeineLuecke() {
        val lock = lock().apply { enabled = true }
        lock.excuse()
        lock.endExcuse()
        lock.onLeave()
        assertTrue(lock.isLocked)
    }
}

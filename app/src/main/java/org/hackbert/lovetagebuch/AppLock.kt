package org.hackbert.lovetagebuch

import android.os.SystemClock
import org.hackbert.lovetagebuch.data.Preferences

/** Merkt sich, ob das Tagebuch gerade verschlossen ist. Nach jedem Neustart der App ist es das. */
class AppLock(
    private val preferences: Preferences,
    private val clock: () -> Long = SystemClock::elapsedRealtime
) {
    private var locked = preferences.appLock

    /** Bis dahin darf jemand in einer Auswahl von Android sein, ohne sich neu ausweisen zu müssen. */
    private var excusedUntil = 0L

    var enabled: Boolean
        get() = preferences.appLock
        set(value) {
            preferences.appLock = value
            locked = false
        }

    val isLocked: Boolean get() = enabled && locked

    fun unlock() {
        locked = false
    }

    /** Die App ist nicht mehr zu sehen. */
    fun onLeave() {
        if (clock() >= excusedUntil) locked = true
    }

    /** Ein Bildschirm der App erscheint. Wer zu lange in der Auswahl war, muss sich doch ausweisen. */
    fun onReturn() {
        if (excusedUntil != 0L && clock() >= excusedUntil) locked = true
        excusedUntil = 0
    }

    /** Vor dem Öffnen von Foto-, Datei- oder Teilen-Auswahl. */
    fun excuse() {
        excusedUntil = clock() + EXCUSE
    }

    /** Die Auswahl ist vorbei, ohne dass die App verlassen wurde. */
    fun endExcuse() {
        excusedUntil = 0
    }

    private companion object {
        const val EXCUSE = 2 * 60_000L
    }
}

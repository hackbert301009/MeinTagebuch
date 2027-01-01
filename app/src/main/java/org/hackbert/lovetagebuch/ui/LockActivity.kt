package org.hackbert.lovetagebuch.ui

import android.os.Bundle
import android.view.View
import androidx.activity.addCallback
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app

/** Liegt über allem, bis sich jemand ausgewiesen hat. */
class LockActivity : BaseActivity(R.color.background, darkStatusIcons = true) {

    override val showsContent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lock)
        findViewById<View>(R.id.unlockButton).setOnClickListener { ask() }
        // Zurück darf nicht zum Tagebuch führen, sondern aus der App heraus.
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
        ask()
    }

    private fun ask() {
        when {
            !app.lock.isLocked -> finish()
            app.unlocker.isAvailable(this) -> app.unlocker.ask(this) { success ->
                if (success) {
                    app.lock.unlock()
                    finish()
                }
            }
            else -> {
                // Wer die Bildschirmsperre des Handys abgeschaltet hat, kannte die PIN. Aussperren wäre falsch.
                app.lock.enabled = false
                toast(getString(R.string.lock_gone))
                finish()
            }
        }
    }
}

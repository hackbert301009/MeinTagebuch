package org.hackbert.lovetagebuch.ui

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.isVisible
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Wartet auf Datenbank und Oberfläche, ohne feste Pausen. */
fun waitFor(what: String, condition: () -> Boolean) {
    val end = System.nanoTime() + 10_000_000_000
    while (true) {
        shadowOf(Looper.getMainLooper()).idle()
        if (condition()) return
        if (System.nanoTime() > end) throw AssertionError("Nicht eingetreten: $what")
        Thread.sleep(5)
    }
}

fun <T : View> Activity.view(id: Int): T = findViewById(id) ?: throw AssertionError("Fehlt: ${resources.getResourceName(id)}")
fun Activity.text(id: Int) = view<TextView>(id).text.toString()
fun Activity.tap(id: Int) = check(view<View>(id).performClick()) { "Reagiert nicht: ${resources.getResourceName(id)}" }

fun View.allViews(): Sequence<View> =
    sequenceOf(this) + if (this is android.view.ViewGroup) children.flatMap { it.allViews() } else emptySequence()

fun View.shows(text: String) = allViews().any { it is TextView && it.isVisible && text in it.text }

val dialog: Dialog? get() = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }

fun waitForDialog(text: String): Dialog {
    try {
        waitFor("Dialog mit „$text“") { dialog?.window?.decorView?.shows(text) == true }
    } catch (e: AssertionError) {
        val shown = dialog?.window?.decorView?.allViews()?.filterIsInstance<TextView>()?.map { it.text }?.toList()
        throw AssertionError("${e.message}, zu sehen ist: $shown")
    }
    return dialog!!
}

fun Dialog.tap(text: String) {
    val button = window!!.decorView.allViews().first { it is TextView && it.isVisible && it.text.toString() == text && it.isClickable }
    button.performClick()
    shadowOf(Looper.getMainLooper()).idle()
}

/** Schreibt ein Bild nach build/screenshots. */
fun View.capture(name: String) {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    draw(Canvas(bitmap))
    val file = File(System.getProperty("screenshots.dir") ?: return, "$name.png")
    file.parentFile!!.mkdirs()
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

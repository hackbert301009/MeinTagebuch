package org.hackbert.lovetagebuch.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.annotation.ColorRes
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app

/**
 * Hält Inhalte von Status- und Navigationsleiste frei. Ab Android 15 zeichnen Apps sonst darunter.
 */
abstract class BaseActivity(
    @param:ColorRes private val statusBarColor: Int = R.color.primary,
    private val darkStatusIcons: Boolean = false
) : AppCompatActivity() {

    /** Nur der Sperrbildschirm zeigt nichts Privates. */
    protected open val showsContent = true

    override fun onCreate(savedInstanceState: Bundle?) {
        val status = if (darkStatusIcons) {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        } else {
            SystemBarStyle.dark(Color.TRANSPARENT)
        }
        enableEdgeToEdge(status, SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT))
        super.onCreate(savedInstanceState)

        val content = findViewById<View>(android.R.id.content)
        val background = BarsDrawable(
            bar = ContextCompat.getColor(this, statusBarColor),
            page = ContextCompat.getColor(this, R.color.background)
        )
        content.background = background
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            background.barHeight = bars.top
            WindowInsetsCompat.CONSUMED
        }
    }

    override fun onStart() {
        super.onStart()
        app.lock.onReturn()
        hideFromRecents()
        if (showsContent && app.lock.isLocked) {
            startActivity(Intent(this, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        coverIfLocked()
    }

    override fun onResume() {
        super.onResume()
        coverIfLocked()
    }

    /** Sonst blitzt der Inhalt auf, bevor der Sperrbildschirm darüber liegt. Dialoge sind eigene Fenster. */
    private fun coverIfLocked() {
        val hidden = showsContent && app.lock.isLocked
        findViewById<View>(android.R.id.content).isInvisible = hidden
        supportFragmentManager.fragments.filterIsInstance<DialogFragment>().forEach {
            it.dialog?.window?.decorView?.isInvisible = hidden
        }
    }

    /** Mit App-Sperre soll auch das Vorschaubild im App-Umschalter nichts verraten. */
    protected fun hideFromRecents() {
        val private = app.lock.enabled
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> setRecentsScreenshotEnabled(!private)
            // Ältere Geräte können das nur zusammen mit Screenshots verbieten.
            private -> window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            else -> window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    protected fun setUpToolbar(toolbar: Toolbar, title: String) {
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = title
        toolbar.setNavigationOnClickListener { finish() }
    }

    /** Sammelt nur, solange der Bildschirm sichtbar ist. */
    protected fun <T> Flow<T>.show(action: (T) -> Unit) {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { collect { action(it) } }
        }
    }

    protected fun openLink(action: String, uri: String) {
        try {
            startActivity(Intent(action, uri.toUri()))
        } catch (_: ActivityNotFoundException) {
            toast(getString(R.string.error_no_app))
        }
    }

    protected fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private class BarsDrawable(bar: Int, private val page: Int) : Drawable() {
        private val paint = Paint().apply { color = bar }
        var barHeight = 0
            set(value) {
                field = value
                invalidateSelf()
            }

        override fun draw(canvas: Canvas) {
            canvas.drawColor(page)
            canvas.drawRect(0f, 0f, bounds.width().toFloat(), barHeight.toFloat(), paint)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(filter: ColorFilter?) = Unit

        @Deprecated("Vom System nicht mehr verwendet")
        override fun getOpacity() = PixelFormat.OPAQUE
    }
}

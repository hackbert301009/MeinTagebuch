package org.hackbert.lovetagebuch.ui

import android.database.SQLException
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import java.io.IOException

class PhotoGalleryActivity : BaseActivity() {

    // Die Auswahl von Android braucht keine Berechtigung: Die App sieht nur das gewählte Bild.
    private val picker = registerForActivityResult(PickVisualMedia()) { uri -> if (uri != null) add(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_photo_gallery)
        setUpToolbar(findViewById(R.id.toolbar), getString(R.string.photos_toolbar))

        val adapter = PhotoAdapter(app.photos::file, { showPhoto(it) })
        val emptyText: TextView = findViewById(R.id.emptyText)
        val list: RecyclerView = findViewById(R.id.photoRecyclerView)
        list.layoutManager = GridLayoutManager(this, 2)
        list.adapter = adapter

        app.photos.photos.show { photos ->
            emptyText.isVisible = photos.isEmpty()
            adapter.submitList(photos)
        }
        findViewById<View>(R.id.addPhotoButton).setOnClickListener {
            app.lock.excuse()
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        }
    }

    private fun add(uri: Uri) {
        val resolver = applicationContext.contentResolver
        // Kopieren läuft in der App weiter, auch wenn sich der Bildschirm dabei dreht.
        val copy = app.scope.async {
            try {
                app.photos.add { resolver.openInputStream(uri) }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            } catch (_: SQLException) {
                null
            }
        }
        lifecycleScope.launch {
            val photo = copy.await()
            if (photo == null) toast(getString(R.string.photo_error))
            else PhotoDescriptionDialogFragment.show(this@PhotoGalleryActivity, photo.id)
        }
    }
}

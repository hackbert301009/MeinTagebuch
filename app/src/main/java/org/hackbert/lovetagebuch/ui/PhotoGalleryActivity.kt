package org.hackbert.lovetagebuch.ui

import android.database.SQLException
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.data.Photo
import java.io.IOException

class PhotoGalleryActivity : BaseActivity() {

    // Die Auswahl von Android braucht keine Berechtigung: Die App sieht nur das gewählte Bild.
    private val picker = registerForActivityResult(PickVisualMedia()) { uri -> if (uri != null) add(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_photo_gallery)
        setUpToolbar(findViewById(R.id.toolbar), getString(R.string.photos_toolbar))

        val adapter = PhotoAdapter(app.photos::file, ::showPhoto)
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

    private fun showPhoto(photo: Photo) {
        val view = layoutInflater.inflate(R.layout.dialog_photo_view, null)
        view.findViewById<ImageView>(R.id.dialogPhotoImage).load(app.photos.file(photo))
        view.findViewById<TextView>(R.id.dialogPhotoDescription).text =
            photo.description.ifBlank { getString(R.string.photo_description_none) }
        MaterialAlertDialogBuilder(this)
            .setView(view)
            .setPositiveButton(R.string.action_close, null)
            .setNeutralButton(R.string.action_edit) { _, _ -> PhotoDescriptionDialogFragment.show(this, photo.id) }
            .setNegativeButton(R.string.action_delete) { _, _ -> confirmDelete(photo) }
            .show()
    }

    private fun confirmDelete(photo: Photo) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.photo_delete_question)
            .setMessage(R.string.photo_delete_info)
            .setPositiveButton(R.string.action_delete) { _, _ -> app.scope.launch { app.photos.delete(photo.id) } }
            .setNegativeButton(R.string.invite_cancel_button, null)
            .show()
    }
}

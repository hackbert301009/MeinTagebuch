package org.hackbert.lovetagebuch.ui

import android.widget.ImageView
import android.widget.TextView
import coil3.load
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.data.Photo

/** Ein Foto groß ansehen, beschreiben oder löschen. Gleich in Galerie und Tagebuch. */
fun BaseActivity.showPhoto(photo: Photo) {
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

private fun BaseActivity.confirmDelete(photo: Photo) {
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.photo_delete_question)
        .setMessage(if (photo.entryId == null) R.string.photo_delete_info else R.string.photo_delete_info_entry)
        .setPositiveButton(R.string.action_delete) { _, _ -> app.scope.launch { app.photos.delete(photo.id) } }
        .setNegativeButton(R.string.invite_cancel_button, null)
        .show()
}

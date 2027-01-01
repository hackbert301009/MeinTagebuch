package org.hackbert.lovetagebuch.ui

import android.app.Dialog
import android.os.Bundle
import android.widget.EditText
import android.widget.ImageView
import android.widget.ScrollView
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import coil3.load
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app

/** Das Foto ist schon gespeichert. Hier kommt nur noch ein Satz dazu, wenn man mag. */
class PhotoDescriptionDialogFragment : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val app = requireContext().app
        val id = requireArguments().getString(PHOTO_ID).orEmpty()
        val view = layoutInflater.inflate(R.layout.dialog_photo_description, null)
        val input: EditText = view.findViewById(R.id.descriptionInput)
        lifecycleScope.launch {
            val photo = app.photos.get(id) ?: return@launch dismissAllowingStateLoss()
            view.findViewById<ImageView>(R.id.descriptionPhoto).load(app.photos.file(photo))
            if (savedInstanceState == null) input.setText(photo.description)
        }
        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.photo_description_title)
            .setView(ScrollView(requireContext()).apply { addView(view) })
            .setPositiveButton(R.string.rating_save) { _, _ ->
                val text = input.text.toString()
                app.scope.launch { app.photos.describe(id, text) }
            }
            .setNegativeButton(R.string.action_close, null)
            .create()
    }

    companion object {
        private const val PHOTO_ID = "photo_id"
        private const val TAG = "photo_description"

        fun show(activity: FragmentActivity, photoId: String) {
            val manager = activity.supportFragmentManager
            if (manager.isStateSaved || manager.findFragmentByTag(TAG) != null) return
            PhotoDescriptionDialogFragment().apply { arguments = Bundle().apply { putString(PHOTO_ID, photoId) } }.show(manager, TAG)
        }
    }
}

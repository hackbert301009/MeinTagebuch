package org.hackbert.lovetagebuch.ui

import android.app.Application
import android.app.Dialog
import android.database.SQLException
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.view.View
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.appcompat.app.AlertDialog
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.data.DiaryRepository
import org.hackbert.lovetagebuch.data.PRIVATE_SPACE
import org.hackbert.lovetagebuch.data.Photo
import org.hackbert.lovetagebuch.data.SpaceStatus
import java.io.IOException

class EntryViewModel(application: Application) : AndroidViewModel(application) {
    /** Erst beim Speichern wirksam. Abbrechen lässt den Eintrag, wie er war. */
    val removed = MutableStateFlow<Set<String>>(emptySet())

    /** Solange noch kopiert wird, darf nicht gespeichert werden: Das Bild fehlte sonst im Eintrag. */
    val copying = MutableStateFlow(0)
    val failed = MutableStateFlow(false)

    fun addPhotos(uris: List<Uri>, owner: String) {
        val app = getApplication<Application>().app
        copying.value += uris.size
        // Nacheinander, damit die Reihenfolge der Auswahl erhalten bleibt.
        app.scope.launch {
            for (uri in uris) {
                try {
                    app.photos.add(owner) { app.contentResolver.openInputStream(uri) }
                } catch (_: IOException) {
                    failed.value = true
                } catch (_: SecurityException) {
                    failed.value = true
                } catch (_: SQLException) {
                    failed.value = true
                } finally {
                    copying.value--
                }
            }
        }
    }
}

/** Schreiben und Bearbeiten. Jeder Tastendruck wird als Entwurf gesichert, bis gespeichert ist. */
class EntryDialogFragment : DialogFragment() {

    private val entryId: String? get() = arguments?.getString(ENTRY_ID)
    private val draftKey get() = "entry_" + (entryId ?: "new")
    private val model: EntryViewModel by lazy { ViewModelProvider(this)[EntryViewModel::class.java] }
    private val picker = registerForActivityResult(PickMultipleVisualMedia(MAX_PHOTOS)) { uris ->
        if (uris.isNotEmpty()) model.addPhotos(uris, Photo.draftOwner(entryId))
    }
    private lateinit var input: EditText
    private lateinit var share: MaterialSwitch
    private var isShared = false
    private var onShareChanged: () -> Unit = {}

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = layoutInflater.inflate(R.layout.dialog_new_entry, null)
        input = view.findViewById(R.id.entryEditText)
        share = view.findViewById(R.id.shareSwitch)
        input.filters = arrayOf(InputFilter.LengthFilter(DiaryRepository.MAX_TEXT))
        if (entryId != null) {
            view.findViewById<TextView>(R.id.entryTitle).setText(R.string.entry_edit)
            view.findViewById<TextView>(R.id.entrySubtitle).setText(R.string.entry_edit_info)
        }
        view.findViewById<ChipGroup>(R.id.promptChips).children.filterIsInstance<Chip>().forEach { chip ->
            chip.setOnClickListener { insertPrompt(chip.text) }
        }
        load(isNew = savedInstanceState == null)
        setUpPhotos(view)

        // Ein Tipp daneben soll beim Schreiben nichts schließen.
        isCancelable = false
        return MaterialAlertDialogBuilder(requireContext())
            .setView(ScrollView(requireContext()).apply { addView(view) })
            .setPositiveButton(R.string.rating_save, null)
            .setNegativeButton(R.string.invite_cancel_button, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        val button = (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE)
        button.setOnClickListener { save() }
        button.isEnabled = model.copying.value == 0
    }

    private fun setUpPhotos(view: View) {
        val app = requireContext().app
        val strip: RecyclerView = view.findViewById(R.id.entryPhotoStrip)
        val info: View = view.findViewById(R.id.entryPhotoInfo)
        val adapter = PhotoStripAdapter(app.photos::file, onRemove = { photo ->
            // Gerade erst Ausgewähltes verschwindet ganz, Gespeichertes bleibt in der Galerie.
            if (photo.isDraft) app.scope.launch { app.photos.delete(photo.id) } else model.removed.value += photo.id
        })
        strip.adapter = adapter
        fun updateInfo() {
            info.isVisible = adapter.itemCount > 0 && (isShared || share.isVisible && share.isChecked)
        }
        view.findViewById<View>(R.id.entryAddPhoto).setOnClickListener {
            app.lock.excuse()
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        }
        onShareChanged = ::updateInfo
        lifecycleScope.launch {
            combine(app.photos.ofEntry(entryId), model.removed) { photos, removed -> photos.filter { it.id !in removed } }
                .collect { photos ->
                    strip.isVisible = photos.isNotEmpty()
                    adapter.submitList(photos) { updateInfo() }
                }
        }
        lifecycleScope.launch {
            model.copying.collect { (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = it == 0 }
        }
        lifecycleScope.launch {
            model.failed.filter { it }.collect {
                model.failed.value = false
                Toast.makeText(requireContext(), R.string.photo_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun load(isNew: Boolean) {
        val app = requireContext().app
        lifecycleScope.launch {
            val entry = entryId?.let { app.diary.get(it) }
            if (entryId != null && entry == null) {
                dismissAllowingStateLoss()
                return@launch
            }
            val draft = app.preferences.draft(draftKey)
            if (isNew) {
                // Ein angefangener Text geht vor, auch wenn die App zwischendurch beendet wurde.
                input.setText(draft ?: entry?.text.orEmpty())
                input.setSelection(input.length())
            }
            val space = app.couples.currentSpace()?.takeIf { it.status == SpaceStatus.ACTIVE }
            isShared = space != null && entry?.spaceId == space.id
            if (space != null && (entry == null || entry.spaceId == PRIVATE_SPACE)) {
                share.text = getString(R.string.entry_share, space.partnerName)
                share.isVisible = true
                if (isNew) {
                    share.isChecked = if (draft == null) entry == null else app.preferences.isDraftShared(draftKey)
                }
            }
            val save = { app.preferences.saveDraft(draftKey, input.text.toString(), share.isVisible && share.isChecked) }
            input.doAfterTextChanged { save() }
            share.setOnCheckedChangeListener { _, _ ->
                save()
                onShareChanged()
            }
            onShareChanged()
        }
    }

    private fun insertPrompt(prompt: CharSequence) {
        val start = prompt.toString().trimEnd('.', '…') + " "
        val at = input.selectionStart.coerceAtLeast(0)
        val needsBreak = at > 0 && input.text[at - 1] != '\n'
        input.text.insert(at, if (needsBreak) "\n$start" else start)
        input.requestFocus()
    }

    private fun save() {
        val text = input.text.toString()
        if (text.isBlank()) {
            input.error = getString(R.string.entry_empty)
            return
        }
        val app = requireContext().app
        val id = entryId
        val key = draftKey
        val shared = share.isVisible && share.isChecked
        val removed = model.removed.value
        // Der Entwurf verschwindet erst, wenn der Eintrag sicher in der Datenbank steht.
        app.scope.launch {
            // Auf einem zweiten Handy gelöscht, während hier jemand schreibt? Dann bleibt der Text privat erhalten.
            val draft = Photo.draftOwner(id)
            if (id == null) app.diary.create(text, shared, draft)
            else if (!app.diary.update(id, text, shared, removed)) app.diary.create(text, shared = false, draft)
            app.preferences.clearDraft(key)
        }
        dismiss()
    }

    companion object {
        private const val ENTRY_ID = "entry_id"
        private const val TAG = "entry"
        private const val MAX_PHOTOS = 20

        fun show(activity: FragmentActivity, entryId: String?) {
            val manager = activity.supportFragmentManager
            if (manager.isStateSaved || manager.findFragmentByTag(TAG) != null) return
            EntryDialogFragment().apply { arguments = Bundle().apply { putString(ENTRY_ID, entryId) } }.show(manager, TAG)
        }
    }
}

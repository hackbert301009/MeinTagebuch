package org.hackbert.lovetagebuch.ui

import android.app.Dialog
import android.os.Bundle
import android.text.InputFilter
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.data.DiaryRepository
import org.hackbert.lovetagebuch.data.PRIVATE_SPACE
import org.hackbert.lovetagebuch.data.SpaceStatus

/** Schreiben und Bearbeiten. Jeder Tastendruck wird als Entwurf gesichert, bis gespeichert ist. */
class EntryDialogFragment : DialogFragment() {

    private val entryId: String? get() = arguments?.getString(ENTRY_ID)
    private val draftKey get() = "entry_" + (entryId ?: "new")
    private lateinit var input: EditText
    private lateinit var share: MaterialSwitch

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
        (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { save() }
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
            if (space != null && (entry == null || entry.spaceId == PRIVATE_SPACE)) {
                share.text = getString(R.string.entry_share, space.partnerName)
                share.isVisible = true
                if (isNew) {
                    share.isChecked = if (draft == null) entry == null else app.preferences.isDraftShared(draftKey)
                }
            }
            val save = { app.preferences.saveDraft(draftKey, input.text.toString(), share.isVisible && share.isChecked) }
            input.doAfterTextChanged { save() }
            share.setOnCheckedChangeListener { _, _ -> save() }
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
        // Der Entwurf verschwindet erst, wenn der Eintrag sicher in der Datenbank steht.
        app.scope.launch {
            // Auf einem zweiten Handy gelöscht, während hier jemand schreibt? Dann bleibt der Text privat erhalten.
            if (id == null) app.diary.create(text, shared)
            else if (!app.diary.update(id, text, shared)) app.diary.create(text, shared = false)
            app.preferences.clearDraft(key)
        }
        dismiss()
    }

    companion object {
        private const val ENTRY_ID = "entry_id"
        private const val TAG = "entry"

        fun show(activity: FragmentActivity, entryId: String?) {
            val manager = activity.supportFragmentManager
            if (manager.isStateSaved || manager.findFragmentByTag(TAG) != null) return
            EntryDialogFragment().apply { arguments = Bundle().apply { putString(ENTRY_ID, entryId) } }.show(manager, TAG)
        }
    }
}

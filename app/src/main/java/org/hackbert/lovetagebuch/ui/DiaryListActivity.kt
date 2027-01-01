package org.hackbert.lovetagebuch.ui

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.data.DiaryItem
import org.hackbert.lovetagebuch.data.SpaceStatus

class DiaryListActivity : BaseActivity() {

    private var partnerName: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_diary_list)
        val toolbar: MaterialToolbar = findViewById(R.id.toolbar)
        setUpToolbar(toolbar, getString(R.string.diary_toolbar))

        val adapter = DiaryAdapter(::showActions)
        val emptyText: TextView = findViewById(R.id.emptyText)
        val list: RecyclerView = findViewById(R.id.diaryRecyclerView)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        var newest: String? = null
        app.diary.items.show { items ->
            emptyText.isVisible = items.isEmpty()
            val first = items.firstOrNull()?.entry?.id
            adapter.submitList(items) {
                if (newest != null && first != newest) list.scrollToPosition(0)
                newest = first
            }
        }
        app.couples.current.show { space ->
            val name = space?.takeIf { it.status == SpaceStatus.ACTIVE }?.partnerName
            partnerName = name
            adapter.showPrivateLabel = name != null
            toolbar.subtitle =
                if (name != null) getString(R.string.diary_with, name) else getString(R.string.diary_personal)
        }
        findViewById<View>(R.id.addDiaryButton).setOnClickListener { EntryDialogFragment.show(this, null) }
    }

    private fun showActions(item: DiaryItem) {
        if (!item.entry.isMine) return
        val actions = arrayOf(getString(R.string.action_edit), getString(R.string.action_delete))
        MaterialAlertDialogBuilder(this)
            .setItems(actions) { _, which ->
                if (which == 0) EntryDialogFragment.show(this, item.entry.id) else confirmDelete(item)
            }
            .show()
    }

    private fun confirmDelete(item: DiaryItem) {
        val sharedWith = partnerName?.takeIf { !item.isPrivate }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.entry_delete_question)
            .apply { if (sharedWith != null) setMessage(getString(R.string.entry_delete_shared, sharedWith)) }
            .setPositiveButton(R.string.action_delete) { _, _ -> delete(item.entry.id) }
            .setNegativeButton(R.string.invite_cancel_button, null)
            .show()
    }

    private fun delete(id: String) {
        lifecycleScope.launch {
            val old = app.diary.delete(id) ?: return@launch
            Snackbar.make(findViewById(R.id.addDiaryButton), R.string.entry_deleted, Snackbar.LENGTH_LONG)
                .setAnchorView(R.id.addDiaryButton)
                .setAction(R.string.action_undo) { app.scope.launch { app.diary.restore(old) } }
                .show()
        }
    }
}

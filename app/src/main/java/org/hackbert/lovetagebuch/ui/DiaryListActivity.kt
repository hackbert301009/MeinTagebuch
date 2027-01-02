package org.hackbert.lovetagebuch.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.database.SQLException
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.widget.SearchView
import androidx.core.view.isVisible
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.Chip
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.data.DiaryItem
import org.hackbert.lovetagebuch.data.DiarySearch
import org.hackbert.lovetagebuch.data.SpaceStatus
import org.hackbert.lovetagebuch.data.toLocalDate
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class DiaryListViewModel(application: Application, private val state: SavedStateHandle) : AndroidViewModel(application) {

    data class Shown(val items: List<DiaryItem>, val all: List<DiaryItem>, val day: LocalDate?, val isFiltered: Boolean)

    val query: StateFlow<String> = state.getStateFlow(QUERY, "")

    /** Steht beim Öffnen über eine Erinnerung schon im Intent. */
    private val day = state.getStateFlow<Long?>(DAY, null)

    val shown: Flow<Shown> = combine(application.app.diary.items, query, day) { all, query, epochDay ->
        val day = epochDay?.let(LocalDate::ofEpochDay)
        Shown(DiarySearch.filter(all, query, day), all, day, query.isNotBlank() || day != null)
    }.conflate().flowOn(Dispatchers.Default)

    fun search(text: String) = state.set(QUERY, text)

    fun showDay(day: LocalDate?) = state.set(DAY, day?.toEpochDay())

    companion object {
        private const val QUERY = "query"
        const val DAY = "day"
    }
}

class DiaryListActivity : BaseActivity() {

    private val model: DiaryListViewModel by viewModels()
    private var partnerName: String? = null
    private var entries: List<DiaryItem> = emptyList()
    private var day: LocalDate? = null
    private var searchItem: MenuItem? = null
    private var calendarItem: MenuItem? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_diary_list)
        val toolbar: MaterialToolbar = findViewById(R.id.toolbar)
        setUpToolbar(toolbar, getString(R.string.diary_toolbar))

        val adapter = DiaryAdapter(app.photos::file, { showPhoto(it) }, ::showActions)
        val emptyText: TextView = findViewById(R.id.emptyText)
        val list: RecyclerView = findViewById(R.id.diaryRecyclerView)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        val dayChip: Chip = findViewById(R.id.dayChip)
        dayChip.closeIconContentDescription = getString(R.string.diary_show_all)
        dayChip.setOnClickListener { model.showDay(null) }
        dayChip.setOnCloseIconClickListener { model.showDay(null) }

        var newest: String? = null
        model.shown.show { shown ->
            val items = shown.items
            entries = shown.all
            day = shown.day
            updateMenu()
            dayChip.isVisible = shown.day != null
            dayChip.text = shown.day?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
            emptyText.isVisible = items.isEmpty()
            emptyText.setText(if (shown.isFiltered) R.string.diary_nothing_found else R.string.diary_empty)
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
        findViewById<View>(R.id.addDiaryButton).setOnClickListener {
            // Der neue Eintrag soll danach zu sehen sein, auch wenn er nicht zur Suche passt.
            searchItem?.collapseActionView()
            model.search("")
            model.showDay(null)
            EntryDialogFragment.show(this, null)
        }
        // Nach dem Drehen ist der Kalender noch offen, seine Zuhörer sind es nicht.
        (supportFragmentManager.findFragmentByTag(CALENDAR) as? MaterialDatePicker<*>)?.let(::listen)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.diary, menu)
        val item = menu.findItem(R.id.actionSearch)
        searchItem = item
        calendarItem = menu.findItem(R.id.actionCalendar)
        updateMenu()
        val search = item.actionView as SearchView
        search.queryHint = getString(R.string.diary_search)
        search.maxWidth = Int.MAX_VALUE
        val query = model.query.value
        if (query.isNotEmpty()) {
            item.expandActionView()
            search.setQuery(query, false)
            search.clearFocus()
        }
        // Erst jetzt zuhören: Das Aufklappen meldet sonst einen leeren Text und löscht die Suche.
        search.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(text: String) = false.also { search.clearFocus() }
            override fun onQueryTextChange(text: String) = true.also { model.search(text) }
        })
        return true
    }

    /** Solange es nichts zu finden gibt, bleibt die Leiste leer. */
    private fun updateMenu() {
        searchItem?.isVisible = entries.isNotEmpty()
        calendarItem?.isVisible = entries.isNotEmpty()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != R.id.actionCalendar) return super.onOptionsItemSelected(item)
        showCalendar()
        return true
    }

    private fun showCalendar() {
        if (entries.isEmpty() || supportFragmentManager.isStateSaved) return
        if (supportFragmentManager.findFragmentByTag(CALENDAR) != null) return
        val days = entries.map { it.entry.createdAt.toLocalDate() }.distinct()
        val newest = EntryDays.toPicker(days.max())
        val selected = day?.let(EntryDays::toPicker)
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(R.string.diary_calendar_title)
            .setSelection(selected)
            .setCalendarConstraints(
                CalendarConstraints.Builder()
                    .setStart(EntryDays.toPicker(days.min()))
                    .setEnd(newest)
                    .setOpenAt(selected?.coerceIn(EntryDays.toPicker(days.min()), newest) ?: newest)
                    .setValidator(EntryDays(days.map { it.toEpochDay() }.toLongArray()))
                    .build()
            )
            .build()
        listen(picker)
        picker.show(supportFragmentManager, CALENDAR)
    }

    private fun listen(picker: MaterialDatePicker<*>) {
        picker.addOnPositiveButtonClickListener { millis ->
            if (millis is Long) model.showDay(EntryDays.fromPicker(millis))
        }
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
        val notes = listOfNotNull(
            sharedWith?.let { getString(R.string.entry_delete_shared, it) },
            getString(R.string.entry_delete_photos).takeIf { item.photos.isNotEmpty() }
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.entry_delete_question)
            .apply { if (notes.isNotEmpty()) setMessage(notes.joinToString(" ")) }
            .setPositiveButton(R.string.action_delete) { _, _ -> delete(item.entry.id) }
            .setNegativeButton(R.string.invite_cancel_button, null)
            .show()
    }

    private fun delete(id: String) {
        lifecycleScope.launch {
            val old = try {
                app.diary.delete(id) ?: return@launch
            } catch (_: SQLException) {
                toast(getString(R.string.error_storage))
                return@launch
            }
            Snackbar.make(findViewById(R.id.addDiaryButton), R.string.entry_deleted, Snackbar.LENGTH_LONG)
                .setAnchorView(R.id.addDiaryButton)
                .setAction(R.string.action_undo) { app.scope.launch { app.diary.restore(old) } }
                .show()
        }
    }

    companion object {
        private const val CALENDAR = "calendar"

        /** Zeigt nur die Einträge dieses Tages. */
        fun intent(context: Context, day: LocalDate): Intent =
            Intent(context, DiaryListActivity::class.java).putExtra(DiaryListViewModel.DAY, day.toEpochDay())
    }
}

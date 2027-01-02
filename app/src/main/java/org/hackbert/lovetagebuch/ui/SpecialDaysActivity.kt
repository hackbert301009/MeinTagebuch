package org.hackbert.lovetagebuch.ui

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.daily.DayWorker
import org.hackbert.lovetagebuch.daily.Notifier
import org.hackbert.lovetagebuch.data.SpecialDay
import org.hackbert.lovetagebuch.data.SpecialDayItem

class SpecialDaysActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_special_days)
        setUpToolbar(findViewById(R.id.toolbar), getString(R.string.days_toolbar))

        val adapter = SpecialDayAdapter { showActions(it) }
        val emptyText: TextView = findViewById(R.id.emptyText)
        val list: RecyclerView = findViewById(R.id.daysRecyclerView)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        app.specialDays.days.show { days ->
            emptyText.isVisible = days.isEmpty()
            adapter.submitList(days)
        }
        findViewById<View>(R.id.addDayButton).setOnClickListener { SpecialDayDialogFragment.show(this, null) }
    }

    private fun showActions(item: SpecialDayItem) {
        val actions = arrayOf(getString(R.string.action_edit), getString(R.string.action_delete))
        MaterialAlertDialogBuilder(this)
            .setItems(actions) { _, which ->
                if (which == 0) SpecialDayDialogFragment.show(this, item.day.id) else confirmDelete(item)
            }
            .show()
    }

    private fun confirmDelete(item: SpecialDayItem) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.day_delete_question, item.day.displayTitle(this)))
            .setPositiveButton(R.string.action_delete) { _, _ ->
                app.scope.launch {
                    app.specialDays.delete(item.day.id)
                    DayWorker.schedule(app)
                }
            }
            .setNegativeButton(R.string.invite_cancel_button, null)
            .show()
    }
}

class SpecialDayAdapter(private val onClick: (SpecialDayItem) -> Unit) :
    ListAdapter<SpecialDayItem, SpecialDayAdapter.ViewHolder>(Diff) {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val emoji: TextView = view.findViewById(R.id.dayEmoji)
        val title: TextView = view.findViewById(R.id.dayTitle)
        val headline: TextView = view.findViewById(R.id.dayHeadline)
        val details: TextView = view.findViewById(R.id.dayDetails)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_special_day, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        val context = holder.itemView.context
        holder.emoji.text = item.day.kind.emoji
        holder.title.text = listOfNotNull(item.day.displayTitle(context), bell(context, item.day)).joinToString(" ")
        holder.headline.text = item.headline(context)
        holder.details.text = item.details(context)
        holder.itemView.setOnClickListener { onClick(item) }
    }

    /** Nach einem Umzug auf ein neues Handy fehlt die Erlaubnis. Dann soll die Glocke nichts versprechen. */
    private fun bell(context: Context, day: SpecialDay) =
        if (!day.remind) null else if (Notifier.needsPermission(context)) "🔕" else "🔔"

    private object Diff : DiffUtil.ItemCallback<SpecialDayItem>() {
        override fun areItemsTheSame(old: SpecialDayItem, new: SpecialDayItem) = old.day.id == new.day.id
        override fun areContentsTheSame(old: SpecialDayItem, new: SpecialDayItem) = old == new
    }
}

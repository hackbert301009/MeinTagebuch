package org.hackbert.lovetagebuch.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.data.DayCount
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

class StatisticsAdapter : ListAdapter<DayCount, StatisticsAdapter.ViewHolder>(Diff) {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val date: TextView = view.findViewById(R.id.statisticDate)
        val count: TextView = view.findViewById(R.id.statisticCount)
        val dayName: TextView = view.findViewById(R.id.statisticDayName)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_statistic_day, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        val context = holder.itemView.context
        val day = LocalDate.parse(item.day)
        val date = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
        holder.count.text = context.getString(R.string.statistics_count, item.count)
        holder.dayName.text = day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
        holder.date.text =
            if (day == LocalDate.now()) context.getString(R.string.statistics_today, date) else date
    }

    private object Diff : DiffUtil.ItemCallback<DayCount>() {
        override fun areItemsTheSame(old: DayCount, new: DayCount) = old.day == new.day
        override fun areContentsTheSame(old: DayCount, new: DayCount) = old == new
    }
}

package org.hackbert.lovetagebuch.ui

import android.os.Bundle
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app

class StatisticsActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_statistics)
        setUpToolbar(findViewById(R.id.toolbar), getString(R.string.statistics_toolbar))

        val adapter = StatisticsAdapter()
        val emptyText: TextView = findViewById(R.id.emptyText)
        val list: RecyclerView = findViewById(R.id.statisticsRecyclerView)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        app.thoughts.days.show { days ->
            emptyText.isVisible = days.isEmpty()
            adapter.submitList(days)
        }
    }
}

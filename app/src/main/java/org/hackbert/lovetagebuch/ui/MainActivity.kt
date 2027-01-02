package org.hackbert.lovetagebuch.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.core.view.isVisible
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.daily.Notifier
import org.hackbert.lovetagebuch.data.Memory
import org.hackbert.lovetagebuch.data.SpaceStatus

class MainActivity : BaseActivity(R.color.primary_dark) {

    private val askForNotifications = registerForActivityResult(RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val countText: TextView = findViewById(R.id.thoughtCountText)
        val totalText: TextView = findViewById(R.id.totalThoughtsText)
        val partnerText: TextView = findViewById(R.id.partnerThoughtsText)

        findViewById<View>(R.id.thoughtButton).setOnClickListener {
            app.scope.launch { app.thoughts.think() }
        }
        app.thoughts.total.show { totalText.text = resources.getQuantityString(R.plurals.total_thoughts, it, it) }
        combine(app.thoughts.today, app.couples.current, ::Pair).show { (today, space) ->
            countText.text = resources.getQuantityString(R.plurals.thought_count, today.mine, today.mine)
            partnerText.isVisible = today.fromPartner > 0 && space?.status == SpaceStatus.ACTIVE
            partnerText.text = resources.getQuantityString(
                R.plurals.partner_thoughts,
                today.fromPartner,
                space?.partnerName.orEmpty().ifBlank { getString(R.string.invite_default_name) },
                today.fromPartner
            )
        }

        combine(app.diary.memory, app.couples.current, ::Pair).show { (memory, space) ->
            showMemory(memory, connected = space?.status == SpaceStatus.ACTIVE)
        }

        app.couples.current.show { space ->
            if (space?.status == SpaceStatus.ACTIVE) offerNotifications()
        }

        open(R.id.settingsButton, SettingsActivity::class.java)
        open(R.id.statisticsCard, StatisticsActivity::class.java)
        open(R.id.diaryCard, DiaryListActivity::class.java)
        val daysText: TextView = findViewById(R.id.daysSubtitle)
        app.specialDays.days.show { daysText.text = summary(this, it) ?: getString(R.string.days_subtitle) }

        open(R.id.daysCard, SpecialDaysActivity::class.java)
        open(R.id.photosCard, PhotoGalleryActivity::class.java)
        open(R.id.partnerCard, PartnerActivity::class.java)
        open(R.id.hilfeCard, HilfeActivity::class.java)
        open(R.id.ueberMichCard, UeberMichActivity::class.java)
    }

    private fun showMemory(memory: Memory?, connected: Boolean) {
        val card: View = findViewById(R.id.memoryCard)
        card.isVisible = memory != null
        if (memory == null) return
        findViewById<TextView>(R.id.memoryTitle).text =
            if (memory.years > 0) resources.getQuantityString(R.plurals.memory_years, memory.years, memory.years)
            else resources.getQuantityString(R.plurals.memory_months, memory.months, memory.months)
        // Auf die Startseite schaut auch mal der Partner. Privates steht dort nicht im Klartext.
        findViewById<TextView>(R.id.memoryText).text =
            if (connected && memory.item.isPrivate) getString(R.string.memory_private) else memory.item.entry.text
        card.setOnClickListener { startActivity(DiaryListActivity.intent(this, memory.day)) }
    }

    /** Erst fragen, wenn es einen Grund gibt: Jetzt kann jemand an einen denken. */
    private fun offerNotifications() {
        if (app.preferences.askedForNotifications || !Notifier.needsPermission(this)) return
        app.preferences.askedForNotifications = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun open(view: Int, target: Class<*>) =
        findViewById<View>(view).setOnClickListener { startActivity(Intent(this, target)) }
}

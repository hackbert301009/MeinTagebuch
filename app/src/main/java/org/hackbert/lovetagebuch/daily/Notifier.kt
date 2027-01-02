package org.hackbert.lovetagebuch.daily

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.data.SpecialDayItem
import org.hackbert.lovetagebuch.ui.MainActivity
import org.hackbert.lovetagebuch.ui.SettingsActivity
import org.hackbert.lovetagebuch.ui.SpecialDaysActivity
import org.hackbert.lovetagebuch.ui.occasion

/** Alle Benachrichtigungen der App. Auf dem Sperrbildschirm steht nur, dass es etwas Neues gibt. */
class Notifier(appContext: Context) {

    // Vor Android 13 kennt nur der Bildschirm die in der App gewählte Sprache.
    private val context = ContextCompat.getContextForLanguage(appContext)

    /** „Lena denkt an dich“ */
    fun thoughts(partnerName: String, count: Int) {
        val name = partnerName.ifBlank { context.getString(R.string.invite_default_name) }
        val title = context.resources.getQuantityString(R.plurals.notification_thought, count, name, count)
        show("gedanken", R.string.notification_channel, null, title, null, MainActivity::class.java)
    }

    fun specialDay(item: SpecialDayItem) {
        val day = if (item.daysUntil == 0L) R.string.day_today else R.string.day_tomorrow
        val title = "${context.getString(day)}: ${item.occasion(context)}"
        show("besondere-tage", R.string.days_title, item.day.id, title, null, SpecialDaysActivity::class.java)
    }

    fun backupFailed() = show(
        "sicherung", R.string.auto_backup_title, null,
        context.getString(R.string.auto_backup_failed_title), context.getString(R.string.auto_backup_failed),
        SettingsActivity::class.java
    )

    private fun show(channel: String, channelName: Int, tag: String?, title: String, text: String?, target: Class<*>) {
        if (!allowed(context)) return
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(channel, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(channelName))
                .build()
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, target).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val base = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.primary))
            .setContentIntent(open)
            .setAutoCancel(true)
        val public = base.setContentTitle(context.getString(R.string.notification_public)).build()
        val notification = base
            .setContentTitle(title)
            .setContentText(text)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .build()
        try {
            // Gleiche Kennung: Eine neue Nachricht derselben Art ersetzt die alte.
            manager.notify(tag, channel.hashCode(), notification)
        } catch (_: SecurityException) {
            // Erlaubnis wurde gerade entzogen. In der App steht es trotzdem.
        }
    }

    companion object {
        fun needsPermission(context: Context) =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED

        private fun allowed(context: Context) =
            !needsPermission(context) && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
}

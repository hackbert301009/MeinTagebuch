package org.hackbert.lovetagebuch.sync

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
import org.hackbert.lovetagebuch.ui.MainActivity

/** „Lena denkt an dich“. Auf dem Sperrbildschirm steht nur, dass es etwas Neues gibt. */
class ThoughtNotifier(appContext: Context) {

    // Vor Android 13 kennt nur der Bildschirm die in der App gewählte Sprache.
    private val context = ContextCompat.getContextForLanguage(appContext)

    fun show(partnerName: String, count: Int) {
        if (!allowed(context)) return
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.notification_channel))
                .build()
        )
        val name = partnerName.ifBlank { context.getString(R.string.invite_default_name) }
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val base = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.primary))
            .setContentIntent(open)
            .setAutoCancel(true)
        val public = base.setContentTitle(context.getString(R.string.notification_public)).build()
        val notification = base
            .setContentTitle(context.resources.getQuantityString(R.plurals.notification_thought, count, name, count))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .build()
        try {
            manager.notify(ID, notification)
        } catch (_: SecurityException) {
            // Erlaubnis wurde gerade entzogen. Das Zeichen steht trotzdem in der App.
        }
    }

    companion object {
        private const val CHANNEL = "gedanken"
        private const val ID = 1

        fun needsPermission(context: Context) =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED

        private fun allowed(context: Context) =
            !needsPermission(context) && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
}

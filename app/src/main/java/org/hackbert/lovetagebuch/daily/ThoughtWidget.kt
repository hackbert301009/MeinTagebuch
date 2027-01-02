package org.hackbert.lovetagebuch.daily

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.App
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.data.SpaceStatus
import org.hackbert.lovetagebuch.sync.SyncWorker
import org.hackbert.lovetagebuch.ui.MainActivity

/** Zähler und Knopf auf dem Homescreen. Mehr steht dort nicht: Den Homescreen sieht jeder. */
class ThoughtWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        inBackground(context.app) { refresh(context.app) }

    override fun onEnabled(context: Context) = inBackground(context.app) { DayWorker.schedule(context) }

    override fun onDisabled(context: Context) = inBackground(context.app) { DayWorker.schedule(context) }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_THINK) return super.onReceive(context, intent)
        val app = context.app
        inBackground(app) {
            app.thoughts.think()
            refresh(app)
            if (app.couples.currentSpace()?.status == SpaceStatus.ACTIVE) SyncWorker.runSoon(app)
        }
    }

    /** Android beendet die App sonst vielleicht, bevor der Gedanke gespeichert ist. */
    private fun inBackground(app: App, task: suspend () -> Unit) {
        val pending: PendingResult? = goAsync()
        app.scope.launch { task() }.invokeOnCompletion { pending?.finish() }
    }

    companion object {
        const val ACTION_THINK = "org.hackbert.lovetagebuch.THINK"

        /** Leer, wenn keins da ist oder das Gerät gar keine Widgets kennt. */
        private fun ids(context: Context): IntArray = AppWidgetManager.getInstance(context)
            ?.getAppWidgetIds(ComponentName(context, ThoughtWidget::class.java)) ?: IntArray(0)

        fun isUsed(context: Context) = ids(context).isNotEmpty()

        suspend fun refresh(app: App) {
            if (isUsed(app)) show(app, app.thoughts.today.first().mine)
        }

        fun show(app: App, count: Int) {
            val ids = ids(app)
            if (ids.isNotEmpty()) AppWidgetManager.getInstance(app).updateAppWidget(ids, views(app, count))
        }

        fun views(app: App, count: Int): RemoteViews {
            // Der Startbildschirm kennt die in der App gewählte Sprache nicht.
            val context = ContextCompat.getContextForLanguage(app)
            return RemoteViews(app.packageName, R.layout.widget_thought).apply {
                setTextViewText(R.id.widgetTitle, context.getString(R.string.thought_card_title))
                setTextViewText(R.id.widgetCount, context.resources.getQuantityString(R.plurals.thought_count, count, count))
                setTextViewText(R.id.widgetButton, context.getString(R.string.thought_button))
                setOnClickPendingIntent(
                    android.R.id.background,
                    PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
                )
                setOnClickPendingIntent(
                    R.id.widgetButton,
                    PendingIntent.getBroadcast(
                        app, 0, Intent(app, ThoughtWidget::class.java).setAction(ACTION_THINK), PendingIntent.FLAG_IMMUTABLE
                    )
                )
            }
        }
    }
}

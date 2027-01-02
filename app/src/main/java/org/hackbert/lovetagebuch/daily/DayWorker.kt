package org.hackbert.lovetagebuch.daily

import android.content.Context
import android.database.SQLException
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.hackbert.lovetagebuch.app
import java.time.Duration
import java.time.ZonedDateTime

/**
 * Wacht nur auf, wenn es etwas zu tun gibt: um neun für Erinnerungen, kurz nach Mitternacht für das
 * Widget. Jeder Lauf plant den nächsten, damit Zeitumstellung und Reisen keine Rolle spielen.
 */
class DayWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext.app
        try {
            app.reminders.check()
            ThoughtWidget.refresh(app)
        } catch (_: SQLException) {
            // Speicher voll. Morgen ist ein neuer Tag, und beim Öffnen der App wird ohnehin nachgeholt.
        }
        schedule(app, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        const val NAME = "taeglich"

        /**
         * @param policy Beim Start der App [ExistingWorkPolicy.KEEP]: Vielleicht läuft gerade genau diese
         * Arbeit, und sie darf sich nicht selbst abbrechen.
         */
        suspend fun schedule(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
            val app = context.app
            val work = WorkManager.getInstance(app)
            val delay = delay(
                Reminders.now(System::currentTimeMillis),
                reminders = app.specialDays.wantsReminders(),
                widget = ThoughtWidget.isUsed(app)
            )
            if (delay == null) {
                work.cancelUniqueWork(NAME)
            } else {
                work.enqueueUniqueWork(NAME, policy, OneTimeWorkRequestBuilder<DayWorker>().setInitialDelay(delay).build())
            }
        }

        fun delay(now: ZonedDateTime, reminders: Boolean, widget: Boolean): Duration? {
            val tomorrow = now.toLocalDate().plusDays(1)
            val nine = now.with(Reminders.TIME).let { if (it.isAfter(now)) it else tomorrow.atTime(Reminders.TIME).atZone(now.zone) }
            // Ein wenig Abstand, damit der neue Tag sicher begonnen hat.
            val midnight = tomorrow.atStartOfDay(now.zone).plusSeconds(5)
            return listOfNotNull(nine.takeIf { reminders }, midnight.takeIf { widget }).minOrNull()
                ?.let { Duration.between(now, it) }
        }
    }
}

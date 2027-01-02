package org.hackbert.lovetagebuch.backup

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.daily.Notifier
import java.util.concurrent.TimeUnit

/** Sieht täglich nach, ob eine Sicherung fällig ist. Nach einem Fehler geht es so am nächsten Tag weiter. */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext.app
        if (!app.autoBackup.isDue) return Result.success()
        val failedBefore = app.preferences.autoBackupFailed
        // Einmal Bescheid geben genügt. In den Einstellungen steht es, bis es wieder klappt.
        if (app.autoBackup.run() == null && !failedBefore) Notifier(app).backupFailed()
        return Result.success()
    }

    companion object {
        const val NAME = "sicherung"

        fun schedule(context: Context, on: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!on) {
                work.cancelUniqueWork(NAME)
                return
            }
            work.enqueueUniquePeriodicWork(
                NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                    .build()
            )
        }
    }
}

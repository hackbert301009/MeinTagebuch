package org.hackbert.lovetagebuch.sync

import android.content.Context
import android.database.SQLException
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.daily.Notifier
import org.hackbert.lovetagebuch.remote.RemoteError
import org.hackbert.lovetagebuch.remote.RemoteException
import java.util.concurrent.TimeUnit

/**
 * Gleicht ab, wenn die App geschlossen ist. Android erlaubt das höchstens alle 15 Minuten und
 * verschiebt es im Energiesparmodus. Sofortige Zustellung bräuchte einen Server für Push-Nachrichten.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext.app
        return try {
            val fresh = app.sync.syncOnce()
            if (fresh > 0 && !app.isVisible) {
                Notifier(applicationContext).thoughts(app.couples.currentSpace()?.partnerName.orEmpty(), fresh)
            }
            Result.success()
        } catch (e: RemoteException) {
            // Eine Ablehnung wird durch Wiederholen nicht besser, der nächste regelmäßige Lauf genügt.
            if (e.error == RemoteError.DENIED || runAttemptCount >= 5) Result.failure() else Result.retry()
        } catch (_: SQLException) {
            Result.retry()
        }
    }

    companion object {
        private const val PERIODIC = "sync-regelmaessig"
        private const val ONCE = "sync-sofort"

        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Nur solange jemand verbunden ist. Wer allein schreibt, braucht keine Hintergrundarbeit. */
        fun schedule(context: Context, connected: Boolean) {
            val work = WorkManager.getInstance(context)
            if (connected) {
                work.enqueueUniquePeriodicWork(
                    PERIODIC,
                    ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(online).build()
                )
            } else {
                work.cancelUniqueWork(PERIODIC)
            }
        }

        /** Sendet Ausstehendes, sobald Netz da ist, auch wenn die App gleich geschlossen wird. */
        fun runSoon(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONCE,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>()
                    .setConstraints(online)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .build()
            )
        }
    }
}

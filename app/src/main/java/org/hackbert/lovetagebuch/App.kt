package org.hackbert.lovetagebuch

import android.app.Application
import android.content.Context
import android.database.SQLException
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.ExistingWorkPolicy
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.backup.AutoBackup
import org.hackbert.lovetagebuch.backup.BackupWorker
import org.hackbert.lovetagebuch.daily.DayWorker
import org.hackbert.lovetagebuch.daily.Reminders
import org.hackbert.lovetagebuch.daily.ThoughtWidget
import org.hackbert.lovetagebuch.data.AppDatabase
import org.hackbert.lovetagebuch.data.BackupManager
import org.hackbert.lovetagebuch.data.DiaryRepository
import org.hackbert.lovetagebuch.data.PhotoRepository
import org.hackbert.lovetagebuch.data.Preferences
import org.hackbert.lovetagebuch.data.SpecialDayRepository
import org.hackbert.lovetagebuch.data.ThoughtRepository
import org.hackbert.lovetagebuch.remote.FirebaseRemote
import org.hackbert.lovetagebuch.remote.Remote
import org.hackbert.lovetagebuch.sync.CoupleRepository
import org.hackbert.lovetagebuch.sync.SyncEngine
import org.hackbert.lovetagebuch.sync.SyncWorker
import org.hackbert.lovetagebuch.ui.DeviceUnlocker
import org.hackbert.lovetagebuch.ui.Unlocker
import java.io.File

/** Baut die Teile der App einmal zusammen. Für Tests lassen sich Datenbank und Server ersetzen. */
open class App : Application() {

    /** Für Arbeit, die das Schließen eines Bildschirms überleben soll, zum Beispiel Speichern. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, error ->
        // Ein voller Speicher soll die App nicht beenden. Der Entwurf bleibt dann erhalten.
        if (error !is SQLException) throw error
        Log.w("App", "Datenbank nicht beschreibbar", error)
        val context = ContextCompat.getContextForLanguage(this)
        Toast.makeText(this, context.getString(R.string.error_storage), Toast.LENGTH_LONG).show()
    })

    open val db: AppDatabase by lazy { AppDatabase.open(this) }
    open val remote: Remote by lazy { FirebaseRemote(FirebaseAuth.getInstance(), FirebaseDatabase.getInstance()) }

    val preferences by lazy { Preferences(this) }
    val diary by lazy { DiaryRepository(db) }
    val thoughts by lazy { ThoughtRepository(db) }
    val photos by lazy { PhotoRepository(db, File(filesDir, "photos")) }
    val specialDays by lazy { SpecialDayRepository(db) }
    val backup by lazy { BackupManager(db, photos, preferences) }
    val reminders by lazy { Reminders(this, specialDays, preferences) }
    open val autoBackup by lazy { AutoBackup(this, backup, preferences) }
    val sync by lazy { SyncEngine(db, remote) }
    val couples by lazy { CoupleRepository(db, remote, sync) }

    val lock by lazy { AppLock(preferences) }
    open val unlocker: Unlocker by lazy { DeviceUnlocker() }

    var isVisible = false
        private set

    override fun onCreate() {
        super.onCreate()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) = lock.onLeave()
        })
        startSync()
    }

    protected open fun startSync() {
        scope.launch {
            couples.current.map { it != null }.distinctUntilChanged()
                .collect { SyncWorker.schedule(this@App, connected = it) }
        }
        scope.launch {
            // Holt nach, was Android im Energiesparmodus verschoben hat.
            reminders.check()
            DayWorker.schedule(this@App, ExistingWorkPolicy.KEEP)
        }
        BackupWorker.schedule(this, autoBackup.isOn)
        scope.launch { thoughts.today.map { it.mine }.distinctUntilChanged().collect { ThoughtWidget.show(this@App, it) } }
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            private var job: Job? = null

            override fun onStart(owner: LifecycleOwner) {
                isVisible = true
                job = sync.start(scope)
            }

            override fun onStop(owner: LifecycleOwner) {
                isVisible = false
                job?.cancel()
                scope.launch { if (couples.currentSpace() != null) SyncWorker.runSoon(this@App) }
            }
        })
    }
}

val Context.app: App get() = applicationContext as App

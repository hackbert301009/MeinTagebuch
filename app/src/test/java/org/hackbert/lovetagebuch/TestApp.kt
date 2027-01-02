package org.hackbert.lovetagebuch

import android.content.Context
import android.os.Looper
import androidx.documentfile.provider.DocumentFile
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.hackbert.lovetagebuch.backup.AutoBackup
import org.hackbert.lovetagebuch.data.AppDatabase
import org.hackbert.lovetagebuch.remote.Remote
import org.hackbert.lovetagebuch.sync.FakeRemote
import org.hackbert.lovetagebuch.sync.FakeServer
import org.hackbert.lovetagebuch.ui.Unlocker
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.lang.reflect.Modifier

/** Die echte App mit Datenbank im Speicher und einem nachgebauten Server. */
class TestApp : App() {
    val server = FakeServer()
    override val db: AppDatabase by lazy { memoryDatabase() }
    override val remote: Remote by lazy { FakeRemote(server) }

    /** Echte Ordner statt der Ordnerauswahl von Android. */
    override val autoBackup by lazy { AutoBackup(this, backup, preferences) { DocumentFile.fromFile(File(it.path!!)) } }
    override val unlocker = FakeUnlocker()

    override fun onCreate() {
        // AndroidX merkt sich die erste App für alle ViewModels. Im Test gibt es aber je Test eine neue.
        ViewModelProvider.AndroidViewModelFactory::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && it.type == ViewModelProvider.AndroidViewModelFactory::class.java }
            .also { check(it.isNotEmpty()) }
            .forEach { it.isAccessible = true; it.set(null, null) }
        super.onCreate()
    }

    /** Die Tests starten den Abgleich selbst, wenn sie ihn brauchen. */
    override fun startSync() = Unit
}

/** Statt Fingerabdruck: Der Test entscheidet, wie die Frage ausgeht. */
class FakeUnlocker : Unlocker {
    var available = true
    var answer: ((Boolean) -> Unit)? = null
    override fun isAvailable(context: Context) = available
    override fun ask(activity: FragmentActivity, onResult: (Boolean) -> Unit) {
        answer = onResult
    }
}

val testApp: TestApp get() = ApplicationProvider.getApplicationContext()

fun memoryDatabase(): AppDatabase = Room.inMemoryDatabaseBuilder(
    ApplicationProvider.getApplicationContext(),
    AppDatabase::class.java
).build()

/** Führt [block] im Hintergrund aus und hält dabei den Hauptthread am Laufen, wie auf einem Handy. */
@OptIn(ExperimentalCoroutinesApi::class)
fun <T> runApp(timeoutMillis: Long = 30_000, block: suspend CoroutineScope.() -> T): T {
    val scope = CoroutineScope(Dispatchers.Default)
    val result = scope.async { withTimeout(timeoutMillis) { block() } }
    try {
        while (!result.isCompleted) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
        result.getCompletionExceptionOrNull()?.let { throw it }
        return result.getCompleted()
    } finally {
        scope.cancel()
    }
}

/** Wartet, bis etwas eintritt, und meldet sonst, worauf gewartet wurde. */
suspend fun eventually(what: String, seconds: Int = 10, condition: suspend () -> Boolean) {
    repeat(seconds * 50) {
        if (condition()) return
        delay(20)
    }
    throw AssertionError("Nicht eingetreten: $what")
}

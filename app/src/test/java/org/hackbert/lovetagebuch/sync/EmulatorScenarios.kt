package org.hackbert.lovetagebuch.sync

import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import org.hackbert.lovetagebuch.remote.FirebaseRemote
import org.junit.Assume.assumeTrue
import org.junit.Before
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Ende zu Ende: echte Firebase-Bibliothek, echter Server-Emulator, echte Regeln.
 * Start: `cd firebase-tests && npm run e2e`. Ohne Emulator überspringt ein normaler Testlauf diese Klasse.
 */
class EmulatorScenarios : CoupleScenarios() {

    @Before
    fun setUp() {
        assumeTrue("Läuft nur mit Firebase-Emulator", System.getenv("FIREBASE_E2E") == "1")
        val rules = File("../database.rules.json").readBytes()
        val connection = URL("http://127.0.0.1:9000/.settings/rules.json?ns=$NAMESPACE").openConnection()
        (connection as HttpURLConnection).run {
            requestMethod = "PUT"
            doOutput = true
            setRequestProperty("Authorization", "Bearer owner")
            outputStream.use { it.write(rules) }
            check(responseCode == 200) { "Regeln nicht geladen: $responseCode" }
        }
    }

    override fun remote(): FirebaseRemote {
        val options = FirebaseOptions.Builder()
            .setProjectId(NAMESPACE)
            .setApplicationId("1:1:android:1")
            .setApiKey("emulator")
            .setDatabaseUrl("https://$NAMESPACE.firebaseio.com")
            .build()
        // Jedes Handy bekommt eine eigene Firebase-Instanz und damit eine eigene Anmeldung.
        val app = FirebaseApp.initializeApp(
            ApplicationProvider.getApplicationContext(), options, UUID.randomUUID().toString()
        )
        val auth = FirebaseAuth.getInstance(app).apply { useEmulator("127.0.0.1", 9099) }
        val database = FirebaseDatabase.getInstance(app).apply { useEmulator("127.0.0.1", 9000) }
        return FirebaseRemote(auth, database)
    }

    private companion object {
        const val NAMESPACE = "demo-tagebuch"
    }
}

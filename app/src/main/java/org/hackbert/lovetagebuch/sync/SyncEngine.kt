package org.hackbert.lovetagebuch.sync

import android.database.SQLException
import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.hackbert.lovetagebuch.data.AppDatabase
import org.hackbert.lovetagebuch.data.DiaryEntry
import org.hackbert.lovetagebuch.data.Space
import org.hackbert.lovetagebuch.data.SpaceStatus
import org.hackbert.lovetagebuch.data.SyncState
import org.hackbert.lovetagebuch.data.Thought
import org.hackbert.lovetagebuch.remote.Remote
import org.hackbert.lovetagebuch.remote.RemoteCouple
import org.hackbert.lovetagebuch.remote.RemoteEntry
import org.hackbert.lovetagebuch.remote.RemoteError
import org.hackbert.lovetagebuch.remote.RemoteException
import org.hackbert.lovetagebuch.remote.RemoteThought

/**
 * Gleicht Room mit dem Server ab. Room ist die einzige Quelle der Oberfläche.
 *
 * - Eigene Änderungen stehen als [SyncState.PENDING] in Room, bis der Server sie bestätigt.
 * - Nur der Verfasser ändert einen Eintrag. Echte Konflikte zwischen den Partnern gibt es daher nicht.
 * - Beim Beenden wird zuerst alles abgeholt, dann die Verbindung gelöst. Lokal geht nichts verloren.
 */
class SyncEngine(
    private val db: AppDatabase,
    private val remote: Remote,
    private val clock: () -> Long = System::currentTimeMillis
) {

    private val mutex = Mutex()
    private val restarts = MutableStateFlow(0)

    /** Nach einer Anmeldung: Dieselbe Verbindung darf ab jetzt wieder abgleichen. */
    fun restart() = restarts.update { it + 1 }

    /** Läuft, solange die App sichtbar ist. */
    fun start(scope: CoroutineScope): Job = scope.launch {
        val current = db.spaces().observeCurrent().map { it?.let { space -> space.id to space.status } }
        combine(current, restarts, ::Pair)
            .distinctUntilChanged()
            .collectLatest { (space, _) -> if (space != null) follow(space.first, space.second) }
    }

    private suspend fun follow(spaceId: String, status: SpaceStatus) = coroutineScope {
        // Ohne das passende Konto lehnt der Server alles ab. Der Partnerbildschirm zeigt dann den Hinweis.
        val space = db.spaces().get(spaceId)?.takeIf { it.myUid == remote.uid } ?: return@coroutineScope
        if (status == SpaceStatus.ENDING) {
            retrying { syncOnce() }
            return@coroutineScope
        }
        launch {
            // Abgelehnt kann heißen, dass es das Paar nicht mehr gibt. Das klärt ein voller Abgleich.
            remote.observeCouple(spaceId).resilient { syncOnce() }.collectLatest { couple ->
                retrying { mutex.withLock { applyCouple(spaceId, couple) } }
            }
        }
        if (status != SpaceStatus.ACTIVE) return@coroutineScope
        launch {
            remote.observeEntries(spaceId, space.entryCursor.withOverlap()).resilient()
                .collect { retrying { applyEntries(spaceId, it) } }
        }
        launch {
            remote.observeThoughts(spaceId, space.thoughtCursor.withOverlap()).resilient()
                .collect { retrying { applyThoughts(spaceId, it) } }
        }
        launch {
            combine(
                db.diary().observePendingCount(spaceId),
                db.thoughts().observePendingCount(spaceId)
            ) { entries, thoughts -> entries + thoughts }
                // Jede Meldung zählt, auch bei gleicher Anzahl: Ändert man einen Eintrag, während er
                // gerade gesendet wird, bleibt die Zahl gleich und es gibt trotzdem etwas zu tun.
                .conflate()
                .collect { if (it > 0) retrying { mutex.withLock { push(spaceId) } } }
        }
    }

    /**
     * Ein vollständiger Abgleich, zum Beispiel im Hintergrund.
     * @return Zahl der neuen Zeichen vom Partner
     */
    suspend fun syncOnce(): Int = mutex.withLock {
        val space = db.spaces().current() ?: return@withLock 0
        if (space.myUid != remote.uid) return@withLock 0
        if (space.status == SpaceStatus.ENDING) {
            finishEnding(space)
            return@withLock 0
        }
        applyCouple(space.id, readCouple(space) ?: return@withLock 0)
        val now = db.spaces().get(space.id) ?: return@withLock 0
        if (now.status != SpaceStatus.ACTIVE) return@withLock 0
        push(now.id)
        pull(now)
    }

    /** Beendet die Verbindung für beide. Braucht Internet; schlägt es fehl, bleibt alles, wie es war. */
    suspend fun disconnect() = mutex.withLock {
        val space = db.spaces().current() ?: return@withLock
        if (space.myUid != remote.uid) {
            // Das Konto von damals gibt es hier nicht mehr. Auf dem Server können wir nichts beenden.
            forget(space)
            return@withLock
        }
        when (space.status) {
            SpaceStatus.PENDING -> {
                val couple = readCouple(space) ?: return@withLock
                if (couple.b != null) {
                    applyCouple(space.id, couple)
                    throw InviteException(InviteProblem.ALREADY_CONNECTED)
                }
                remote.withdrawInvite(space.id, space.inviteCode)
                db.spaces().delete(space.id)
            }

            SpaceStatus.ACTIVE -> {
                // Der Partner könnte schneller gewesen sein, dann ist das Ende schon eingetragen.
                val couple = readCouple(space) ?: return@withLock
                if (!couple.ended) {
                    push(space.id)
                    remote.endCouple(space.id)
                }
                beginEnding(space.id)
                finishEndingQuietly(space.id)
            }

            SpaceStatus.ENDING -> finishEnding(space)
            SpaceStatus.ENDED -> Unit
        }
    }

    /**
     * Löscht eigene Inhalte und das Konto auf dem Server. Auf dem Gerät bleibt alles erhalten.
     */
    suspend fun deleteAccount(password: String?) {
        if (password != null) remote.confirmPassword(password)
        mutex.withLock {
            val uid = remote.uid
            db.spaces().current()?.takeIf { it.myUid == uid && it.status != SpaceStatus.ENDING }?.let { space ->
                readCouple(space)?.let { applyCouple(space.id, it) }
            }
            db.spaces().current()?.takeIf { it.myUid == uid && it.status == SpaceStatus.ACTIVE }?.let { space ->
                remote.endCouple(space.id)
                beginEnding(space.id)
            }
            // Auch frühere Verbindungen: Dort liegt noch etwas, bis der andere die App wieder öffnet.
            db.spaces().all()
                .filter { it.myUid == uid && (it.status == SpaceStatus.ENDING || it.status == SpaceStatus.ENDED) }
                .forEach { eraseIfPresent(it.id) }
        }
        disconnect()
        remote.deleteLogin()
    }

    private suspend fun eraseIfPresent(spaceId: String) {
        try {
            remote.eraseMyContent(spaceId)
        } catch (e: RemoteException) {
            // Abgelehnt: Das Paar ist schon vollständig gelöscht.
            if (e.error != RemoteError.DENIED) throw e
        }
    }

    /**
     * Null heißt: Der Server kennt die Verbindung nicht mehr, zum Beispiel weil sie auf einem zweiten
     * Handy beendet wurde. Dann ist sie hier auch zu Ende, die Einträge bleiben.
     */
    private suspend fun readCouple(space: Space): RemoteCouple? = try {
        remote.readCouple(space.id)
    } catch (e: RemoteException) {
        if (e.error != RemoteError.DENIED || remote.myCoupleId() == space.id) throw e
        forget(space)
        null
    }

    private suspend fun forget(space: Space) {
        if (space.status == SpaceStatus.PENDING) db.spaces().delete(space.id) else closeLocally(space.id)
    }

    private suspend fun applyCouple(spaceId: String, couple: RemoteCouple) {
        val space = db.spaces().get(spaceId) ?: return
        if (space.status == SpaceStatus.ENDED || space.status == SpaceStatus.ENDING) return
        val partner = couple.partnerOf(space.myUid)
        if (couple.ended) {
            beginEnding(spaceId)
            finishEndingQuietly(spaceId)
        } else if (partner != null) {
            db.withTransaction {
                val current = db.spaces().get(spaceId) ?: return@withTransaction
                val updated = current.copy(
                    status = SpaceStatus.ACTIVE,
                    partnerUid = partner.uid,
                    partnerName = partner.name,
                    inviteCode = null
                )
                if (updated != current) db.spaces().save(updated)
            }
        }
    }

    /** Holt den letzten Stand und löst die Einträge vom Server. Ab hier ist alles nur noch lokal. */
    private suspend fun beginEnding(spaceId: String) {
        pull(db.spaces().get(spaceId) ?: return)
        db.detach(spaceId, SpaceStatus.ENDING)
    }

    private suspend fun finishEnding(space: Space) {
        try {
            remote.leaveCouple(space.id)
        } catch (e: RemoteException) {
            // Abgelehnt heißt hier: Der andere hat das beendete Paar schon ganz aufgeräumt.
            if (e.error != RemoteError.DENIED) throw e
        }
        closeLocally(space.id)
    }

    private suspend fun closeLocally(spaceId: String) = db.detach(spaceId, SpaceStatus.ENDED)

    /** Das Aufräumen auf dem Server darf warten, der nächste Abgleich holt es nach. */
    private suspend fun finishEndingQuietly(spaceId: String) {
        val space = db.spaces().get(spaceId) ?: return
        try {
            finishEnding(space)
        } catch (e: RemoteException) {
            Log.w(TAG, "Abmeldung vom Server folgt später: ${e.error}")
        }
    }

    private suspend fun push(spaceId: String) {
        for (entry in db.diary().pending(spaceId)) {
            remote.pushEntry(
                spaceId,
                RemoteEntry(entry.id, remote.uid.orEmpty(), entry.text, entry.createdAt, entry.updatedAt, entry.deleted)
            )
            db.diary().markSynced(entry.id, entry.updatedAt)
        }
        for (thought in db.thoughts().pending(spaceId)) {
            remote.pushThought(spaceId, thought.id)
            db.thoughts().markSynced(thought.id)
        }
        db.diary().purgeDeleted()
    }

    private suspend fun pull(space: Space): Int {
        applyEntries(space.id, remote.readEntries(space.id, space.entryCursor.withOverlap()))
        return applyThoughts(space.id, remote.readThoughts(space.id, space.thoughtCursor.withOverlap()))
    }

    private suspend fun applyEntries(spaceId: String, entries: List<RemoteEntry>) = db.withTransaction {
        val space = db.spaces().get(spaceId) ?: return@withTransaction
        if (space.status == SpaceStatus.ENDED) return@withTransaction
        for (remoteEntry in entries) {
            val local = db.diary().get(remoteEntry.id)
            val mine = remoteEntry.author == space.myUid
            // Ungesendete eigene Änderungen sind neuer als alles auf dem Server.
            if (local?.syncState == SyncState.PENDING) continue
            // Eine fremde Kennung darf nie einen eigenen oder privaten Eintrag ersetzen.
            if (local != null && (local.spaceId != spaceId || local.isMine != mine)) continue
            if (remoteEntry.deleted) {
                if (local != null) db.diary().delete(local.id)
            } else {
                db.diary().save(
                    DiaryEntry(
                        id = remoteEntry.id,
                        spaceId = spaceId,
                        isMine = mine,
                        text = remoteEntry.text,
                        createdAt = remoteEntry.createdAt,
                        updatedAt = if (mine && local != null) local.updatedAt else remoteEntry.updatedAt,
                        syncState = SyncState.SYNCED
                    )
                )
            }
        }
        // Nur Zeiten des Partners zählen: Bei eigenen schätzt Firebase den Wert vorab mit der Geräteuhr.
        entries.filter { it.author != space.myUid }.maxOfOrNull { it.updatedAt }
            ?.let { db.spaces().advanceEntryCursor(spaceId, it) }
    }

    private suspend fun applyThoughts(spaceId: String, thoughts: List<RemoteThought>): Int = db.withTransaction {
        val space = db.spaces().get(spaceId) ?: return@withTransaction 0
        if (space.status == SpaceStatus.ENDED) return@withTransaction 0
        var fresh = 0
        for (thought in thoughts) {
            val mine = thought.author == space.myUid
            val row = db.thoughts().insert(
                Thought(thought.id, spaceId, mine, thought.at, SyncState.SYNCED)
            )
            // Was älter als ein Tag ist, etwa nach einem Handywechsel, soll niemanden mehr wecken.
            if (row != -1L && !mine && thought.at > clock() - DAY) fresh++
        }
        thoughts.filter { it.author != space.myUid }.maxOfOrNull { it.at }
            ?.let { db.spaces().advanceThoughtCursor(spaceId, it) }
        fresh
    }

    private fun Long.withOverlap() = (this - CURSOR_OVERLAP).coerceAtLeast(0)

    /** Bricht ein Beobachter ab, versucht er es mit wachsendem Abstand erneut. */
    private fun <T> Flow<T>.resilient(onDenied: suspend () -> Unit = {}): Flow<T> = retryWhen { cause, attempt ->
        if (cause !is RemoteException) return@retryWhen false
        Log.w(TAG, "Verbindung unterbrochen: ${cause.error}")
        if (cause.error == RemoteError.DENIED) {
            try {
                onDenied()
            } catch (e: RemoteException) {
                Log.w(TAG, "Auch der Abgleich scheitert: ${e.error}")
            } catch (e: SQLException) {
                Log.w(TAG, "Datenbank nicht beschreibbar", e)
            }
        }
        delay(backoff(attempt))
        true
    }

    private suspend fun retrying(block: suspend () -> Unit) {
        var attempt = 0L
        while (true) {
            try {
                return block()
            } catch (e: RemoteException) {
                Log.w(TAG, "Abgleich fehlgeschlagen: ${e.error}")
            } catch (e: SQLException) {
                // Meist ist der Speicher voll. Später noch einmal, statt abzustürzen.
                Log.w(TAG, "Datenbank nicht beschreibbar", e)
            }
            delay(backoff(attempt++))
        }
    }

    private fun backoff(attempt: Long) = (2_000L shl attempt.coerceAtMost(4).toInt()).coerceAtMost(30_000)

    private companion object {
        const val TAG = "SyncEngine"

        /** Sicherheitsabstand, falls Änderungen in anderer Reihenfolge eintreffen. */
        const val CURSOR_OVERLAP = 5 * 60 * 1000L
        const val DAY = 24 * 60 * 60 * 1000L
    }
}

/** Ab jetzt gehören die Einträge nur noch diesem Gerät. */
internal suspend fun AppDatabase.detach(spaceId: String, status: SpaceStatus) = withTransaction {
    diary().detach(spaceId)
    diary().purgeDeleted()
    thoughts().detach(spaceId)
    spaces().get(spaceId)?.let { spaces().save(it.copy(status = status, inviteCode = null)) }
}

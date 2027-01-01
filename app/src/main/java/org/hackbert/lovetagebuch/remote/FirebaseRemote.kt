package org.hackbert.lovetagebuch.remote

import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseException
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/**
 * Aufbau der Datenbank und Zugriffsrechte stehen in `database.rules.json`.
 *
 * Die Warteschlange für Offline-Änderungen liegt in Room, nicht in Firebase. Deshalb hat jeder Aufruf
 * eine Zeitgrenze, und abgelaufene Schreibvorgänge werden verworfen statt später doppelt gesendet.
 */
class FirebaseRemote(
    private val auth: FirebaseAuth,
    private val database: FirebaseDatabase,
    private val timeoutMillis: Long = 20_000
) : Remote {

    private val root: DatabaseReference get() = database.reference

    override val uid get() = auth.currentUser?.uid
    override val email get() = auth.currentUser?.email?.takeIf { it.isNotBlank() }

    // --- Konto ---

    override suspend fun signInQuietly(): String =
        uid ?: call { auth.signInAnonymously() }.user!!.uid

    override suspend fun secureAccount(email: String, password: String) {
        val user = auth.currentUser ?: throw RemoteException(RemoteError.DENIED)
        call { user.linkWithCredential(EmailAuthProvider.getCredential(email, password)) }
    }

    override suspend fun signIn(email: String, password: String): String =
        call { auth.signInWithEmailAndPassword(email, password) }.user!!.uid

    override suspend fun sendPasswordReset(email: String) {
        call { auth.sendPasswordResetEmail(email) }
    }

    override suspend fun confirmPassword(password: String) {
        val user = auth.currentUser ?: throw RemoteException(RemoteError.DENIED)
        val email = email ?: return
        call { user.reauthenticate(EmailAuthProvider.getCredential(email, password)) }
    }

    override suspend fun deleteLogin() {
        auth.currentUser?.let { user -> call { user.delete() } }
    }

    // --- Kopplung ---

    override suspend fun createInvite(coupleId: String, code: String, oldCode: String?, name: String) {
        val me = requireUid()
        write(
            buildMap {
                put("couples/$coupleId/members/a/uid", me)
                put("couples/$coupleId/members/a/name", name)
                put("users/$me/coupleId", coupleId)
                if (oldCode != null) put("inviteCodes/$oldCode", null)
                put(
                    "inviteCodes/$code",
                    mapOf(
                        "coupleId" to coupleId,
                        "creator" to me,
                        "creatorName" to name,
                        "createdAt" to ServerValue.TIMESTAMP
                    )
                )
            }
        )
    }

    override suspend fun readInvite(code: String): RemoteInvite? {
        if (!code.matches(CODE)) return null
        val snapshot = call { root.child("inviteCodes/$code").get() }
        val createdAt = snapshot.long("createdAt") ?: return null
        if (createdAt + INVITE_LIFETIME <= serverTime()) return null
        return RemoteInvite(
            code = code,
            coupleId = snapshot.string("coupleId") ?: return null,
            creatorUid = snapshot.string("creator") ?: return null,
            creatorName = snapshot.string("creatorName").orEmpty()
        )
    }

    override suspend fun acceptInvite(invite: RemoteInvite, name: String) {
        val me = requireUid()
        write(
            mapOf(
                "couples/${invite.coupleId}/members/b" to mapOf("uid" to me, "name" to name, "code" to invite.code),
                "inviteCodes/${invite.code}" to null,
                "users/$me/coupleId" to invite.coupleId
            )
        )
    }

    override suspend fun withdrawInvite(coupleId: String, code: String?) {
        write(
            buildMap {
                if (code != null) put("inviteCodes/$code", null)
                put("couples/$coupleId", null)
                put("users/${requireUid()}/coupleId", null)
            }
        )
    }

    override suspend fun myCoupleId(): String? =
        call { root.child("users/${requireUid()}/coupleId").get() }.getValue(String::class.java)

    override suspend fun readCouple(coupleId: String): RemoteCouple {
        val members = call { root.child("couples/$coupleId/members").get() }
        val ended = call { root.child("couples/$coupleId/ended").get() }
        return couple(members, ended) ?: throw RemoteException(RemoteError.OTHER)
    }

    override fun observeCouple(coupleId: String): Flow<RemoteCouple> = combine(
        root.child("couples/$coupleId/members").snapshots(),
        root.child("couples/$coupleId/ended").snapshots(),
        ::couple
    ).filterNotNull()

    override suspend fun endCouple(coupleId: String) {
        write(
            mapOf("couples/$coupleId/ended" to mapOf("by" to requireUid(), "at" to ServerValue.TIMESTAMP))
        )
    }

    override suspend fun leaveCouple(coupleId: String) {
        val me = requireUid()
        val couple = readCouple(coupleId)
        write(
            mapOf(
                "couples/$coupleId/members/${couple.slotOf(me)}/left" to true,
                "users/$me/coupleId" to null
            )
        )
        // Nach dem eigenen Abschied noch einmal nachsehen: So räumt auch bei gleichzeitigem Trennen einer auf.
        if (readCouple(coupleId).partnerOf(me)?.left != false) {
            write(mapOf("couples/$coupleId" to null))
        }
    }

    // --- Inhalte ---

    override suspend fun pushEntry(coupleId: String, entry: RemoteEntry) {
        write(
            mapOf(
                "couples/$coupleId/entries/${entry.id}" to mapOf(
                    "author" to requireUid(),
                    "text" to if (entry.deleted) "" else entry.text,
                    "createdAt" to entry.createdAt,
                    "updatedAt" to ServerValue.TIMESTAMP,
                    "deleted" to entry.deleted
                )
            )
        )
    }

    override suspend fun readEntries(coupleId: String, since: Long) =
        call { entries(coupleId, since).get() }.toEntries()

    override fun observeEntries(coupleId: String, since: Long) =
        entries(coupleId, since).snapshots().map { it.toEntries() }

    override suspend fun pushThought(coupleId: String, id: String) {
        write(
            mapOf(
                "couples/$coupleId/thoughts/$id" to mapOf("author" to requireUid(), "at" to ServerValue.TIMESTAMP)
            )
        )
    }

    override suspend fun readThoughts(coupleId: String, since: Long) =
        call { thoughts(coupleId, since).get() }.toThoughts()

    override fun observeThoughts(coupleId: String, since: Long) =
        thoughts(coupleId, since).snapshots().map { it.toThoughts() }

    override suspend fun eraseMyContent(coupleId: String) {
        val me = requireUid()
        val updates = buildMap<String, Any?> {
            readEntries(coupleId, 0).filter { it.author == me }
                .forEach { put("couples/$coupleId/entries/${it.id}", null) }
            readThoughts(coupleId, 0).filter { it.author == me }
                .forEach { put("couples/$coupleId/thoughts/${it.id}", null) }
        }
        updates.entries.chunked(200).forEach { part -> write(part.associate { it.toPair() }) }
    }

    // --- Hilfen ---

    private fun entries(coupleId: String, since: Long): Query =
        root.child("couples/$coupleId/entries").orderByChild("updatedAt").startAt(since.toDouble())

    private fun thoughts(coupleId: String, since: Long): Query =
        root.child("couples/$coupleId/thoughts").orderByChild("at").startAt(since.toDouble())

    /** „.info“ gibt es nur auf dem Gerät. Ein get() dorthin lehnt der Server ab, nur Zuhören geht. */
    private suspend fun serverTime(): Long {
        val offset = root.child(".info/serverTimeOffset").snapshots().first().value as? Number
        return System.currentTimeMillis() + (offset?.toLong() ?: 0)
    }

    private fun requireUid() = uid ?: throw RemoteException(RemoteError.DENIED)

    /** Alle Pfade zusammen oder gar keiner. */
    private suspend fun write(updates: Map<String, Any?>) {
        try {
            call { root.updateChildren(updates) }
        } catch (e: RemoteException) {
            if (e.error == RemoteError.OFFLINE) database.purgeOutstandingWrites()
            throw e
        }
    }

    private suspend fun <T> call(task: () -> Task<T>): T = try {
        withTimeout(timeoutMillis) { task().await() }
    } catch (e: TimeoutCancellationException) {
        throw RemoteException(RemoteError.OFFLINE, e)
    } catch (e: FirebaseNetworkException) {
        throw RemoteException(RemoteError.OFFLINE, e)
    } catch (e: FirebaseTooManyRequestsException) {
        throw RemoteException(RemoteError.TOO_MANY_REQUESTS, e)
    } catch (e: FirebaseAuthException) {
        throw RemoteException(e.toError(), e)
    } catch (e: DatabaseException) {
        throw RemoteException(e.toError(), e)
    } catch (e: RemoteException) {
        throw e
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        // Query.get() meldet „Client is offline“ und fehlende Rechte als einfache Exception.
        throw RemoteException(e.toError(), e)
    }

    private fun FirebaseAuthException.toError() = when (this) {
        is FirebaseAuthWeakPasswordException -> RemoteError.WEAK_PASSWORD
        is FirebaseAuthUserCollisionException -> RemoteError.EMAIL_IN_USE
        is FirebaseAuthInvalidUserException -> RemoteError.WRONG_LOGIN
        is FirebaseAuthInvalidCredentialsException ->
            if (errorCode == "ERROR_INVALID_EMAIL") RemoteError.INVALID_EMAIL else RemoteError.WRONG_LOGIN
        else -> RemoteError.OTHER
    }

    private fun Exception.toError(): RemoteError {
        val text = message.orEmpty().lowercase()
        return when {
            "permission denied" in text -> RemoteError.DENIED
            "offline" in text || "network" in text || "disconnect" in text -> RemoteError.OFFLINE
            else -> RemoteError.OTHER
        }
    }

    private fun Query.snapshots(): Flow<DataSnapshot> = callbackFlow {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                trySend(snapshot)
            }

            override fun onCancelled(error: DatabaseError) {
                close(RemoteException(error.toException().toError(), error.toException()))
            }
        }
        addValueEventListener(listener)
        awaitClose { removeEventListener(listener) }
    }.conflate()

    private fun couple(members: DataSnapshot, ended: DataSnapshot): RemoteCouple? {
        val a = members.child("a").toMember() ?: return null
        return RemoteCouple(a, members.child("b").toMember(), ended.exists())
    }

    private fun DataSnapshot.toMember(): RemoteMember? = RemoteMember(
        uid = string("uid") ?: return null,
        name = string("name").orEmpty(),
        left = child("left").value == true
    )

    private fun DataSnapshot.toEntries() = children.mapNotNull { child ->
        RemoteEntry(
            id = child.key ?: return@mapNotNull null,
            author = child.string("author") ?: return@mapNotNull null,
            text = child.string("text").orEmpty(),
            createdAt = child.long("createdAt") ?: return@mapNotNull null,
            updatedAt = child.long("updatedAt") ?: return@mapNotNull null,
            deleted = child.child("deleted").value == true
        )
    }

    private fun DataSnapshot.toThoughts() = children.mapNotNull { child ->
        RemoteThought(
            id = child.key ?: return@mapNotNull null,
            author = child.string("author") ?: return@mapNotNull null,
            at = child.long("at") ?: return@mapNotNull null
        )
    }

    private fun DataSnapshot.string(key: String) = child(key).value as? String
    private fun DataSnapshot.long(key: String) = (child(key).value as? Number)?.toLong()

    companion object {
        val CODE = Regex("[a-z0-9]{32}")

        /** Gleiche Frist wie in database.rules.json. */
        const val INVITE_LIFETIME = 24 * 60 * 60 * 1000L
    }
}

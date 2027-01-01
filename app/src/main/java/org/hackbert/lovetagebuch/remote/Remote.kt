package org.hackbert.lovetagebuch.remote

import kotlinx.coroutines.flow.Flow

data class RemoteMember(val uid: String, val name: String, val left: Boolean)

/** [a] hat eingeladen, [b] hat angenommen. */
data class RemoteCouple(val a: RemoteMember, val b: RemoteMember?, val ended: Boolean) {
    fun partnerOf(uid: String): RemoteMember? = if (a.uid == uid) b else a
    fun slotOf(uid: String): String = if (a.uid == uid) "a" else "b"
}

data class RemoteInvite(val code: String, val coupleId: String, val creatorUid: String, val creatorName: String)

data class RemoteEntry(
    val id: String,
    val author: String,
    val text: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean
)

data class RemoteThought(val id: String, val author: String, val at: Long)

enum class RemoteError {
    OFFLINE,
    DENIED,
    WRONG_LOGIN,
    EMAIL_IN_USE,
    WEAK_PASSWORD,
    INVALID_EMAIL,
    TOO_MANY_REQUESTS,
    OTHER
}

class RemoteException(val error: RemoteError, cause: Throwable? = null) : Exception(error.name, cause)

/** Alles, was die App vom Server braucht. Fehler kommen immer als [RemoteException]. */
interface Remote {
    /** Kennung des angemeldeten Kontos oder null. */
    val uid: String?

    /** E-Mail, falls das Konto gesichert ist. */
    val email: String?

    /** Legt bei Bedarf ein namenloses Konto an. */
    suspend fun signInQuietly(): String

    /** Verknüpft das namenlose Konto mit E-Mail und Passwort. Die Kennung bleibt gleich. */
    suspend fun secureAccount(email: String, password: String)
    suspend fun signIn(email: String, password: String): String
    suspend fun sendPasswordReset(email: String)
    suspend fun confirmPassword(password: String)
    suspend fun deleteLogin()

    /** Legt das Paar beim ersten Mal an und tauscht danach nur den Code aus. */
    suspend fun createInvite(coupleId: String, code: String, oldCode: String?, name: String)

    /** Null, wenn es den Code nicht gibt oder er abgelaufen ist. */
    suspend fun readInvite(code: String): RemoteInvite?
    suspend fun acceptInvite(invite: RemoteInvite, name: String)
    suspend fun withdrawInvite(coupleId: String, code: String?)

    suspend fun myCoupleId(): String?
    suspend fun readCouple(coupleId: String): RemoteCouple
    fun observeCouple(coupleId: String): Flow<RemoteCouple>

    suspend fun endCouple(coupleId: String)

    /** Meldet, dass dieses Gerät alles abgeholt hat. Der Letzte räumt den Server auf. */
    suspend fun leaveCouple(coupleId: String)

    suspend fun pushEntry(coupleId: String, entry: RemoteEntry)
    suspend fun readEntries(coupleId: String, since: Long): List<RemoteEntry>
    fun observeEntries(coupleId: String, since: Long): Flow<List<RemoteEntry>>

    suspend fun pushThought(coupleId: String, id: String)
    suspend fun readThoughts(coupleId: String, since: Long): List<RemoteThought>
    fun observeThoughts(coupleId: String, since: Long): Flow<List<RemoteThought>>

    /** Löscht alles, was dieses Konto im Paar geschrieben hat. */
    suspend fun eraseMyContent(coupleId: String)
}

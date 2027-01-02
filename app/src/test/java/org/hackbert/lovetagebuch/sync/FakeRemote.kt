package org.hackbert.lovetagebuch.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.hackbert.lovetagebuch.remote.Remote
import org.hackbert.lovetagebuch.remote.RemoteCouple
import org.hackbert.lovetagebuch.remote.RemoteEntry
import org.hackbert.lovetagebuch.remote.RemoteError
import org.hackbert.lovetagebuch.remote.RemoteException
import org.hackbert.lovetagebuch.remote.RemoteInvite
import org.hackbert.lovetagebuch.remote.RemoteMember
import org.hackbert.lovetagebuch.remote.RemoteThought
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Verhält sich wie Firebase mit unseren Regeln, nur im Speicher. Die Regeln selbst prüft rules.test.js. */
class FakeServer {
    data class Couple(
        val members: RemoteCouple,
        val entries: Map<String, RemoteEntry> = emptyMap(),
        val thoughts: Map<String, RemoteThought> = emptyMap()
    )

    val couples = MutableStateFlow(mapOf<String, Couple>())
    val invites = MutableStateFlow(mapOf<String, RemoteInvite>())
    val users = MutableStateFlow(mapOf<String, String>())
    val logins = MutableStateFlow(mapOf<String, Pair<String, String>>())
    private val clock = AtomicLong(System.currentTimeMillis())
    private val ids = AtomicInteger()

    fun now() = clock.incrementAndGet()
    fun newUid() = "uid-${ids.incrementAndGet()}"
}

class FakeRemote(private val server: FakeServer) : Remote {
    val online = MutableStateFlow(true)

    /** Läuft, nachdem der Server gespeichert hat und bevor das Handy davon erfährt. */
    var beforeAnswer: suspend () -> Unit = {}

    override var uid: String? = null
        private set
    override var email: String? = null
        private set

    private fun fail(error: RemoteError): Nothing = throw RemoteException(error)
    private fun connect() {
        if (!online.value) fail(RemoteError.OFFLINE)
    }

    private fun me(): String {
        connect()
        return uid ?: fail(RemoteError.DENIED)
    }

    private fun couple(id: String): FakeServer.Couple {
        val me = me()
        val couple = server.couples.value[id] ?: fail(RemoteError.DENIED)
        if (me != couple.members.a.uid && me != couple.members.b?.uid) fail(RemoteError.DENIED)
        return couple
    }

    private fun change(id: String, block: (FakeServer.Couple) -> FakeServer.Couple) {
        couple(id)
        server.couples.update { it + (id to block(it.getValue(id))) }
    }

    override suspend fun signInQuietly(): String {
        uid?.let { return it }
        connect()
        return server.newUid().also { uid = it }
    }

    override suspend fun secureAccount(email: String, password: String) {
        val me = me()
        if (email in server.logins.value) fail(RemoteError.EMAIL_IN_USE)
        server.logins.update { it + (email to (me to password)) }
        this.email = email
    }

    override suspend fun signIn(email: String, password: String): String {
        connect()
        val (id, secret) = server.logins.value[email] ?: fail(RemoteError.WRONG_LOGIN)
        if (secret != password) fail(RemoteError.WRONG_LOGIN)
        uid = id
        this.email = email
        return id
    }

    override suspend fun sendPasswordReset(email: String) = connect()

    override suspend fun confirmPassword(password: String) {
        connect()
        if (server.logins.value[email]?.second != password) fail(RemoteError.WRONG_LOGIN)
    }

    override suspend fun deleteLogin() {
        connect()
        email?.let { old -> server.logins.update { it - old } }
        uid = null
        email = null
    }

    override suspend fun createInvite(coupleId: String, code: String, oldCode: String?, name: String) {
        val me = me()
        val old = server.couples.value[coupleId]
        if (old?.members?.b != null) fail(RemoteError.DENIED)
        server.couples.update {
            it + (coupleId to FakeServer.Couple(RemoteCouple(RemoteMember(me, name, false), null, false)))
        }
        server.users.update { it + (me to coupleId) }
        server.invites.update { it - oldCode.orEmpty() + (code to RemoteInvite(code, coupleId, me, name)) }
    }

    override suspend fun readInvite(code: String): RemoteInvite? {
        me()
        return server.invites.value[code]
    }

    override suspend fun acceptInvite(invite: RemoteInvite, name: String) {
        val me = me()
        if (invite.code !in server.invites.value) fail(RemoteError.DENIED)
        server.couples.update {
            val couple = it.getValue(invite.coupleId)
            it + (invite.coupleId to couple.copy(members = couple.members.copy(b = RemoteMember(me, name, false))))
        }
        server.invites.update { it - invite.code }
        server.users.update { it + (me to invite.coupleId) }
    }

    override suspend fun withdrawInvite(coupleId: String, code: String?) {
        if (coupleId in server.couples.value && couple(coupleId).members.b != null) fail(RemoteError.DENIED)
        server.couples.update { it - coupleId }
        server.invites.update { it - code.orEmpty() }
        server.users.update { it - me() }
    }

    override suspend fun myCoupleId(): String? = server.users.value[me()]
    override suspend fun readCouple(coupleId: String) = couple(coupleId).members

    override fun observeCouple(coupleId: String): Flow<RemoteCouple> = observe { couple(coupleId).members }

    override suspend fun endCouple(coupleId: String) =
        change(coupleId) { it.copy(members = it.members.copy(ended = true)) }

    override suspend fun leaveCouple(coupleId: String) {
        val me = me()
        change(coupleId) {
            val (a, b) = it.members
            it.copy(
                members = if (a.uid == me) it.members.copy(a = a.copy(left = true))
                else it.members.copy(b = b?.copy(left = true))
            )
        }
        server.users.update { it - me }
        if (couple(coupleId).members.partnerOf(me)?.left != false) server.couples.update { it - coupleId }
    }

    override suspend fun pushEntry(coupleId: String, entry: RemoteEntry) {
        change(coupleId) {
            if (it.members.ended) fail(RemoteError.DENIED)
            val stored =
                entry.copy(author = me(), updatedAt = server.now(), text = if (entry.deleted) "" else entry.text)
            it.copy(entries = it.entries + (entry.id to stored))
        }
        beforeAnswer()
    }

    override suspend fun readEntries(coupleId: String, since: Long) =
        couple(coupleId).entries.values.filter { it.updatedAt >= since }

    override fun observeEntries(coupleId: String, since: Long) =
        observe { couple(coupleId).entries.values.filter { it.updatedAt >= since } }

    override suspend fun pushThought(coupleId: String, id: String) = change(coupleId) {
        if (it.members.ended) fail(RemoteError.DENIED)
        it.copy(thoughts = it.thoughts + (id to RemoteThought(id, me(), server.now())))
    }

    override suspend fun readThoughts(coupleId: String, since: Long) =
        couple(coupleId).thoughts.values.filter { it.at >= since }

    override fun observeThoughts(coupleId: String, since: Long) =
        observe { couple(coupleId).thoughts.values.filter { it.at >= since } }

    override suspend fun eraseMyContent(coupleId: String) = change(coupleId) { couple ->
        couple.copy(
            entries = couple.entries.filterValues { it.author != uid },
            thoughts = couple.thoughts.filterValues { it.author != uid }
        )
    }

    private fun <T : Any> observe(read: () -> T): Flow<T> =
        combine(server.couples, online) { _, _ -> read() }.distinctUntilChanged()
}

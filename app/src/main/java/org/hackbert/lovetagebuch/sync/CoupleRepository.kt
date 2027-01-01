package org.hackbert.lovetagebuch.sync

import kotlinx.coroutines.flow.Flow
import org.hackbert.lovetagebuch.data.AppDatabase
import org.hackbert.lovetagebuch.data.Space
import org.hackbert.lovetagebuch.data.SpaceStatus
import org.hackbert.lovetagebuch.remote.Remote
import org.hackbert.lovetagebuch.remote.RemoteError
import org.hackbert.lovetagebuch.remote.RemoteException
import org.hackbert.lovetagebuch.remote.RemoteInvite
import java.security.SecureRandom
import java.util.UUID

enum class InviteProblem { UNKNOWN_OR_EXPIRED, OWN_INVITE, ALREADY_CONNECTED }

class InviteException(val problem: InviteProblem) : Exception(problem.name)

/** Einladen, annehmen, Verbindung auf einem neuen Handy wiederherstellen. */
class CoupleRepository(
    private val db: AppDatabase,
    private val remote: Remote,
    private val sync: SyncEngine,
    private val clock: () -> Long = System::currentTimeMillis
) {
    val current: Flow<Space?> = db.spaces().observeCurrent()

    suspend fun currentSpace(): Space? = db.spaces().current()

    /** Erzeugt einen Link, der 24 Stunden gilt. Ein früherer, noch offener Link wird ungültig. */
    suspend fun invite(myName: String): String {
        val uid = remote.signInQuietly()
        checkNotConnected(uid)
        val open = db.spaces().current()
        // Gehört die offene Einladung zu einem anderen Konto, lässt sie sich nicht weiterverwenden.
        val reusable = open?.takeIf { it.myUid == uid }
        if (open != null && reusable == null) db.spaces().delete(open.id)

        val code = newCode()
        val space = (reusable ?: Space(UUID.randomUUID().toString(), SpaceStatus.PENDING, uid, createdAt = clock()))
        remote.createInvite(space.id, code, space.inviteCode, myName)
        db.spaces().save(space.copy(inviteCode = code))
        return linkFor(code)
    }

    suspend fun lookUp(code: String): RemoteInvite {
        val uid = remote.signInQuietly()
        checkNotConnected(uid)
        val invite = remote.readInvite(code) ?: throw InviteException(InviteProblem.UNKNOWN_OR_EXPIRED)
        if (invite.creatorUid == uid) throw InviteException(InviteProblem.OWN_INVITE)
        return invite
    }

    suspend fun accept(invite: RemoteInvite, myName: String) {
        val uid = remote.signInQuietly()
        checkNotConnected(uid)
        // Wer selbst noch eine Einladung offen hat, zieht sie mit dem Annehmen zurück.
        db.spaces().current()?.let { open ->
            if (open.myUid == uid) remote.withdrawInvite(open.id, open.inviteCode)
            db.spaces().delete(open.id)
        }
        remote.acceptInvite(invite, myName)
        db.spaces().save(
            Space(
                id = invite.coupleId,
                status = SpaceStatus.ACTIVE,
                myUid = uid,
                partnerUid = invite.creatorUid,
                partnerName = invite.creatorName,
                createdAt = clock()
            )
        )
    }

    /** Anmelden auf einem neuen Handy: Die Einträge holt danach der Abgleich. */
    suspend fun signInAndRestore(email: String, password: String): Boolean {
        val previous = db.spaces().current()
        if (previous != null && previous.myUid == remote.uid && previous.status != SpaceStatus.PENDING) {
            throw InviteException(InviteProblem.ALREADY_CONNECTED)
        }
        val uid = remote.signIn(email, password)
        return reconnect(uid).also { sync.restart() }
    }

    /**
     * Übernimmt eine Verbindung, die der Server kennt, dieses Gerät aber nicht. Das passiert nach einem
     * Handywechsel oder wenn beim Annehmen das Netz genau vor der Bestätigung weg war.
     */
    private suspend fun reconnect(uid: String): Boolean {
        val coupleId = remote.myCoupleId() ?: return false
        val previous = db.spaces().current()
        if (previous?.id == coupleId && previous.myUid == uid) return previous.status == SpaceStatus.ACTIVE
        val couple = try {
            remote.readCouple(coupleId)
        } catch (e: RemoteException) {
            if (e.error == RemoteError.DENIED) return false else throw e
        }
        val partner = couple.partnerOf(uid)
        if (previous != null && previous.id != coupleId) db.detach(previous.id, SpaceStatus.ENDED)
        db.spaces().save(
            Space(
                id = coupleId,
                status = if (partner == null) SpaceStatus.PENDING else SpaceStatus.ACTIVE,
                myUid = uid,
                partnerUid = partner?.uid,
                partnerName = partner?.name.orEmpty(),
                createdAt = clock()
            )
        )
        return partner != null
    }

    private suspend fun checkNotConnected(uid: String) {
        // Eine beendete Verbindung wartet vielleicht noch auf die Abmeldung beim Server.
        if (db.spaces().current()?.status == SpaceStatus.ENDING) sync.syncOnce()
        val open = db.spaces().current()
        val connected = if (open == null) reconnect(uid) else open.status != SpaceStatus.PENDING
        if (connected) {
            throw InviteException(InviteProblem.ALREADY_CONNECTED)
        }
    }

    companion object {
        private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
        private const val HOST = "https://app.hackbert.org/invite?code="
        private val CODE_IN_TEXT = Regex("(?<![a-z0-9])[a-z0-9]{32}(?![a-z0-9])")

        /** 32 Zeichen aus 36 möglichen, das sind rund 165 Bit Zufall. */
        fun newCode(random: SecureRandom = SecureRandom()): String =
            String(CharArray(32) { ALPHABET[random.nextInt(ALPHABET.length)] })

        fun linkFor(code: String) = HOST + code

        /** Findet den Code im Link, in der ganzen geteilten Nachricht oder allein stehend. */
        fun findCode(text: String): String? = CODE_IN_TEXT.find(text.lowercase())?.value
    }
}

package org.hackbert.lovetagebuch.ui

import android.app.Application
import android.database.SQLException
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.remote.RemoteError
import org.hackbert.lovetagebuch.remote.RemoteException
import org.hackbert.lovetagebuch.sync.InviteException
import org.hackbert.lovetagebuch.sync.InviteProblem

/** Was nach einer Aufgabe zu zeigen ist. */
sealed interface Outcome {
    data class Message(@param:StringRes val text: Int) : Outcome
    data class ShareLink(val link: String) : Outcome
    data class Exported(val entries: Int, val photos: Int) : Outcome
    data class Imported(val entries: Int, val photos: Int) : Outcome
}

/**
 * Führt immer nur eine Aufgabe gleichzeitig aus. Sie läuft in der App weiter, auch wenn sich der
 * Bildschirm dreht oder schließt, damit zum Beispiel ein Trennen nie auf halbem Weg stehen bleibt.
 */
open class TaskViewModel(application: Application) : AndroidViewModel(application) {
    protected val app = application.app

    val busy = MutableStateFlow(false)
    private val channel = Channel<Outcome>(Channel.BUFFERED)
    val outcomes = channel.receiveAsFlow()

    protected fun run(task: suspend () -> Outcome) {
        if (busy.value) return
        busy.value = true
        app.scope.launch {
            val outcome = try {
                task()
            } catch (e: RemoteException) {
                Outcome.Message(e.messageId)
            } catch (e: InviteException) {
                Outcome.Message(e.messageId)
            } catch (_: SQLException) {
                Outcome.Message(R.string.error_storage)
            } finally {
                busy.value = false
            }
            channel.send(outcome)
        }
    }
}

val RemoteException.messageId: Int
    get() = when (error) {
        RemoteError.OFFLINE -> R.string.error_offline
        RemoteError.DENIED -> R.string.error_denied
        RemoteError.WRONG_LOGIN -> R.string.error_login
        RemoteError.EMAIL_IN_USE -> R.string.error_email_in_use
        RemoteError.WEAK_PASSWORD -> R.string.error_weak_password
        RemoteError.INVALID_EMAIL -> R.string.account_email_invalid
        RemoteError.TOO_MANY_REQUESTS -> R.string.error_too_many
        RemoteError.OTHER -> R.string.error_unknown
    }

val InviteException.messageId: Int
    get() = when (problem) {
        InviteProblem.UNKNOWN_OR_EXPIRED -> R.string.invite_expired
        InviteProblem.OWN_INVITE -> R.string.invite_own
        InviteProblem.ALREADY_CONNECTED -> R.string.invite_already_connected
    }

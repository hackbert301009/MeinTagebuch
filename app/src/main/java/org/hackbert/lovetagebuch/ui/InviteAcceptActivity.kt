package org.hackbert.lovetagebuch.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.database.SQLException
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.lifecycle.AndroidViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.data.Preferences
import org.hackbert.lovetagebuch.remote.RemoteException
import org.hackbert.lovetagebuch.remote.RemoteInvite
import org.hackbert.lovetagebuch.sync.CoupleRepository
import org.hackbert.lovetagebuch.sync.InviteException
import org.hackbert.lovetagebuch.sync.InviteProblem

class InviteViewModel(application: Application) : AndroidViewModel(application) {

    sealed interface State {
        data object Loading : State
        data class Found(val invite: RemoteInvite) : State
        data object Accepting : State
        data class Connected(val name: String) : State
        data class Failed(@param:StringRes val text: Int) : State
    }

    private val app = application.app
    private var code: String? = null
    val state = MutableStateFlow<State>(State.Loading)

    /** Derselbe Link wird nach dem Drehen nicht noch einmal geladen. */
    fun open(newCode: String?) {
        if (newCode != null && newCode == code && state.value !is State.Failed) return
        if (state.value == State.Accepting) return
        code = newCode
        state.value = State.Loading
        attempt {
            val invite = app.couples.lookUp(newCode ?: throw InviteException(InviteProblem.UNKNOWN_OR_EXPIRED))
            // Inzwischen kann ein anderer Link geöffnet worden sein.
            if (code == newCode) state.value = State.Found(invite)
        }
    }

    fun accept(invite: RemoteInvite, name: String) {
        state.value = State.Accepting
        app.preferences.myName = name
        attempt {
            app.couples.accept(invite, name)
            state.value = State.Connected(invite.creatorName)
        }
    }

    /** Läuft in der App: Ein Annehmen soll auch ankommen, wenn man den Bildschirm verlässt. */
    private fun attempt(task: suspend () -> Unit) {
        app.scope.launch {
            try {
                task()
            } catch (e: RemoteException) {
                state.value = State.Failed(e.messageId)
            } catch (e: InviteException) {
                state.value = State.Failed(e.messageId)
            } catch (_: SQLException) {
                state.value = State.Failed(R.string.error_storage)
            }
        }
    }
}

class InviteAcceptActivity : BaseActivity(R.color.background, darkStatusIcons = true) {

    private val model: InviteViewModel by viewModels()
    private var nameDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_invite_accept)
        findViewById<View>(R.id.inviteClose).setOnClickListener { goHome() }
        open(intent)
        model.state.show(::render)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        open(intent)
    }

    override fun onDestroy() {
        nameDialog?.dismiss()
        super.onDestroy()
    }

    private fun open(intent: Intent) {
        val code = intent.data?.takeIf { it.isHierarchical }?.getQueryParameter("code")
        model.open(code?.let(CoupleRepository::findCode))
    }

    private fun render(state: InviteViewModel.State) {
        val status: TextView = findViewById(R.id.inviteStatus)
        val working = state == InviteViewModel.State.Loading || state == InviteViewModel.State.Accepting
        findViewById<View>(R.id.inviteProgress).isVisible = working
        findViewById<View>(R.id.inviteClose).isVisible = state is InviteViewModel.State.Failed
        if (state !is InviteViewModel.State.Found) {
            nameDialog?.dismiss()
            nameDialog = null
        }
        when (state) {
            InviteViewModel.State.Loading -> status.setText(R.string.invite_loading)
            InviteViewModel.State.Accepting -> status.setText(R.string.invite_accepting)
            is InviteViewModel.State.Failed -> status.setText(state.text)
            is InviteViewModel.State.Found -> {
                status.text = getString(R.string.invite_from, state.invite.creatorName)
                if (nameDialog == null) askForName(state.invite)
            }

            is InviteViewModel.State.Connected -> {
                toast(getString(R.string.invite_connected, state.name))
                goHome()
            }
        }
    }

    private fun askForName(invite: RemoteInvite) {
        val view = layoutInflater.inflate(R.layout.dialog_two_names, null)
        val input: EditText = view.findViewById(R.id.myNameInput)
        input.setText(app.preferences.myName)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.invite_from, invite.creatorName))
            .setMessage(R.string.name_message)
            .setView(view)
            .setCancelable(false)
            .setPositiveButton(R.string.invite_accept_button, null)
            .setNegativeButton(R.string.invite_cancel_button) { _, _ -> goHome() }
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = input.text.toString().trim().take(Preferences.MAX_NAME)
            if (name.isEmpty()) input.error = getString(R.string.name_missing) else model.accept(invite, name)
        }
        nameDialog = dialog
    }

    private fun goHome() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    companion object {
        fun intent(context: Context, code: String) =
            Intent(context, InviteAcceptActivity::class.java).setData(CoupleRepository.linkFor(code).toUri())
    }
}

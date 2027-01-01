package org.hackbert.lovetagebuch.ui

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.data.Space
import org.hackbert.lovetagebuch.data.SpaceStatus
import org.hackbert.lovetagebuch.sync.CoupleRepository

class PartnerViewModel(application: Application) : TaskViewModel(application) {

    fun invite() = run { Outcome.ShareLink(app.couples.invite(app.preferences.myName)) }

    fun withdraw() = run {
        app.sync.disconnect()
        Outcome.Message(R.string.partner_withdrawn)
    }

    fun disconnect() = run {
        app.sync.disconnect()
        Outcome.Message(R.string.partner_disconnected)
    }

    fun secure(email: String, password: String) = run {
        app.remote.secureAccount(email, password)
        Outcome.Message(R.string.account_done)
    }

    fun signIn(email: String, password: String) = run {
        val restored = app.couples.signInAndRestore(email, password)
        Outcome.Message(if (restored) R.string.account_restored else R.string.account_no_couple)
    }

    fun resetPassword(email: String) = run {
        app.remote.sendPasswordReset(email)
        Outcome.Message(R.string.account_reset_sent)
    }
}

class PartnerActivity : BaseActivity(R.color.background, darkStatusIcons = true) {

    private val model: PartnerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_partner)
        setUpToolbar(findViewById(R.id.partnerToolbar), getString(R.string.partner_toolbar))

        findViewById<View>(R.id.inviteButtonCard).setOnClickListener {
            if (app.preferences.myName.isBlank()) askForName() else model.invite()
        }
        findViewById<View>(R.id.redeemCard).setOnClickListener { askForCode() }
        findViewById<View>(R.id.withdrawCard).setOnClickListener { model.withdraw() }

        // Ein Wechsel von „beschäftigt“ kann auch eine An- oder Abmeldung bedeuten, daher beides zusammen.
        combine(app.couples.current, model.busy, ::Pair).show { (space, busy) -> render(space, busy) }
        model.outcomes.show { outcome ->
            // War die Aufgabe sofort fertig, hat sich „beschäftigt“ nie sichtbar geändert.
            lifecycleScope.launch { render(app.couples.currentSpace(), model.busy.value) }
            when (outcome) {
                is Outcome.ShareLink -> share(outcome.link)
                is Outcome.Message -> toast(getString(outcome.text))
                else -> Unit
            }
        }
    }

    private fun render(space: Space?, busy: Boolean) {
        findViewById<View>(R.id.progress).isInvisible = !busy
        // Läuft nur noch die Abmeldung beim Server, ist die Verbindung für den Menschen schon beendet.
        val status = space?.status?.takeIf { it != SpaceStatus.ENDING }
        val needsLogin = status != null && space.myUid != app.remote.uid
        val connected = status == SpaceStatus.ACTIVE
        val waiting = status == SpaceStatus.PENDING

        findViewById<TextView>(R.id.partnerStatusText).text = when {
            connected && needsLogin -> getString(R.string.partner_status_login)
            connected -> getString(
                R.string.partner_status_connected,
                space.partnerName.ifBlank { getString(R.string.invite_default_name) }
            )
            waiting -> getString(R.string.partner_status_waiting)
            else -> getString(R.string.partner_status_none)
        }
        findViewById<TextView>(R.id.inviteTitle)
            .setText(if (waiting) R.string.partner_invite_again else R.string.partner_invite_button)

        card(R.id.inviteButtonCard, !busy, !connected)
        card(R.id.redeemCard, !busy, !connected)
        card(R.id.withdrawCard, !busy, waiting)
        val disconnect = card(R.id.disconnectButtonCard, !busy && connected, true)
        disconnect.setOnClickListener { space?.let { confirmDisconnect(it) } }
        renderAccount(hasSpace = status != null && !needsLogin, busy)
    }

    private fun renderAccount(hasSpace: Boolean, busy: Boolean) {
        val title: TextView = findViewById(R.id.accountTitle)
        val info: TextView = findViewById(R.id.accountInfo)
        val email = app.remote.email
        val card = card(R.id.accountCard, !busy, true)
        when {
            email != null -> {
                title.setText(R.string.account_secure)
                info.text = getString(R.string.account_secured, email)
                card.setOnClickListener(null)
                card.isClickable = false
            }

            hasSpace -> {
                title.setText(R.string.account_secure)
                info.setText(R.string.account_secure_info)
                card.setOnClickListener { askForAccount(signIn = false) }
            }

            else -> {
                title.setText(R.string.account_sign_in)
                info.setText(R.string.account_sign_in_info)
                card.setOnClickListener { askForAccount(signIn = true) }
            }
        }
    }

    private fun card(id: Int, enabled: Boolean, visible: Boolean): View = findViewById<View>(id).apply {
        isVisible = visible
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.5f
    }

    private fun askForName() {
        val view = layoutInflater.inflate(R.layout.dialog_two_names, null)
        val input: EditText = view.findViewById(R.id.myNameInput)
        form(
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.name_title)
                .setMessage(R.string.name_message)
                .setView(view),
            R.string.action_continue
        ) {
            val name = input.text.toString().trim()
            if (name.isEmpty()) input.error = getString(R.string.name_missing)
            else {
                app.preferences.myName = name
                model.invite()
            }
            name.isNotEmpty()
        }
    }

    private fun askForCode() {
        val view = layoutInflater.inflate(R.layout.dialog_invite_code, null)
        val input: EditText = view.findViewById(R.id.codeInput)
        form(
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.partner_redeem)
                .setMessage(R.string.partner_redeem_info)
                .setView(view),
            R.string.action_continue
        ) {
            val code = CoupleRepository.findCode(input.text.toString())
            if (code == null) input.error = getString(R.string.partner_redeem_invalid)
            else startActivity(InviteAcceptActivity.intent(this, code))
            code != null
        }
    }

    private fun askForAccount(signIn: Boolean) {
        val view = layoutInflater.inflate(R.layout.dialog_account, null)
        val emailInput: EditText = view.findViewById(R.id.emailInput)
        val passwordInput: EditText = view.findViewById(R.id.passwordInput)
        fun email(): String? = emailInput.text.toString().trim()
            .takeIf { Patterns.EMAIL_ADDRESS.matcher(it).matches() }
            .also { if (it == null) emailInput.error = getString(R.string.account_email_invalid) }

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(if (signIn) R.string.account_sign_in else R.string.account_secure)
            .setMessage(if (signIn) R.string.account_sign_in_info else R.string.account_secure_info)
            .setView(view)
        if (signIn) {
            builder.setNeutralButton(R.string.account_forgot, null)
        }
        val dialog = form(builder, if (signIn) R.string.account_sign_in_button else R.string.account_secure_button) {
            val email = email()
            val password = passwordInput.text.toString()
            val longEnough = password.length >= MIN_PASSWORD
            if (!longEnough) passwordInput.error = getString(R.string.account_password_short)
            if (email == null || !longEnough) return@form false
            if (signIn) model.signIn(email, password) else model.secure(email, password)
            true
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val email = email() ?: return@setOnClickListener
            dialog.dismiss()
            model.resetPassword(email)
        }
    }

    /** Ein Formular, das bei einer falschen Eingabe offen bleibt, statt den Text zu verwerfen. */
    private fun form(builder: MaterialAlertDialogBuilder, action: Int, submit: () -> Boolean): AlertDialog {
        val dialog = builder
            .setCancelable(false)
            .setPositiveButton(action, null)
            .setNegativeButton(R.string.invite_cancel_button, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (submit()) dialog.dismiss() }
        return dialog
    }

    private fun share(link: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, getString(R.string.partner_invite_text, link))
        app.lock.excuse()
        startActivity(Intent.createChooser(send, getString(R.string.partner_invite_share_title)))
    }

    private fun confirmDisconnect(space: Space) {
        val view = layoutInflater.inflate(R.layout.dialog_disconnect_partner, null)
        val name = space.partnerName.ifBlank { getString(R.string.invite_default_name) }
        view.findViewById<TextView>(R.id.disconnectMessage).text = getString(R.string.disconnect_message, name)
        val dialog = MaterialAlertDialogBuilder(this).setView(view).show()
        view.findViewById<Button>(R.id.cancelDisconnectButton).setOnClickListener { dialog.dismiss() }
        view.findViewById<Button>(R.id.confirmDisconnectButton).setOnClickListener {
            dialog.dismiss()
            model.disconnect()
        }
    }

    private companion object {
        const val MIN_PASSWORD = 8
    }
}

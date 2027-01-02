package org.hackbert.lovetagebuch.ui

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.View
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.RatingBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.launch
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.app
import org.hackbert.lovetagebuch.backup.BackupWorker
import org.hackbert.lovetagebuch.daily.DayWorker
import org.hackbert.lovetagebuch.daily.ThoughtWidget
import org.hackbert.lovetagebuch.data.InvalidBackupException
import org.hackbert.lovetagebuch.data.SpaceStatus
import java.io.IOException
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

class SettingsViewModel(application: Application) : TaskViewModel(application) {

    fun export(target: Uri) = run {
        try {
            val summary = app.backup.export { app.contentResolver.openOutputStream(target, "wt") }
            Outcome.Exported(summary.entries, summary.photos)
        } catch (_: IOException) {
            discard(target)
            Outcome.Message(R.string.backup_failed)
        } catch (_: SecurityException) {
            Outcome.Message(R.string.backup_failed)
        }
    }

    fun turnOnAutoBackup(folder: Uri) = run {
        try {
            app.autoBackup.turnOn(folder)
            BackupWorker.schedule(app, on = true)
            autoBackupNow()
        } catch (_: SecurityException) {
            Outcome.Message(R.string.auto_backup_failed)
        }
    }

    fun runAutoBackup() = run { autoBackupNow() }

    private suspend fun autoBackupNow() =
        app.autoBackup.run()?.let { Outcome.Exported(it.entries, it.photos) } ?: Outcome.Message(R.string.auto_backup_failed)

    fun import(source: Uri) = run {
        try {
            // Sonst sähen geteilte Einträge, die noch gar nicht geladen sind, wie gelöschte aus.
            if (app.couples.currentSpace()?.status == SpaceStatus.ACTIVE) app.sync.syncOnce()
            val summary = app.backup.import(app.cacheDir) { app.contentResolver.openInputStream(source) }
            if (summary.days > 0) DayWorker.schedule(app)
            if (summary.isEmpty) Outcome.Message(R.string.backup_nothing)
            else if (summary.entries + summary.photos == 0) Outcome.Message(R.string.backup_days_only)
            else Outcome.Imported(summary.entries, summary.photos)
        } catch (_: InvalidBackupException) {
            Outcome.Message(R.string.backup_invalid)
        } catch (_: IOException) {
            Outcome.Message(R.string.backup_failed)
        } catch (_: SecurityException) {
            Outcome.Message(R.string.backup_failed)
        }
    }

    fun deleteAccount(password: String?) = run {
        app.sync.deleteAccount(password)
        Outcome.Message(R.string.account_deleted)
    }

    /** Eine halbe Sicherung sähe aus wie eine ganze. */
    private fun discard(target: Uri) {
        runCatching { DocumentsContract.deleteDocument(app.contentResolver, target) }
    }
}

class SettingsActivity : BaseActivity() {

    private val model: SettingsViewModel by viewModels()
    private val exportTo = registerForActivityResult(CreateDocument("application/zip")) { uri ->
        if (uri != null) model.export(uri)
    }
    private val importFrom = registerForActivityResult(OpenDocument()) { uri ->
        if (uri != null) model.import(uri)
    }

    private val backupFolder = registerForActivityResult(OpenDocumentTree()) { uri ->
        if (uri != null) model.turnOnAutoBackup(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        setUpToolbar(findViewById(R.id.settingsToolbar), getString(R.string.settings_title))
        setUpLanguage()
        setUpLock()
        setUpWidget()
        findViewById<View>(R.id.autoBackupCard).setOnClickListener {
            if (app.autoBackup.isOn) showAutoBackupActions() else explainAutoBackup()
        }

        findViewById<View>(R.id.ratingCard).setOnClickListener { showRatingDialog() }
        findViewById<View>(R.id.exportCard).setOnClickListener {
            app.lock.excuse()
            exportTo.launch("love-tagebuch-${LocalDate.now()}.zip")
        }
        findViewById<View>(R.id.importCard).setOnClickListener {
            app.lock.excuse()
            // Manche Dateimanager melden ZIP-Dateien nur als allgemeine Binärdatei.
            importFrom.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        }
        val deleteCard: View = findViewById(R.id.deleteAccountCard)
        deleteCard.setOnClickListener { confirmDeleteAccount() }

        model.busy.show { busy ->
            findViewById<View>(R.id.progress).isInvisible = !busy
            listOf(R.id.exportCard, R.id.autoBackupCard, R.id.importCard, R.id.deleteAccountCard).forEach {
                findViewById<View>(it).isEnabled = !busy
            }
            deleteCard.isVisible = app.remote.uid != null
            showAutoBackupState()
        }
        model.outcomes.show { outcome ->
            deleteCard.isVisible = app.remote.uid != null
            showAutoBackupState()
            showOutcome(outcome)
        }
    }

    private fun showAutoBackupState() {
        findViewById<TextView>(R.id.autoBackupInfo).text = when {
            !app.autoBackup.isOn -> getString(R.string.auto_backup_off)
            app.preferences.autoBackupFailed -> getString(R.string.auto_backup_problem)
            app.preferences.autoBackupLast == 0L -> getString(R.string.auto_backup_on)
            else -> getString(
                R.string.auto_backup_last,
                DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(app.preferences.autoBackupLast))
            )
        }
    }

    private fun explainAutoBackup() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.auto_backup_title)
            .setMessage(getString(R.string.auto_backup_explain, getString(R.string.backup_warning)))
            .setPositiveButton(R.string.auto_backup_choose) { _, _ -> chooseBackupFolder() }
            .setNegativeButton(R.string.invite_cancel_button, null)
            .show()
    }

    private fun chooseBackupFolder() {
        app.lock.excuse()
        try {
            backupFolder.launch(null)
        } catch (_: ActivityNotFoundException) {
            toast(getString(R.string.error_no_app))
        }
    }

    private fun showAutoBackupActions() {
        val actions = arrayOf(
            getString(R.string.auto_backup_now), getString(R.string.auto_backup_change), getString(R.string.auto_backup_stop)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.auto_backup_title)
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> model.runAutoBackup()
                    1 -> chooseBackupFolder()
                    else -> {
                        app.autoBackup.turnOff()
                        BackupWorker.schedule(app, on = false)
                        showAutoBackupState()
                    }
                }
            }
            .show()
    }

    private fun setUpWidget() {
        val manager = AppWidgetManager.getInstance(this)
        val card: View = findViewById(R.id.widgetCard)
        card.isVisible = manager?.isRequestPinAppWidgetSupported == true
        card.setOnClickListener { manager.requestPinAppWidget(ComponentName(this, ThoughtWidget::class.java), null, null) }
        // Nach einem Sprachwechsel baut Android diesen Bildschirm neu auf. Das Widget soll mitziehen.
        app.scope.launch { ThoughtWidget.refresh(app) }
    }

    private fun setUpLock() {
        val switch: MaterialSwitch = findViewById(R.id.lockSwitch)
        switch.isChecked = app.lock.enabled
        findViewById<View>(R.id.lockCard).setOnClickListener {
            if (!app.unlocker.isAvailable(this)) {
                MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.lock_unavailable)
                    .setPositiveButton(R.string.action_ok, null)
                    .show()
                return@setOnClickListener
            }
            app.lock.excuse()
            // Auch beim Ausschalten: Ein kurz geliehenes Handy soll die Sperre nicht verlieren.
            app.unlocker.ask(this) { success ->
                app.lock.endExcuse()
                if (success) {
                    app.lock.enabled = !app.lock.enabled
                    switch.isChecked = app.lock.enabled
                    hideFromRecents()
                }
            }
        }
    }

    private fun setUpLanguage() {
        val group: RadioGroup = findViewById(R.id.languageRadioGroup)
        // Sonst stellt Android nach einem Sprachwechsel in den Systemeinstellungen die alte Auswahl wieder her.
        group.children.forEach { it.isSaveEnabled = false }
        val english = resources.configuration.locales[0].language == "en"
        group.check(if (english) R.id.radioEnglish else R.id.radioGerman)
        group.setOnCheckedChangeListener { _, checked ->
            val language = if (checked == R.id.radioEnglish) "en" else "de"
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language))
        }
    }

    private fun showOutcome(outcome: Outcome) {
        val text = when (outcome) {
            is Outcome.Message -> getString(outcome.text)
            is Outcome.Exported -> resources.getQuantityString(
                R.plurals.backup_exported,
                outcome.entries,
                outcome.entries,
                photos(outcome.photos),
                getString(R.string.backup_warning)
            )
            is Outcome.Imported -> resources.getQuantityString(
                R.plurals.backup_imported, outcome.entries, outcome.entries, photos(outcome.photos)
            )
            is Outcome.ShareLink -> return
        }
        MaterialAlertDialogBuilder(this).setMessage(text).setPositiveButton(R.string.action_ok, null).show()
    }

    private fun photos(count: Int) = resources.getQuantityString(R.plurals.photo_count, count, count)

    private fun confirmDeleteAccount() {
        val view = layoutInflater.inflate(R.layout.dialog_account, null)
        val password: EditText = view.findViewById(R.id.passwordInput)
        view.findViewById<View>(R.id.emailInput).isVisible = false
        password.setHint(R.string.account_delete_password)
        val secured = app.remote.email != null
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.account_delete_question)
            .setMessage(R.string.account_delete_message)
            .apply { if (secured) setView(view) }
            .setPositiveButton(R.string.action_delete, null)
            .setNegativeButton(R.string.invite_cancel_button, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (secured && password.text.isEmpty()) {
                password.error = getString(R.string.account_delete_password)
            } else {
                dialog.dismiss()
                model.deleteAccount(password.text.toString().takeIf { secured })
            }
        }
    }

    private fun showRatingDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_rating, null)
        val bar: RatingBar = view.findViewById(R.id.ratingBar)
        val text: TextView = view.findViewById(R.id.ratingText)
        bar.rating = app.preferences.rating
        text.setText(ratingText(bar.rating))
        bar.setOnRatingBarChangeListener { _, rating, _ -> text.setText(ratingText(rating)) }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.rating_dialog_title)
            .setView(view)
            .setPositiveButton(R.string.rating_save) { _, _ ->
                if (bar.rating > 0) {
                    app.preferences.rating = bar.rating
                    toast(getString(R.string.rating_thanks))
                }
            }
            .setNegativeButton(R.string.invite_cancel_button, null)
            .show()
    }

    private fun ratingText(rating: Float) = when {
        rating == 0f -> R.string.rating_none
        rating <= 2f -> R.string.rating_bad
        rating <= 3f -> R.string.rating_okay
        rating <= 4f -> R.string.rating_good
        else -> R.string.rating_excellent
    }
}

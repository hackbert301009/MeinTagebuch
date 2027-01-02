package org.hackbert.lovetagebuch.data

import android.content.Context
import androidx.core.content.edit
import java.util.UUID

/** Kleine Einstellungen und angefangene Texte. */
class Preferences(context: Context) {
    private val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    /** Gilt nur für dieses Handy und wird nicht mitgesichert. */
    private val devicePrefs = context.getSharedPreferences("device_prefs", Context.MODE_PRIVATE)

    var myName: String
        get() = prefs.getString("my_name", "").orEmpty()
        set(value) = prefs.edit { putString("my_name", value.trim().take(MAX_NAME)) }

    var aboutMe: String
        get() = prefs.getString("about_me", "").orEmpty()
        set(value) = prefs.edit { putString("about_me", value) }

    var rating: Float
        get() = prefs.getFloat("user_rating", 0f)
        set(value) = prefs.edit { putFloat("user_rating", value) }

    /** Android fragt höchstens zweimal. Wir fragen einmal, sobald jemand verbunden ist. */
    var askedForNotifications: Boolean
        get() = devicePrefs.getBoolean("asked_for_notifications", false)
        set(value) = devicePrefs.edit { putBoolean("asked_for_notifications", value) }

    /** Tag der letzten Erinnerung an besondere Tage, damit keine doppelt kommt. */
    var lastReminderDay: Long
        get() = devicePrefs.getLong("last_reminder_day", Long.MIN_VALUE)
        set(value) = devicePrefs.edit { putLong("last_reminder_day", value) }

    // Die Erlaubnis für den Ordner gilt nur auf diesem Handy, deshalb wandert hiervon nichts mit um.
    var autoBackupFolder: String?
        get() = devicePrefs.getString("auto_backup_folder", null)
        set(value) = devicePrefs.edit { putString("auto_backup_folder", value) }

    var autoBackupLast: Long
        get() = devicePrefs.getLong("auto_backup_last", 0)
        set(value) = devicePrefs.edit { putLong("auto_backup_last", value) }

    var autoBackupFailed: Boolean
        get() = devicePrefs.getBoolean("auto_backup_failed", false)
        set(value) = devicePrefs.edit { putBoolean("auto_backup_failed", value) }

    /** Name der Datei, die gerade geschrieben wird. Sofort auf der Platte, falls die App stirbt. */
    var autoBackupPartial: String?
        get() = devicePrefs.getString("auto_backup_partial", null)
        set(value) = devicePrefs.edit(commit = true) { putString("auto_backup_partial", value) }

    /** Unterscheidet zwei Handys, die in denselben Ordner sichern. */
    val deviceTag: String
        get() = devicePrefs.getString("device_tag", null)
            ?: UUID.randomUUID().toString().take(6).also { devicePrefs.edit { putString("device_tag", it) } }

    /** Wird mitgesichert: Ein geschütztes Tagebuch soll es auch auf dem nächsten Handy bleiben. */
    var appLock: Boolean
        get() = prefs.getBoolean("app_lock", false)
        set(value) = prefs.edit { putBoolean("app_lock", value) }

    fun draft(key: String): String? = prefs.getString("draft_$key", null)

    /** Ob der Entwurf geteilt werden sollte. Im Zweifel nicht: Privates darf nie aus Versehen hinaus. */
    fun isDraftShared(key: String): Boolean = prefs.getBoolean("draft_shared_$key", false)

    fun saveDraft(key: String, text: String, shared: Boolean = false) {
        if (text.isBlank()) return clearDraft(key)
        prefs.edit {
            putString("draft_$key", text)
            putBoolean("draft_shared_$key", shared)
        }
    }

    fun clearDraft(key: String) = prefs.edit {
        remove("draft_$key")
        remove("draft_shared_$key")
    }

    companion object {
        const val MAX_NAME = 40
    }
}

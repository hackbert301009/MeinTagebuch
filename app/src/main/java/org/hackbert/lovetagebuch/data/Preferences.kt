package org.hackbert.lovetagebuch.data

import android.content.Context
import androidx.core.content.edit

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

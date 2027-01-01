package org.hackbert.lovetagebuch.data

import android.content.Context
import androidx.core.content.edit

/** Kleine Einstellungen und angefangene Texte. */
class Preferences(context: Context) {
    private val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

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
        get() = prefs.getBoolean("asked_for_notifications", false)
        set(value) = prefs.edit { putBoolean("asked_for_notifications", value) }

    fun draft(key: String): String? = prefs.getString("draft_$key", null)

    fun saveDraft(key: String, text: String) = prefs.edit {
        if (text.isBlank()) remove("draft_$key") else putString("draft_$key", text)
    }

    fun clearDraft(key: String) = prefs.edit { remove("draft_$key") }

    companion object {
        const val MAX_NAME = 40
    }
}

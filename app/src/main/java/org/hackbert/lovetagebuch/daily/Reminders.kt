package org.hackbert.lovetagebuch.daily

import android.content.Context
import org.hackbert.lovetagebuch.data.Preferences
import org.hackbert.lovetagebuch.data.SpecialDayRepository
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Erinnert am Vortag und am Tag selbst, ab neun Uhr und höchstens einmal täglich. */
class Reminders(
    private val context: Context,
    private val days: SpecialDayRepository,
    private val preferences: Preferences,
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** Darf beliebig oft laufen. So geht nichts verloren, wenn Android die geplante Arbeit verschiebt. */
    suspend fun check() {
        val now = now(clock)
        val today = now.toLocalDate()
        if (now.toLocalTime() < TIME || preferences.lastReminderDay == today.toEpochDay()) return
        val due = days.dueReminders(today)
        preferences.lastReminderDay = today.toEpochDay()
        val notifier = Notifier(context)
        due.forEach(notifier::specialDay)
    }

    companion object {
        val TIME: LocalTime = LocalTime.of(9, 0)

        fun now(clock: () -> Long): ZonedDateTime = Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault())
    }
}

package org.hackbert.lovetagebuch.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Ein besonderer Tag, betrachtet von [today] aus. */
data class SpecialDayItem(val day: SpecialDay, val today: LocalDate) {
    val date: LocalDate = LocalDate.ofEpochDay(day.epochDay)

    /** Negativ, solange der Tag noch kommt. */
    val daysSince: Long = ChronoUnit.DAYS.between(date, today)

    /** Nächster Termin, heute eingeschlossen. Ein 29. Februar liegt in kurzen Jahren auf dem 28. */
    val next: LocalDate? = when {
        !date.isBefore(today) -> date
        day.yearly -> date.plusYears((today.year - date.year).toLong()).let {
            if (it.isBefore(today)) date.plusYears((today.year - date.year + 1).toLong()) else it
        }
        else -> null
    }

    val daysUntil: Long? = next?.let { ChronoUnit.DAYS.between(today, it) }

    /** Der wievielte Jahrestag oder Geburtstag als Nächstes kommt. Null beim allerersten Mal. */
    val years: Int = if (next == null) 0 else next.year - date.year
}

class SpecialDayRepository(
    private val db: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** Was als Nächstes kommt, steht oben. Vorbei ist vorbei und steht unten. */
    val days: Flow<List<SpecialDayItem>> = combine(db.specialDays().observeAll(), currentDay(clock), ::arrange)

    suspend fun get(id: String): SpecialDay? = db.specialDays().get(id)

    suspend fun save(day: SpecialDay) = db.specialDays().save(day.copy(title = day.title.trim().take(MAX_TITLE)))

    suspend fun delete(id: String) = db.specialDays().delete(id)

    suspend fun wantsReminders(): Boolean = db.specialDays().all().any { it.remind }

    /** Woran heute zu erinnern ist: am Vortag und am Tag selbst. */
    suspend fun dueReminders(today: LocalDate): List<SpecialDayItem> =
        arrange(db.specialDays().all().filter { it.remind }, today).filter { it.daysUntil == 0L || it.daysUntil == 1L }

    companion object {
        const val MAX_TITLE = 60

        private fun arrange(days: List<SpecialDay>, today: LocalDate) = days.map { SpecialDayItem(it, today) }
            .sortedWith(compareBy<SpecialDayItem, Long?>(nullsLast()) { it.daysUntil }.thenBy { it.daysSince }.thenBy { it.day.id })
    }
}

package org.hackbert.lovetagebuch.data

import java.time.LocalDate

/** Ein Eintrag, der heute Jahrestag hat. Genau eines von [years] und [months] ist größer als null. */
data class Memory(val item: DiaryItem, val day: LocalDate, val years: Int = 0, val months: Int = 0) {

    companion object {
        /** Im ersten Jahr gäbe es sonst nie etwas zu erinnern. */
        private val MONTHS = listOf(6, 3, 1)

        /** Am weitesten zurück gewinnt. Ein 29. Februar hat in kurzen Jahren am 28. Jahrestag. */
        fun find(items: List<DiaryItem>, today: LocalDate): Memory? {
            val byDay = items.groupBy { it.entry.createdAt.toLocalDate() }
            fun first(day: LocalDate) = byDay[day]?.minWith(compareBy({ it.entry.createdAt }, { it.entry.id }))
            return byDay.keys.filter { it.year < today.year }.sorted().firstNotNullOfOrNull { day ->
                val years = today.year - day.year
                if (day.plusYears(years.toLong()) == today) first(day)?.let { Memory(it, day, years = years) } else null
            } ?: MONTHS.firstNotNullOfOrNull { months ->
                byDay.keys.filter { it.plusMonths(months.toLong()) == today }.minOrNull()
                    ?.let { day -> first(day)?.let { Memory(it, day, months = months) } }
            }
        }
    }
}

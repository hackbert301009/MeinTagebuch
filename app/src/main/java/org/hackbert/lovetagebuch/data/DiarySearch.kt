package org.hackbert.lovetagebuch.data

import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

/** Suche auf dem Gerät. SQLite kennt bei Umlauten keine Groß- und Kleinschreibung, deshalb hier. */
object DiarySearch {
    private val MARKS = Regex("\\p{Mn}+")
    private val SPACES = Regex("\\s+")

    /** Alle Wörter müssen vorkommen, egal in welcher Reihenfolge. Ohne [query] und [day] bleibt alles. */
    fun filter(items: List<DiaryItem>, query: String, day: LocalDate?): List<DiaryItem> {
        val words = fold(query).split(SPACES).filter { it.isNotEmpty() }
        if (words.isEmpty() && day == null) return items
        val from = day?.startMillis() ?: Long.MIN_VALUE
        val to = day?.plusDays(1)?.startMillis() ?: Long.MAX_VALUE
        return items.filter { item ->
            item.entry.createdAt in from until to &&
                (words.isEmpty() || fold(item.searchText()).let { text -> words.all { it in text } })
        }
    }

    private fun DiaryItem.searchText() =
        if (photos.isEmpty()) entry.text else photos.joinToString(" ", entry.text + " ") { it.description }

    /** „Grüße“, „GRÜSSE“ und „grusse“ werden gleich. */
    private fun fold(text: String): String =
        MARKS.replace(Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD), "").replace("ß", "ss")
}

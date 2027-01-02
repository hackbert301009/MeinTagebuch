package org.hackbert.lovetagebuch.ui

import android.content.Context
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.data.SpecialDay
import org.hackbert.lovetagebuch.data.SpecialDayItem
import org.hackbert.lovetagebuch.data.SpecialKind
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

val SpecialKind.emoji
    get() = when (this) {
        SpecialKind.TOGETHER -> "💑"
        SpecialKind.BIRTHDAY -> "🎂"
        SpecialKind.OTHER -> "📅"
    }

val SpecialKind.label
    get() = when (this) {
        SpecialKind.TOGETHER -> R.string.day_kind_together
        SpecialKind.BIRTHDAY -> R.string.day_kind_birthday
        SpecialKind.OTHER -> R.string.day_kind_other
    }

fun SpecialDay.displayTitle(context: Context) = title.ifBlank { context.getString(kind.label) }

/** Anlass für „Morgen: …“. Ohne eigenen Namen ist es der 3. Jahrestag und nicht einfach „Zusammen“. */
fun SpecialDayItem.occasion(context: Context): String =
    if (day.kind == SpecialKind.TOGETHER && day.title.isBlank() && years > 0) context.getString(R.string.day_anniversary, years)
    else day.displayTitle(context)

private fun Context.days(plural: Int, days: Long) = resources.getQuantityString(plural, days.toInt(), days.toInt())

/** „Seit 412 Tagen zusammen“, „Noch 12 Tage“, „Vor 3 Tagen“ */
fun SpecialDayItem.headline(context: Context): String = when {
    daysUntil == 0L && (daysSince == 0L || day.kind != SpecialKind.TOGETHER) -> context.getString(R.string.day_today_party)
    day.kind == SpecialKind.TOGETHER && daysSince > 0 -> context.days(R.plurals.days_together, daysSince)
    else -> countdown(context) ?: context.days(R.plurals.days_ago, daysSince)
}

fun SpecialDayItem.countdown(context: Context): String? = when (val days = daysUntil) {
    null -> null
    0L -> context.getString(R.string.day_today)
    1L -> context.getString(R.string.day_tomorrow)
    else -> context.days(R.plurals.days_left, days)
}

/** Datum und, wenn es einen gibt, der nächste Jahrestag: „14. März 2024 · Noch 12 Tage bis zum 3. Jahrestag“ */
fun SpecialDayItem.details(context: Context): String {
    val text = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(context.resources.configuration.locales[0]))
    val anniversary = when {
        years == 0 -> null
        day.kind == SpecialKind.BIRTHDAY -> context.getString(R.string.day_birthday_age, years)
        day.kind == SpecialKind.TOGETHER -> countdown(context) + ": " + context.getString(R.string.day_anniversary, years)
        else -> context.getString(R.string.day_anniversary, years)
    }
    return listOfNotNull(text, anniversary).joinToString(" · ")
}

/** Eine Zeile für die Startseite, null ohne besondere Tage. */
fun summary(context: Context, days: List<SpecialDayItem>): String? {
    val together = days.firstOrNull { it.day.kind == SpecialKind.TOGETHER && it.daysSince > 0 }
    val next = days.firstOrNull { it.daysUntil != null && (together == null || it.daysUntil <= SOON) }
    return listOfNotNull(
        together?.headline(context),
        next?.let { "${it.countdown(context)}: ${it.occasion(context)}" }
    ).joinToString(" · ").ifEmpty { null }
}

private const val SOON = 30L

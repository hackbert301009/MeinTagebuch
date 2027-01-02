package org.hackbert.lovetagebuch.ui

import android.os.Parcel
import android.os.Parcelable
import com.google.android.material.datepicker.CalendarConstraints.DateValidator
import java.time.LocalDate
import java.time.ZoneOffset

/** Im Kalender lassen sich nur Tage mit Einträgen antippen. Er rechnet in UTC, nicht in Ortszeit. */
class EntryDays(private val days: LongArray) : DateValidator {

    private val lookup = days.toHashSet()

    override fun isValid(date: Long) = Math.floorDiv(date, DAY) in lookup

    override fun describeContents() = 0
    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeLongArray(days)
    override fun equals(other: Any?) = other is EntryDays && days.contentEquals(other.days)
    override fun hashCode() = days.contentHashCode()

    companion object {
        private const val DAY = 86_400_000L

        fun toPicker(day: LocalDate): Long = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        fun fromPicker(millis: Long): LocalDate = LocalDate.ofEpochDay(Math.floorDiv(millis, DAY))

        @JvmField
        val CREATOR = object : Parcelable.Creator<EntryDays> {
            override fun createFromParcel(source: Parcel) = EntryDays(source.createLongArray() ?: LongArray(0))
            override fun newArray(size: Int) = arrayOfNulls<EntryDays>(size)
        }
    }
}

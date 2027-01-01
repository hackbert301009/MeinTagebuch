package org.hackbert.lovetagebuch.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

fun Long.toLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()

fun LocalDate.startMillis(): Long = atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Der heutige Tag. Springt um Mitternacht von selbst weiter. */
fun currentDay(clock: () -> Long): Flow<LocalDate> = flow {
    while (true) {
        val day = clock().toLocalDate()
        emit(day)
        // Höchstens eine Minute am Stück warten, damit Uhr- und Zeitzonenwechsel auffallen.
        delay((day.plusDays(1).startMillis() - clock()).coerceIn(1, 60_000))
    }
}.distinctUntilChanged()

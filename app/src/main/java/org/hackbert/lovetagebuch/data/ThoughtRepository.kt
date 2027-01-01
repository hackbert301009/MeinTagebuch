package org.hackbert.lovetagebuch.data

import androidx.room.withTransaction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** „Ich denke an dich“: zählen und, wenn jemand verbunden ist, zum Senden vormerken. */
class ThoughtRepository(
    private val db: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis
) {
    data class Today(val mine: Int, val fromPartner: Int)

    val total: Flow<Int> = db.thoughts().observeTotal()
    val days: Flow<List<DayCount>> = db.thoughts().observeDays()

    /** Springt um Mitternacht von selbst auf null. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val today: Flow<Today> = flow {
        while (true) {
            val day = today()
            emit(day)
            val wait = day.plusDays(1).startMillis() - clock()
            // Höchstens eine Minute am Stück warten, damit Uhr- und Zeitzonenwechsel auffallen.
            delay(wait.coerceIn(1, 60_000))
        }
    }.distinctUntilChanged().flatMapLatest { day ->
        val from = day.startMillis()
        val to = day.plusDays(1).startMillis()
        combine(
            db.thoughts().observeCount(true, from, to),
            db.thoughts().observeCount(false, from, to),
            ::Today
        )
    }

    suspend fun think() = db.withTransaction {
        val space = db.spaces().current()?.takeIf { it.status == SpaceStatus.ACTIVE }
        db.thoughts().insert(
            Thought(
                spaceId = space?.id ?: PRIVATE_SPACE,
                createdAt = clock(),
                syncState = if (space == null) SyncState.LOCAL else SyncState.PENDING
            )
        )
    }

    private fun today(): LocalDate = Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun LocalDate.startMillis() = atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

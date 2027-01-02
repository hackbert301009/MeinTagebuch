package org.hackbert.lovetagebuch.data

import androidx.room.withTransaction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest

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
    val today: Flow<Today> = currentDay(clock).flatMapLatest { day ->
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
}

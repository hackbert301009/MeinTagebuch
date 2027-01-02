package org.hackbert.lovetagebuch.data

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn

/** Einträge anlegen, ändern und löschen. Gespeichert wird immer zuerst auf dem Gerät. */
class DiaryRepository(
    private val db: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val diary = db.diary()

    val items: Flow<List<DiaryItem>> = diary.observeAll()

    /** „An diesem Tag“: eine Erinnerung für heute, falls es eine gibt. */
    val memory: Flow<Memory?> = combine(items, currentDay(clock), Memory::find).flowOn(Dispatchers.Default)

    suspend fun get(id: String): DiaryEntry? = diary.get(id)?.takeUnless { it.deleted }

    /** @param draftOf Entwurf, dessen Fotos der Eintrag übernimmt: [Photo.draftOwner] */
    suspend fun create(text: String, shared: Boolean, draftOf: String? = null): DiaryEntry = db.withTransaction {
        val now = clock()
        val space = if (shared) activeSpaceId() else null
        DiaryEntry(
            spaceId = space ?: PRIVATE_SPACE,
            text = text.clean(),
            createdAt = now,
            syncState = if (space == null) SyncState.LOCAL else SyncState.PENDING
        ).also {
            diary.save(it)
            if (draftOf != null) db.photos().move(draftOf, it.id)
        }
    }

    /**
     * Ein privater Eintrag kann geteilt werden. Umgekehrt nicht: Der Partner hat ihn dann schon gelesen.
     * @return false, wenn es den eigenen Eintrag nicht mehr gibt
     */
    suspend fun update(
        id: String,
        text: String,
        share: Boolean = false,
        removedPhotos: Collection<String> = emptyList()
    ): Boolean = db.withTransaction {
        val old = diary.get(id) ?: return@withTransaction false
        if (!old.isMine || old.deleted) return@withTransaction false
        val active = activeSpaceId()
        val spaceId = if (share && old.spaceId == PRIVATE_SPACE) active ?: PRIVATE_SPACE else old.spaceId
        diary.save(
            old.copy(
                spaceId = spaceId,
                text = text.clean(),
                updatedAt = nextRevision(old),
                syncState = stateFor(spaceId, active)
            )
        )
        db.photos().move(Photo.draftOwner(id), id)
        db.photos().detach(removedPhotos.toList())
        true
    }

    /** Fotos bleiben in der Galerie. Gibt den alten Stand zurück, damit sich das Löschen rückgängig machen lässt. */
    suspend fun delete(id: String): DiaryEntry? = db.withTransaction {
        val old = diary.get(id) ?: return@withTransaction null
        if (!old.isMine || old.deleted) return@withTransaction null
        if (stateFor(old.spaceId, activeSpaceId()) == SyncState.PENDING) {
            diary.save(
                old.copy(text = "", deleted = true, updatedAt = nextRevision(old), syncState = SyncState.PENDING)
            )
        } else {
            diary.delete(id)
        }
        db.photos().move(Photo.draftOwner(id), null)
        old
    }

    suspend fun restore(entry: DiaryEntry) = db.withTransaction {
        val current = diary.get(entry.id)
        diary.save(
            entry.copy(
                deleted = false,
                updatedAt = nextRevision(current ?: entry),
                syncState = stateFor(entry.spaceId, activeSpaceId())
            )
        )
    }

    private suspend fun activeSpaceId(): String? =
        db.spaces().current()?.takeIf { it.status == SpaceStatus.ACTIVE }?.id

    private fun stateFor(spaceId: String, active: String?) =
        if (spaceId != PRIVATE_SPACE && spaceId == active) SyncState.PENDING else SyncState.LOCAL

    /** Steigt auch dann, wenn zwei Änderungen in dieselbe Millisekunde fallen oder die Uhr zurückspringt. */
    private fun nextRevision(old: DiaryEntry) = maxOf(clock(), old.updatedAt + 1)

    private fun String.clean() = trim().take(MAX_TEXT)

    companion object {
        /** Gleiche Grenze wie in database.rules.json. */
        const val MAX_TEXT = 20_000
    }
}

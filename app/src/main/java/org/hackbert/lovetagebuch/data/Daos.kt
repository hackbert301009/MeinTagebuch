package org.hackbert.lovetagebuch.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SpaceDao {
    @Upsert
    suspend fun save(space: Space)

    @Query("SELECT * FROM spaces WHERE id = :id")
    suspend fun get(id: String): Space?

    /** Höchstens eine Verbindung ist offen. */
    @Query("SELECT * FROM spaces WHERE status != 'ENDED' ORDER BY createdAt DESC LIMIT 1")
    suspend fun current(): Space?

    @Query("SELECT * FROM spaces WHERE status != 'ENDED' ORDER BY createdAt DESC LIMIT 1")
    fun observeCurrent(): Flow<Space?>

    @Query("SELECT * FROM spaces")
    suspend fun all(): List<Space>

    @Query("UPDATE spaces SET entryCursor = MAX(entryCursor, :cursor) WHERE id = :id")
    suspend fun advanceEntryCursor(id: String, cursor: Long)

    @Query("UPDATE spaces SET thoughtCursor = MAX(thoughtCursor, :cursor) WHERE id = :id")
    suspend fun advanceThoughtCursor(id: String, cursor: Long)

    @Query("DELETE FROM spaces WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface DiaryDao {
    @Upsert
    suspend fun save(entry: DiaryEntry)

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun get(id: String): DiaryEntry?

    @Transaction
    @Query(
        """
        SELECT entries.*, spaces.partnerName AS partnerName FROM entries
        LEFT JOIN spaces ON spaces.id = entries.spaceId
        WHERE deleted = 0 ORDER BY entries.createdAt DESC, entries.id
        """
    )
    fun observeAll(): Flow<List<DiaryItem>>

    @Query("SELECT * FROM entries WHERE deleted = 0 ORDER BY createdAt")
    suspend fun all(): List<DiaryEntry>

    @Query("SELECT * FROM entries WHERE spaceId = :spaceId AND syncState = 'PENDING' ORDER BY updatedAt")
    suspend fun pending(spaceId: String): List<DiaryEntry>

    @Query("SELECT COUNT(*) FROM entries WHERE spaceId = :spaceId AND syncState = 'PENDING'")
    fun observePendingCount(spaceId: String): Flow<Int>

    /** Greift nur, wenn der Eintrag seit dem Senden nicht wieder geändert wurde. */
    @Query("UPDATE entries SET syncState = 'SYNCED' WHERE id = :id AND updatedAt = :updatedAt AND syncState = 'PENDING'")
    suspend fun markSynced(id: String, updatedAt: Long)

    /** Nach dem Ende einer Verbindung wird nichts mehr übertragen. */
    @Query("UPDATE entries SET syncState = 'LOCAL' WHERE spaceId = :spaceId")
    suspend fun detach(spaceId: String)

    @Query("DELETE FROM entries WHERE id = :id")
    suspend fun delete(id: String)

    /** Löschmarken, die ihren Zweck erfüllt haben. */
    @Query("DELETE FROM entries WHERE deleted = 1 AND syncState != 'PENDING'")
    suspend fun purgeDeleted()
}

data class DayCount(val day: String, val count: Int)

@Dao
interface ThoughtDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(thought: Thought): Long

    @Query("SELECT COUNT(*) FROM thoughts WHERE isMine = :mine AND createdAt >= :from AND createdAt < :to")
    fun observeCount(mine: Boolean, from: Long, to: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM thoughts WHERE isMine = 1")
    fun observeTotal(): Flow<Int>

    /** Tage in Ortszeit als JJJJ-MM-TT, neueste zuerst. */
    @Query(
        """
        SELECT strftime('%Y-%m-%d', createdAt / 1000, 'unixepoch', 'localtime') AS day, COUNT(*) AS count
        FROM thoughts WHERE isMine = 1 GROUP BY day ORDER BY day DESC
        """
    )
    fun observeDays(): Flow<List<DayCount>>

    @Query("SELECT * FROM thoughts ORDER BY createdAt")
    suspend fun all(): List<Thought>

    @Query("SELECT * FROM thoughts WHERE spaceId = :spaceId AND syncState = 'PENDING' ORDER BY createdAt")
    suspend fun pending(spaceId: String): List<Thought>

    @Query("SELECT COUNT(*) FROM thoughts WHERE spaceId = :spaceId AND syncState = 'PENDING'")
    fun observePendingCount(spaceId: String): Flow<Int>

    @Query("UPDATE thoughts SET syncState = 'SYNCED' WHERE id = :id AND syncState = 'PENDING'")
    suspend fun markSynced(id: String)

    @Query("UPDATE thoughts SET syncState = 'LOCAL' WHERE spaceId = :spaceId")
    suspend fun detach(spaceId: String)
}

@Dao
interface PhotoDao {
    @Upsert
    suspend fun save(photo: Photo)

    @Query("SELECT * FROM photos WHERE id = :id")
    suspend fun get(id: String): Photo?

    /** Ohne Bilder, die an einem noch nicht gespeicherten Eintrag hängen. */
    @Query(
        """
        SELECT * FROM photos WHERE entryId IS NULL OR entryId NOT LIKE 'draft:%'
        OR (entryId != 'draft:new' AND substr(entryId, 7) NOT IN (SELECT id FROM entries))
        ORDER BY createdAt DESC, id
        """
    )
    fun observeGallery(): Flow<List<Photo>>

    @Query("SELECT * FROM photos WHERE entryId IN (:owners) ORDER BY createdAt, id")
    fun observeOwnedBy(owners: List<String>): Flow<List<Photo>>

    @Query("UPDATE photos SET entryId = :to WHERE entryId = :from")
    suspend fun move(from: String, to: String?)

    @Query("UPDATE photos SET entryId = NULL WHERE id IN (:ids)")
    suspend fun detach(ids: List<String>)

    @Query("SELECT * FROM photos ORDER BY createdAt")
    suspend fun all(): List<Photo>

    @Query("DELETE FROM photos WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface SpecialDayDao {
    @Upsert
    suspend fun save(day: SpecialDay)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(day: SpecialDay): Long

    @Query("SELECT * FROM special_days WHERE id = :id")
    suspend fun get(id: String): SpecialDay?

    @Query("SELECT * FROM special_days")
    fun observeAll(): Flow<List<SpecialDay>>

    @Query("SELECT * FROM special_days ORDER BY epochDay, id")
    suspend fun all(): List<SpecialDay>

    @Query("DELETE FROM special_days WHERE id = :id")
    suspend fun delete(id: String)
}

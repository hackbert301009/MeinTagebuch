package org.hackbert.lovetagebuch.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/** Bereich für alles, was dieses Gerät nie verlässt. */
const val PRIVATE_SPACE = "private"

enum class SyncState {
    /** Nur auf diesem Gerät, wird nicht übertragen. */
    LOCAL,

    /** Gemeinsam, aber noch nicht beim Server angekommen. */
    PENDING,

    /** Vom Server bestätigt. */
    SYNCED
}

enum class SpaceStatus {
    /** Einladung verschickt, der Partner fehlt noch. */
    PENDING,
    ACTIVE,

    /** Verbindung ist beendet, der Abschied vom Server läuft noch. */
    ENDING,

    /** Beendet. Die Einträge bleiben als Kopie auf dem Gerät. */
    ENDED
}

@Entity(tableName = "spaces")
data class Space(
    @PrimaryKey val id: String,
    val status: SpaceStatus,
    val myUid: String,
    val partnerUid: String? = null,
    val partnerName: String = "",
    val inviteCode: String? = null,
    val createdAt: Long,
    /** Jüngster Serverstand, den wir vom Partner gesehen haben. */
    val entryCursor: Long = 0,
    val thoughtCursor: Long = 0
)

@Entity(tableName = "entries", indices = [Index("spaceId"), Index("createdAt")])
data class DiaryEntry(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val spaceId: String = PRIVATE_SPACE,
    val isMine: Boolean = true,
    val text: String,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    /** Löschmarke: Der Eintrag ist gelöscht, der Partner muss es aber noch erfahren. */
    val deleted: Boolean = false,
    val syncState: SyncState = SyncState.LOCAL
)

/** Eintrag samt Name der anderen Person, wie ihn die Liste braucht. */
data class DiaryItem(
    @Embedded val entry: DiaryEntry,
    val partnerName: String?
) {
    val isPrivate get() = entry.spaceId == PRIVATE_SPACE
}

@Entity(tableName = "thoughts", indices = [Index("createdAt")])
data class Thought(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val spaceId: String = PRIVATE_SPACE,
    val isMine: Boolean = true,
    val createdAt: Long,
    val syncState: SyncState = SyncState.LOCAL
)

@Entity(tableName = "photos", indices = [Index("createdAt")])
data class Photo(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    /** Nur der Dateiname. Der Ordner kann sich bei Umzug oder Wiederherstellung ändern. */
    val fileName: String,
    val description: String = "",
    val createdAt: Long
)

package org.hackbert.lovetagebuch.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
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
    val partnerName: String?,
    @Relation(parentColumn = "id", entityColumn = "entryId")
    val photos: List<Photo> = emptyList()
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

@Entity(tableName = "photos", indices = [Index("createdAt"), Index("entryId")])
data class Photo(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    /** Nur der Dateiname. Der Ordner kann sich bei Umzug oder Wiederherstellung ändern. */
    val fileName: String,
    val description: String = "",
    val createdAt: Long,
    /**
     * Eintrag, zu dem das Bild gehört, sonst null. Solange der Eintrag noch geschrieben wird, steht hier
     * [draftOwner]. Gibt es den Eintrag nicht mehr, bleibt das Bild einfach in der Galerie.
     */
    val entryId: String? = null
) {
    val isDraft get() = entryId?.startsWith(DRAFT) == true

    companion object {
        private const val DRAFT = "draft:"

        fun draftOwner(entryId: String?) = DRAFT + (entryId ?: "new")
    }
}

enum class SpecialKind { TOGETHER, BIRTHDAY, OTHER }

@Entity(tableName = "special_days")
data class SpecialDay(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val kind: SpecialKind,
    val title: String,
    /** Kalendertag ohne Uhrzeit und Zeitzone, wie [java.time.LocalDate.toEpochDay]. */
    val epochDay: Long,
    val yearly: Boolean = true,
    val remind: Boolean = false
)

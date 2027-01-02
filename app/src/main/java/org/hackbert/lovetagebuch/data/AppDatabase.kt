package org.hackbert.lovetagebuch.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Jede Schemaänderung braucht eine echte Migration. Ein destruktiver Fallback ist absichtlich nicht
 * eingerichtet: Lieber ein Absturz im Test als gelöschte Erinnerungen auf dem Handy.
 */
@Database(
    entities = [Space::class, DiaryEntry::class, Thought::class, Photo::class, SpecialDay::class],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun spaces(): SpaceDao
    abstract fun diary(): DiaryDao
    abstract fun thoughts(): ThoughtDao
    abstract fun photos(): PhotoDao
    abstract fun specialDays(): SpecialDayDao

    companion object {
        const val FILE_NAME = "lovetagebuch.db"

        fun open(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, FILE_NAME).build()
    }
}

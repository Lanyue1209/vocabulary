package com.vocabulary.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        WordbookEntity::class,
        WordEntity::class,
        ReviewStateEntity::class,
        ReviewLogEntity::class,
        DailyPlanEntity::class,
        PlanItemEntity::class,
        NoteEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class VocabDatabase : RoomDatabase() {

    abstract fun wordbookDao(): WordbookDao
    abstract fun wordDao(): WordDao
    abstract fun reviewStateDao(): ReviewStateDao
    abstract fun reviewLogDao(): ReviewLogDao
    abstract fun planDao(): PlanDao
    abstract fun noteDao(): NoteDao

    companion object {
        private const val DB_NAME = "vocabulary.db"

        @Volatile
        private var instance: VocabDatabase? = null

        fun get(context: Context): VocabDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    VocabDatabase::class.java,
                    DB_NAME
                ).build().also { instance = it }
            }
    }
}

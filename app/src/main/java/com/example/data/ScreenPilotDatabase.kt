package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `user_memories` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `category` TEXT NOT NULL,
                `content` TEXT NOT NULL,
                `source` TEXT NOT NULL,
                `updatedAtMs` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `scheduled_tasks` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `title` TEXT NOT NULL,
                `goal` TEXT NOT NULL,
                `triggerAtMs` INTEGER NOT NULL,
                `repeatMode` TEXT NOT NULL,
                `isEnabled` INTEGER NOT NULL,
                `autoExecute` INTEGER NOT NULL,
                `lastRunAtMs` INTEGER,
                `lastRunStatus` TEXT,
                `createdAtMs` INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }
}

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `conversation_messages` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `role` TEXT NOT NULL,
                `text` TEXT NOT NULL,
                `mood` TEXT,
                `relatedStatus` TEXT,
                `timestampMs` INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }
}

@Database(
    entities = [
        TaskRecordEntity::class,
        QuickCommandEntity::class,
        UserMemoryEntity::class,
        ScheduledTaskEntity::class,
        ConversationMessageEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class ScreenPilotDatabase : RoomDatabase() {
    abstract fun screenPilotDao(): ScreenPilotDao

    companion object {
        @Volatile
        private var INSTANCE: ScreenPilotDatabase? = null

        fun getInstance(context: Context): ScreenPilotDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ScreenPilotDatabase::class.java,
                    "screenpilot.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

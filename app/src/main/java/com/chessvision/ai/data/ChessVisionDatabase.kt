package com.chessvision.ai.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [GameEntity::class, MoveEntity::class, AnalysisEntity::class, TemplateEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class ChessVisionDatabase : RoomDatabase() {
    abstract fun games(): GameDao
    abstract fun moves(): MoveDao
    abstract fun analyses(): AnalysisDao
    abstract fun templates(): TemplateDao

    companion object {
        /**
         * Templates move from one row to one row per theme. The old row is kept under the empty theme, so a
         * bank learned before this change is still used until a board of a known theme is taught.
         */
        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS templates_new (" +
                        "theme TEXT NOT NULL PRIMARY KEY, payload BLOB NOT NULL, updatedAt INTEGER NOT NULL)"
                )
                db.execSQL(
                    "INSERT OR REPLACE INTO templates_new (theme, payload, updatedAt) " +
                        "SELECT '', payload, updatedAt FROM templates"
                )
                db.execSQL("DROP TABLE templates")
                db.execSQL("ALTER TABLE templates_new RENAME TO templates")
            }
        }

        @Volatile
        private var instance: ChessVisionDatabase? = null

        fun get(context: Context): ChessVisionDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                ChessVisionDatabase::class.java,
                "chessvision.db",
            ).addMigrations(MIGRATION_1_2).fallbackToDestructiveMigration().build().also { instance = it }
        }
    }
}

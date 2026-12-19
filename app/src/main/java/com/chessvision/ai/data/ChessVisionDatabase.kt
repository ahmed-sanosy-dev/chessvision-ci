package com.chessvision.ai.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [GameEntity::class, MoveEntity::class, AnalysisEntity::class, TemplateEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class ChessVisionDatabase : RoomDatabase() {
    abstract fun games(): GameDao
    abstract fun moves(): MoveDao
    abstract fun analyses(): AnalysisDao
    abstract fun templates(): TemplateDao

    companion object {
        @Volatile
        private var instance: ChessVisionDatabase? = null

        fun get(context: Context): ChessVisionDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                ChessVisionDatabase::class.java,
                "chessvision.db",
            ).fallbackToDestructiveMigration().build().also { instance = it }
        }
    }
}

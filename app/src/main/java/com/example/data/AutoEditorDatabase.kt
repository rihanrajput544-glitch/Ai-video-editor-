package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ProjectEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AutoEditorDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao

    companion object {
        @Volatile
        private var INSTANCE: AutoEditorDatabase? = null

        fun getInstance(context: Context): AutoEditorDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AutoEditorDatabase::class.java,
                    "autoeditor_v2_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}

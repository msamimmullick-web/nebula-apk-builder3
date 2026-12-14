package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [BuildHistoryEntity::class], version = 1, exportSchema = false)
abstract class NebulaDatabase : RoomDatabase() {
  abstract fun buildHistoryDao(): BuildHistoryDao

  companion object {
    @Volatile
    private var instance: NebulaDatabase? = null

    fun getInstance(context: Context): NebulaDatabase {
      return instance
        ?: synchronized(this) {
          instance
            ?: Room.databaseBuilder(
                context.applicationContext,
                NebulaDatabase::class.java,
                "nebula_ide.db",
              )
              .build()
              .also { instance = it }
        }
    }
  }
}

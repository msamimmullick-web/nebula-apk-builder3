package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BuildHistoryDao {
  @Query("SELECT * FROM build_history ORDER BY timestampMs DESC")
  fun observeAllBuilds(): Flow<List<BuildHistoryEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertBuild(item: BuildHistoryEntity): Long

  @Update
  suspend fun updateBuild(item: BuildHistoryEntity)

  @Query("UPDATE build_history SET localApkPath = :localPath WHERE id = :id")
  suspend fun updateLocalApkPath(id: Long, localPath: String)

  @Query("DELETE FROM build_history WHERE id = :id")
  suspend fun deleteById(id: Long)

  @Query("DELETE FROM build_history")
  suspend fun clearAll()
}

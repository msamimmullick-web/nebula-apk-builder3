package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface IdeV2Dao {
  @Query("SELECT * FROM project_backups WHERE projectId = :projectId ORDER BY createdAtMs DESC")
  fun observeBackupsForProject(projectId: String): Flow<List<ProjectBackupEntity>>

  @Query("SELECT * FROM project_backups ORDER BY createdAtMs DESC")
  fun observeAllBackups(): Flow<List<ProjectBackupEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertBackup(backup: ProjectBackupEntity): Long

  @Query("DELETE FROM project_backups WHERE id = :id")
  suspend fun deleteBackupById(id: Long)

  @Query("SELECT * FROM code_snippets ORDER BY isBuiltIn DESC, title ASC")
  fun observeAllSnippets(): Flow<List<CodeSnippetEntity>>

  @Query("SELECT COUNT(*) FROM code_snippets")
  suspend fun countSnippets(): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertSnippet(snippet: CodeSnippetEntity): Long

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertSnippets(snippets: List<CodeSnippetEntity>)

  @Query("DELETE FROM code_snippets WHERE id = :id")
  suspend fun deleteSnippetById(id: Long)

  @Query("SELECT * FROM build_presets ORDER BY id ASC")
  fun observeAllPresets(): Flow<List<BuildPresetEntity>>

  @Query("SELECT COUNT(*) FROM build_presets")
  suspend fun countPresets(): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertPreset(preset: BuildPresetEntity): Long

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertPresets(presets: List<BuildPresetEntity>)

  @Query("DELETE FROM build_presets WHERE id = :id")
  suspend fun deletePresetById(id: Long)
}

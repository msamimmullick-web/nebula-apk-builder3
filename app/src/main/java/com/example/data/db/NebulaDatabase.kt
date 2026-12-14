package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities = [
    BuildHistoryEntity::class,
    ProjectBackupEntity::class,
    CodeSnippetEntity::class,
    BuildPresetEntity::class,
  ],
  version = 2,
  exportSchema = false,
)
abstract class NebulaDatabase : RoomDatabase() {
  abstract fun buildHistoryDao(): BuildHistoryDao
  abstract fun ideV2Dao(): IdeV2Dao

  companion object {
    @Volatile
    private var instance: NebulaDatabase? = null

    val MIGRATION_1_2: Migration =
      object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL("ALTER TABLE build_history ADD COLUMN buildType TEXT NOT NULL DEFAULT 'debug'")
          db.execSQL("ALTER TABLE build_history ADD COLUMN buildVariant TEXT NOT NULL DEFAULT 'debug'")
          db.execSQL("ALTER TABLE build_history ADD COLUMN githubRepoFullName TEXT NOT NULL DEFAULT ''")
          db.execSQL("ALTER TABLE build_history ADD COLUMN workflowName TEXT NOT NULL DEFAULT ''")
          db.execSQL("ALTER TABLE build_history ADD COLUMN startedAtMs INTEGER NOT NULL DEFAULT 0")
          db.execSQL("ALTER TABLE build_history ADD COLUMN completedAtMs INTEGER NOT NULL DEFAULT 0")
          db.execSQL("ALTER TABLE build_history ADD COLUMN durationMs INTEGER NOT NULL DEFAULT 0")
          db.execSQL("ALTER TABLE build_history ADD COLUMN parsedErrorsJson TEXT NOT NULL DEFAULT '[]'")

          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS project_backups (
              id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              projectId TEXT NOT NULL,
              projectName TEXT NOT NULL,
              label TEXT NOT NULL,
              backupZipPath TEXT NOT NULL,
              fileCount INTEGER NOT NULL,
              sizeBytes INTEGER NOT NULL,
              createdAtMs INTEGER NOT NULL,
              isAutoBackup INTEGER NOT NULL
            )
            """.trimIndent(),
          )
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS code_snippets (
              id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              title TEXT NOT NULL,
              language TEXT NOT NULL,
              category TEXT NOT NULL,
              code TEXT NOT NULL,
              description TEXT NOT NULL,
              isBuiltIn INTEGER NOT NULL
            )
            """.trimIndent(),
          )
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS build_presets (
              id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
              name TEXT NOT NULL,
              buildType TEXT NOT NULL,
              minSdk INTEGER NOT NULL,
              compileSdk INTEGER NOT NULL,
              targetSdk INTEGER NOT NULL,
              gradleVersion TEXT NOT NULL,
              agpVersion TEXT NOT NULL,
              kotlinVersion TEXT NOT NULL,
              javaVersion TEXT NOT NULL,
              minifyEnabled INTEGER NOT NULL
            )
            """.trimIndent(),
          )
        }
      }

    fun getInstance(context: Context): NebulaDatabase {
      return instance
        ?: synchronized(this) {
          instance
            ?: Room.databaseBuilder(
                context.applicationContext,
                NebulaDatabase::class.java,
                "nebula_ide.db",
              )
              .addMigrations(MIGRATION_1_2)
              .build()
              .also { instance = it }
        }
    }
  }
}

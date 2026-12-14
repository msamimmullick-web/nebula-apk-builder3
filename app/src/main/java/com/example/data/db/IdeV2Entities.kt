package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "project_backups")
data class ProjectBackupEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val projectId: String,
  val projectName: String,
  val label: String,
  val backupZipPath: String,
  val fileCount: Int,
  val sizeBytes: Long,
  val createdAtMs: Long = System.currentTimeMillis(),
  val isAutoBackup: Boolean = false,
)

@Entity(tableName = "code_snippets")
data class CodeSnippetEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val title: String,
  val language: String,
  val category: String,
  val code: String,
  val description: String = "",
  val isBuiltIn: Boolean = false,
)

@Entity(tableName = "build_presets")
data class BuildPresetEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val name: String,
  val buildType: String = "debug",
  val minSdk: Int = 24,
  val compileSdk: Int = 36,
  val targetSdk: Int = 36,
  val gradleVersion: String = "8.11.1",
  val agpVersion: String = "8.8.2",
  val kotlinVersion: String = "2.1.10",
  val javaVersion: String = "17",
  val minifyEnabled: Boolean = false,
)

package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "build_history")
data class BuildHistoryEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val projectId: String,
  val projectName: String,
  val packageName: String,
  val versionName: String,
  val workflowRunId: Long = 0L,
  val status: String,
  val conclusion: String,
  val timestampMs: Long = System.currentTimeMillis(),
  val artifactId: Long = 0L,
  val artifactName: String = "",
  val artifactSizeBytes: Long = 0L,
  val localApkPath: String = "",
  val webRunUrl: String = "",
  val logSummary: String = "",
  val buildType: String = "debug",
  val buildVariant: String = "debug",
  val githubRepoFullName: String = "",
  val workflowName: String = "",
  val startedAtMs: Long = 0L,
  val completedAtMs: Long = 0L,
  val durationMs: Long = 0L,
  val parsedErrorsJson: String = "[]",
)

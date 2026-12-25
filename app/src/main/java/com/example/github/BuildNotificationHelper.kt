package com.example.github

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object BuildNotificationHelper {
  private const val CHANNEL_BUILD_ID = "nebula_build_status"
  private const val CHANNEL_AI_ID = "nebula_ai_status"
  private const val CHANNEL_UPLOAD_ID = "nebula_project_uploads"
  const val EXTRA_NAV_ROUTE = "nebula_extra_nav_route"

  fun notifyBuildStarted(
    context: Context,
    projectName: String,
    variant: String,
  ) {
    if (!hasPermission(context)) return
    ensureChannels(context)
    val intent =
      NotificationCompat.Builder(context, CHANNEL_BUILD_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("Building $projectName ($variant)")
        .setContentText("GitHub Actions workflow started")
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(createOpenIntent(context, "build"))
        .setAutoCancel(true)
        .build()
    NotificationManagerCompat.from(context).notify(projectName.hashCode(), intent)
  }

  fun notifyBuildFinished(
    context: Context,
    projectName: String,
    succeeded: Boolean,
    detail: String,
  ) {
    if (!hasPermission(context)) return
    ensureChannels(context)
    val title = if (succeeded) "APK Build Succeeded: $projectName" else "APK Build Failed: $projectName"
    val notification =
      NotificationCompat.Builder(context, CHANNEL_BUILD_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle(title)
        .setContentText(detail)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setContentIntent(createOpenIntent(context, "build"))
        .setAutoCancel(true)
        .build()
    NotificationManagerCompat.from(context).notify(projectName.hashCode(), notification)
  }

  fun notifyAiCodingCompleted(
    context: Context,
    fileCount: Int,
  ) {
    if (!hasPermission(context)) return
    ensureChannels(context)
    val notification =
      NotificationCompat.Builder(context, CHANNEL_AI_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("Nebula AI Coding Ready")
        .setContentText("$fileCount proposed file change(s) ready to review")
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setContentIntent(createOpenIntent(context, "ai"))
        .setAutoCancel(true)
        .build()
    NotificationManagerCompat.from(context).notify(2048, notification)
  }

  fun notifyProjectUploadCompleted(
    context: Context,
    projectName: String,
    fileCount: Int,
    languageLabel: String,
  ) {
    if (!hasPermission(context)) return
    ensureChannels(context)
    val notification =
      NotificationCompat.Builder(context, CHANNEL_UPLOAD_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle("Project Uploaded: $projectName")
        .setContentText("$fileCount files • $languageLabel • Ready in Projects list")
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setContentIntent(createOpenIntent(context, "projects"))
        .setAutoCancel(true)
        .build()
    NotificationManagerCompat.from(context).notify(projectName.hashCode() + 3072, notification)
  }

  private fun createOpenIntent(context: Context, route: String): PendingIntent {
    val intent =
      Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_NAV_ROUTE, route)
      }
    return PendingIntent.getActivity(
      context,
      route.hashCode(),
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  private fun hasPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      true
    }
  }

  private fun ensureChannels(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      manager.createNotificationChannel(
        NotificationChannel(
          CHANNEL_BUILD_ID,
          "Cloud APK Builds",
          NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
          description = "Notifications for GitHub Actions build progress and APK readiness"
        },
      )
      manager.createNotificationChannel(
        NotificationChannel(
          CHANNEL_AI_ID,
          "AI Coding Studio",
          NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
          description = "Notifications when AI code generation completes"
        },
      )
      manager.createNotificationChannel(
        NotificationChannel(
          CHANNEL_UPLOAD_ID,
          "Project Uploads & Imports",
          NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
          description = "Notifications when uploaded project files or source code finish importing"
        },
      )
    }
  }
}

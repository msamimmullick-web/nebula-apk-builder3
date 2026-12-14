package com.example.github

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R

object BuildNotificationHelper {
  private const val CHANNEL_ID = "nebula_build_status"

  fun notifyBuildFinished(
    context: Context,
    projectName: String,
    succeeded: Boolean,
    detail: String,
  ) {
    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    ensureChannel(context)
    val title = if (succeeded) "APK Build Succeeded: $projectName" else "APK Build Failed: $projectName"
    val notification =
      NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle(title)
        .setContentText(detail)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setAutoCancel(true)
        .build()
    NotificationManagerCompat.from(context).notify(projectName.hashCode(), notification)
  }

  private fun ensureChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      val channel =
        NotificationChannel(
          CHANNEL_ID,
          "Cloud APK Builds",
          NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
          description = "Notifications for GitHub Actions APK build completion"
        }
      manager.createNotificationChannel(channel)
    }
  }
}

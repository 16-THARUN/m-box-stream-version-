package com.mbox.stream.importing

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.mbox.stream.MainActivity

object ImportNotificationManager {

    private const val TAG = "MBoxStream"
    const val CHANNEL_ID = "mbox_playlist_import"
    const val NOTIFICATION_ID = 2001

    private var lastUpdateMs = 0L
    private var lastStage = ""

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Playlist import",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows playlist import and matching progress"
                setSound(null, null)
                enableVibration(false)
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    fun buildNotification(
        context: Context,
        playlistName: String,
        stage: String,
        done: Int = 0,
        total: Int = 0,
        found: Int = 0,
        check: Int = 0
    ): Notification {
        createChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = "Importing '$playlistName'"
        val contentText = when (stage) {
            "READING" -> "Reading Spotify playlist… $done/$total"
            "DUPLICATES" -> "Finding duplicates…"
            "MATCHING" -> "Matching $done / $total · $found found"
            "READY" -> "'$playlistName' ready to import · $found found · $check to check"
            "DONE" -> "'$playlistName' imported · $found songs"
            "STOPPED" -> "Import of '$playlistName' stopped"
            else -> "Importing '$playlistName'…"
        }

        if (stage != lastStage) {
            lastStage = stage
            Log.i(TAG, "MBoxStream import notif stage=$stage done=$done total=$total")
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.mbox.stream.R.drawable.ic_stat_mbox)
            .setColor(0xFFFFB000.toInt())
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(stage == "READING" || stage == "DUPLICATES" || stage == "MATCHING")
            .setAutoCancel(stage == "READY" || stage == "DONE" || stage == "STOPPED")

        if (stage == "READING" || stage == "DUPLICATES") {
            builder.setProgress(0, 0, true)
        } else if (stage == "MATCHING" && total > 0) {
            builder.setProgress(total, done, false)
        }

        return builder.build()
    }

    fun notifyProgress(
        context: Context,
        playlistName: String,
        stage: String,
        done: Int = 0,
        total: Int = 0,
        found: Int = 0,
        check: Int = 0,
        force: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        if (!force && stage == "MATCHING" && (now - lastUpdateMs < 1000L) && done % 10 != 0 && done != total) {
            return
        }
        lastUpdateMs = now

        try {
            val notification = buildNotification(context, playlistName, stage, done, total, found, check)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to post import notification: ${e.message}")
        }
    }

    fun cancel(context: Context) {
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {}
    }
}

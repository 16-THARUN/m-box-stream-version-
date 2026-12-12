package com.mbox.stream.download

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

object DownloadNotifier {

    private const val TAG = "MBoxStream"
    const val CHANNEL_ID = "mbox_downloads"
    const val NOTIFICATION_ID = 2002

    private var lastUpdateMs = 0L

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress for downloading songs"
                setSound(null, null)
                enableVibration(false)
            }
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    fun buildNotification(
        context: Context,
        currentTitle: String,
        done: Int,
        total: Int,
        failed: Int = 0,
        isPaused: Boolean = false
    ): Notification {
        createChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("navigate_to_tab", 2) // Library -> Downloads
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            1,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = if (isPaused) "Downloads paused" else "Downloading $done of $total"
        val contentText = if (currentTitle.isNotBlank()) "'$currentTitle'" else "$done of $total songs"

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.mbox.stream.R.drawable.ic_stat_mbox)
            .setColor(0xFFFFB000.toInt())
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setProgress(total.coerceAtLeast(1), done, false)

        return builder.build()
    }

    fun notifyProgress(
        context: Context,
        currentTitle: String,
        done: Int,
        total: Int,
        failed: Int = 0,
        isPaused: Boolean = false,
        force: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        if (done == 0 || done % 10 == 0 || done == total || force || now - lastUpdateMs > 3000L) {
            lastUpdateMs = now
            Log.i(TAG, "MBoxStream download notif done=$done total=$total failed=$failed")
        }

        try {
            val notification = buildNotification(context, currentTitle, done, total, failed, isPaused)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to post download notification: ${e.message}")
        }
    }

    fun notifyCompletion(context: Context, total: Int, failed: Int) {
        createChannel(context)
        Log.i(TAG, "MBoxStream download notif done=$total total=$total failed=$failed")

        try {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("navigate_to_tab", 2)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                2,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val (title, text) = if (failed > 0) {
                Pair("Downloads completed with errors", "$failed downloads failed · Tap to retry")
            } else {
                Pair("Downloads complete", "Downloaded $total songs")
            }

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(com.mbox.stream.R.drawable.ic_stat_mbox)
                .setColor(0xFFFFB000.toInt())
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setAutoCancel(true)
                .build()

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to post download completion notification: ${e.message}")
        }
    }

    fun cancel(context: Context) {
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {}
    }
}

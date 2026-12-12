package com.mbox.stream.importing

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log

class ImportForegroundService : Service() {

    companion object {
        private const val TAG = "MBoxStream"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val playlistName = intent?.getStringExtra("playlistName") ?: "Playlist"
        val stage = intent?.getStringExtra("stage") ?: "MATCHING"
        val done = intent?.getIntExtra("done", 0) ?: 0
        val total = intent?.getIntExtra("total", 0) ?: 0
        val found = intent?.getIntExtra("found", 0) ?: 0

        val notification = ImportNotificationManager.buildNotification(
            this,
            playlistName,
            stage,
            done,
            total,
            found
        )

        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    ImportNotificationManager.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(ImportNotificationManager.NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed starting import foreground service: ${e.message}")
        }

        return START_NOT_STICKY
    }
}

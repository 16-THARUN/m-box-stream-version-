package com.mbox.stream

import android.app.Application
import android.util.Log
import com.mbox.source.youtube.YouTubeDownloader
import com.mbox.stream.util.BuildStamp
import dagger.hilt.android.HiltAndroidApp
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.Localization
import java.util.Locale

@HiltAndroidApp
class StreamApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Log.i("MBoxStream", "M-Box Stream ${BuildStamp.fullStamp}")

        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e("MBoxCrash", "Uncaught exception on thread '${thread.name}': ${throwable.message}", throwable)
            defaultHandler?.uncaughtException(thread, throwable)
        }

        try {
            NewPipe.init(
                YouTubeDownloader.create(),
                Localization.fromLocale(Locale.getDefault())
            )
        } catch (_: Exception) {}
    }
}

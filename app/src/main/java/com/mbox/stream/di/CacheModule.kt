package com.mbox.stream.di

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

@OptIn(UnstableApi::class)
@Module
@InstallIn(SingletonComponent::class)
object CacheModule {

    @Provides
    @Singleton
    fun provideMediaSimpleCache(@ApplicationContext context: Context): SimpleCache {
        val mediaCacheDir = File(context.cacheDir, "media_cache").apply { if (!exists()) mkdirs() }
        val evictor = LeastRecentlyUsedCacheEvictor(512L * 1024L * 1024L)
        val databaseProvider = StandaloneDatabaseProvider(context)
        return SimpleCache(mediaCacheDir, evictor, databaseProvider)
    }
}

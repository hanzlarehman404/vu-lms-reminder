package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.remote.VuLmsNetworkService
import com.example.receiver.AlarmVolumeController
import com.example.receiver.RemoteNotificationScheduler
import com.example.telemetry.TelemetryManager

class VuLmsApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        // Restore any STREAM_ALARM volume boost orphaned if a prior OS process crashed.
        AlarmVolumeController.getInstance(this).recoverOrphanedSession()
        TelemetryManager.scheduleCheckIn(this)
        RemoteNotificationScheduler.scheduleNextBackgroundSync(
            context = this,
            delayMinutes = RemoteNotificationScheduler.REFRESH_INTERVAL_MINUTES,
            replaceExisting = false
        )
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { VuLmsNetworkService.sharedImageOkHttpClient }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizePercent(0.05)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}

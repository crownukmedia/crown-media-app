package uk.crownmedia.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import uk.crownmedia.player.PlayerUiContextProvider

class CrownMediaApplication : Application(), ImageLoaderFactory, PlayerUiContextProvider {
    lateinit var usageAnalytics: UsageAnalytics
        private set

    override fun onCreate() {
        super.onCreate()
        usageAnalytics = UsageAnalytics.create(this)
    }

    override fun playerUiContext(base: Context): Context =
        if (base.appLayout() == AppLayout.TELEVISION) TvUiScale.wrap(base) else base

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .dispatcher(Dispatchers.IO.limitedParallelism(4))
        .bitmapConfig(Bitmap.Config.RGB_565)
        .memoryCache {
            MemoryCache.Builder(this)
                .maxSizePercent(0.14)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("artwork_cache"))
                .maxSizePercent(0.03)
                .build()
        }
        .build()
}

package com.tiptv.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.tiptv.app.data.Http
import com.tiptv.app.data.Store

class TiptvApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient { Http.client }
            .crossfade(true)
            .respectCacheHeaders(false)
            .build()
}

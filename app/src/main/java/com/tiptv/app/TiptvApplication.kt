package com.tiptv.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.tiptv.app.data.Cloud
import com.tiptv.app.data.CloudSync
import com.tiptv.app.data.Http
import com.tiptv.app.data.Store

class TiptvApplication : Application(), ImageLoaderFactory {
    private var started = 0

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Cloud.init(this)
        CloudSync.init(this)
        // Sync while any TiPTV screen is showing, and once more when the app goes to the background.
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0) CloudSync.onForeground()
            }

            override fun onActivityStopped(activity: Activity) {
                if (--started == 0) CloudSync.onBackground()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient { Http.client }
            .crossfade(true)
            .respectCacheHeaders(false)
            .build()
}

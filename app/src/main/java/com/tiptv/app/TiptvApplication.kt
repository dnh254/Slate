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
        com.tiptv.app.data.LocalFiles.init(this)
        Playback.init(this)
        com.tiptv.app.data.Imdb.init(this)
        watchDrives()
        Cloud.init(this)
        CloudSync.init(this)
        // Sync while any Slate screen is showing, and once more when the app goes to the background.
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

    /**
     * Plugging a drive in or out updates Movies and Series. Android indexes a new drive's videos
     * over a little while, so check again a few times after it appears.
     */
    private fun watchDrives() {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val refresh = Runnable { com.tiptv.app.data.Repo.refreshDrive() }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
                handler.removeCallbacks(refresh)
                handler.postDelayed(refresh, 3_000)
                if (intent.action == android.content.Intent.ACTION_MEDIA_MOUNTED) {
                    handler.postDelayed({ com.tiptv.app.data.Repo.refreshDrive() }, 30_000)
                    handler.postDelayed({ com.tiptv.app.data.Repo.refreshDrive() }, 120_000)
                }
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_MEDIA_MOUNTED)
            addAction(android.content.Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(android.content.Intent.ACTION_MEDIA_REMOVED)
            addAction(android.content.Intent.ACTION_MEDIA_EJECT)
            addAction(android.content.Intent.ACTION_MEDIA_SCANNER_FINISHED)
            addDataScheme("file")
        }
        androidx.core.content.ContextCompat.registerReceiver(this, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient { Http.client }
            .crossfade(true)
            .respectCacheHeaders(false)
            .build()
}

package android.content

import com.tiptv.desktop.DesktopPrefs

/**
 * Windows stand-in for the one part of Android's Context the shared data layer uses:
 * named settings stores ([getSharedPreferences]), kept as JSON files in %APPDATA%\Slate.
 */
open class Context {
    open val applicationContext: Context get() = this

    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences = DesktopPrefs.get(name)

    companion object {
        const val MODE_PRIVATE = 0
    }
}

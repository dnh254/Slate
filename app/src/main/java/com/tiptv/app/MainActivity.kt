package com.tiptv.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.tiptv.app.ui.MobileRoot
import com.tiptv.app.ui.TiptvRoot
import com.tiptv.app.ui.TiptvTheme
import com.tiptv.app.ui.TvCanvas

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.MOBILE) {
            // Slate Mobile: native phone/tablet sizes (no TV canvas scaling), black system bars.
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.BLACK
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.BLACK
            setContent {
                TiptvTheme {
                    MobileRoot()
                }
            }
        } else {
            setContent {
                TvCanvas {
                    TiptvTheme {
                        TiptvRoot()
                    }
                }
            }
        }
    }
}

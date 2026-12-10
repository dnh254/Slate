package com.tiptv.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.tiptv.app.ui.TiptvRoot
import com.tiptv.app.ui.TiptvTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TiptvTheme {
                TiptvRoot()
            }
        }
    }
}

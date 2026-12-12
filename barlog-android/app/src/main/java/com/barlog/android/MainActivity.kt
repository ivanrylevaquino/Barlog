package com.barlog.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.barlog.android.ui.BarLogRoot
import com.barlog.android.ui.theme.BarLogTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BarLogTheme { BarLogRoot() }
        }
    }
}

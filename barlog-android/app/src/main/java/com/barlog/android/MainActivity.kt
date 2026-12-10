package com.barlog.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.barlog.android.ui.theme.BarLogColors
import com.barlog.android.ui.theme.BarLogTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BarLogTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BarLogColors.Bg)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "BarLog",
                        style = MaterialTheme.typography.headlineLarge
                    )
                    Text(
                        text = "Android client skeleton ready",
                        style = MaterialTheme.typography.bodyMedium,
                        color = BarLogColors.Muted,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
    }
}

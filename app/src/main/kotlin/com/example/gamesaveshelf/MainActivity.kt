package com.example.gamesaveshelf

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.gamesaveshelf.feature.spike.ui.SpikeRoute
import com.example.gamesaveshelf.ui.theme.SaveShelfTheme
import dagger.hilt.android.AndroidEntryPoint

/** Single activity. Stage 1 has one screen (spike); navigation arrives with the library in stage 2. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            SaveShelfTheme {
                SpikeRoute()
            }
        }
    }
}

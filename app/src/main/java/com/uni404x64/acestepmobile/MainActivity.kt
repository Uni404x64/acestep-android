package com.uni404x64.acestepmobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.uni404x64.acestepmobile.ui.EngineCheckScreen
import com.uni404x64.acestepmobile.ui.theme.AceTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            AceTheme {
                EngineCheckScreen()
            }
        }
    }
}

package io.github.uni404x64.synthkit404

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.uni404x64.synthkit404.ui.EngineCheckScreen
import io.github.uni404x64.synthkit404.ui.theme.AceTheme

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

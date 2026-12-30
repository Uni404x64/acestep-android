package io.github.uni404x64.synthkit404

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import io.github.uni404x64.synthkit404.engine.ResultNotifier
import io.github.uni404x64.synthkit404.ui.Nav
import io.github.uni404x64.synthkit404.ui.Shell
import io.github.uni404x64.synthkit404.ui.Tab

class MainActivity : ComponentActivity() {
    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* optional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Render and download progress shows in a notification (Android 13+ asks).
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        openResultIfAsked(intent)
        setContent { Shell() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openResultIfAsked(intent)
    }

    override fun onStart() {
        super.onStart()
        ResultNotifier.clear(this)   // the result card is on screen now
    }

    /** A tap on "Your track is ready" lands on Create, where the result card sits. */
    private fun openResultIfAsked(intent: Intent?) {
        if (intent?.getBooleanExtra(ResultNotifier.EXTRA_OPEN_RESULT, false) == true) {
            Nav.tab = Tab.CREATE
            intent.removeExtra(ResultNotifier.EXTRA_OPEN_RESULT)
        }
    }
}

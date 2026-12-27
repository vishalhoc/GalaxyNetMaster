package com.galaxynetmaster

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import android.widget.Toast
import com.galaxynetmaster.service.MasterForegroundService
import com.galaxynetmaster.ui.theme.GalaxyNetMasterTheme
import com.galaxynetmaster.ui.GalaxyNetMasterApp

class MainActivity : ComponentActivity() {
    private var pendingMonitorStart = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!pendingMonitorStart) return@registerForActivityResult
        pendingMonitorStart = false
        if (granted) {
            showMonitorStartResult(MasterForegroundService.start(this))
        } else {
            Toast.makeText(this, "Allow notifications to enable the background monitor", Toast.LENGTH_LONG).show()
        }
    }

    override fun onStart() {
        super.onStart()
        if (MasterForegroundService.isMonitorEnabled(this) &&
            !MasterForegroundService.hasNotificationPermission(this)
        ) {
            MasterForegroundService.stop(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GalaxyNetMasterTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    GalaxyNetMasterApp(onBackgroundMonitorToggle = ::setBackgroundMonitorEnabled)
                }
            }
        }
    }

    private fun setBackgroundMonitorEnabled(enabled: Boolean) {
        if (!enabled) {
            pendingMonitorStart = false
            MasterForegroundService.stop(this)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            if (!pendingMonitorStart) {
                pendingMonitorStart = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            return
        }
        showMonitorStartResult(MasterForegroundService.start(this))
    }

    private fun showMonitorStartResult(started: Boolean) {
        Toast.makeText(
            this,
            if (started) "Silent background monitor enabled" else "Could not start the background monitor",
            Toast.LENGTH_SHORT
        ).show()
    }
}

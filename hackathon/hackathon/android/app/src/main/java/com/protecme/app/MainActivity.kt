package com.protecme.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.protecme.app.model.Mode
import com.protecme.app.service.PowerButtonService
import com.protecme.app.state.AppViewModel
import com.protecme.app.ui.dashboard.DashboardScreen
import com.protecme.app.ui.onboarding.OnboardingScreen
import com.protecme.app.ui.theme.BgDark
import com.protecme.app.ui.theme.ProtecMeTheme

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* result ignored */ }

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) maybeStartVoice()
        }

    private val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { /* result ignored */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        showWhenLockedIfSos(intent)
        requestNotificationPermission()
        requestMicPermissionIfNeeded()
        requestLocationPermissionIfNeeded()
        maybeAskDisableBatteryOptimization()
        handleSosIntent(intent)

        setContent {
            ProtecMeTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDark) {
                    Box(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
                        val registered = vm.user.registered

                        // Start / keep background power-button protection alive while registered.
                        LaunchedEffect(registered) {
                            if (registered && vm.user.background) {
                                try {
                                    PowerButtonService.start(this@MainActivity)
                                } catch (_: Exception) {
                                    // Protection is best-effort; never block the UI.
                                }
                            }
                            if (registered) requestMicPermissionIfNeeded()
                        }

                        if (!registered) {
                            OnboardingScreen(vm)
                        } else {
                            DashboardScreen(vm)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showWhenLockedIfSos(intent)
        handleSosIntent(intent)
    }

    /** Trigger the SOS countdown when launched by the power-button or voice service. */
    private fun handleSosIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(PowerButtonService.EXTRA_TRIGGER_SOS, false) == true) {
            val clicks = intent.getIntExtra(PowerButtonService.EXTRA_CLICKS, 5)
            intent.removeExtra(PowerButtonService.EXTRA_TRIGGER_SOS)
            if (vm.user.registered) {
                if (clicks == 0) vm.triggerVoiceCodeMock() else vm.triggerHardwareSos(clicks)
            }
        }
    }

    /** Show the alert over the lock screen and wake the display for a hardware SOS. */
    private fun showWhenLockedIfSos(intent: Intent?) {
        if (intent?.getBooleanExtra(PowerButtonService.EXTRA_TRIGGER_SOS, false) != true) return
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** Ask for microphone access (needed for voice-code detection) and start listening if appropriate. */
    private fun requestMicPermissionIfNeeded() {
        if (!vm.user.registered || !vm.user.microphone) return
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) maybeStartVoice() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    /** Ask for location access on first launch — required for live SOS location pings. */
    private fun requestLocationPermissionIfNeeded() {
        val fine = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    /**
     * Ask the user (once) to exempt ProtecMe from battery optimization so the live-tracking
     * foreground service keeps pinging the backend even with the screen off.
     */
    private fun maybeAskDisableBatteryOptimization() {
        try {
            val prefs = getSharedPreferences("protecme", MODE_PRIVATE)
            if (prefs.getBoolean("batteryOptAsked", false)) return
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (pm.isIgnoringBatteryOptimizations(packageName)) return
            prefs.edit().putBoolean("batteryOptAsked", true).apply()
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            // Best-effort only; never block the UI if the OEM lacks this screen.
        }
    }

    /** Start background voice-code listening when in Active mode with mic permission granted. */
    private fun maybeStartVoice() {
        if (!vm.user.registered || !vm.user.microphone || vm.mode != Mode.ACTIVE) return
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            try {
                PowerButtonService.startVoice(this)
            } catch (_: Exception) {
            }
        }
    }
}

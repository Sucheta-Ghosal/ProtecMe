package com.protecme.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.protecme.app.MainActivity
import com.protecme.app.R
import com.protecme.app.data.ProtecMeApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

/**
 * Foreground service that detects rapid power-button presses.
 *
 * Android never delivers KEYCODE_POWER to apps, but every power-button press while the
 * device is locked/idle toggles the screen, firing ACTION_SCREEN_ON / ACTION_SCREEN_OFF.
 * Counting those toggles inside a short window is the standard way safety apps infer
 * "pressed the power button N times".
 *
 *  - NORMAL mode -> 5 presses
 *  - ACTIVE mode -> 3 presses
 *
 * The current mode is read from SharedPreferences (written by AppViewModel).
 */
class PowerButtonService : Service() {

    private val pressTimes = ArrayDeque<Long>()
    private var voiceDetector: VoiceCodeDetector? = null
    private val uploadScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF -> onPowerToggle()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        try {
            createChannels()
            startAsForeground()
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            // RECEIVER_NOT_EXPORTED still receives protected system broadcasts (screen on/off)
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (e: Exception) {
            // Never let a background-protection failure crash or black-out the app.
            Log.e("PowerButtonService", "Failed to start foreground protection", e)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_VOICE -> startVoice()
            ACTION_STOP_VOICE -> stopVoice()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        stopVoice()
        try { uploadScope.cancel() } catch (_: Exception) {}
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
    }

    private fun onPowerToggle() {
        val now = SystemClock.elapsedRealtime()
        pressTimes.addLast(now)
        while (pressTimes.isNotEmpty() && now - pressTimes.first() > WINDOW_MS) {
            pressTimes.removeFirst()
        }

        val prefs = getSharedPreferences("protecme", Context.MODE_PRIVATE)
        val mode = prefs.getString("currentMode", "NORMAL") ?: "NORMAL"
        val threshold = if (mode == "ACTIVE") 3 else 5

        if (pressTimes.size >= threshold) {
            pressTimes.clear()
            fireSos(threshold)
        }
    }

    private fun fireSos(clicks: Int) {
        vibrate()

        val activityIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_TRIGGER_SOS, true)
            putExtra(EXTRA_CLICKS, clicks)
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val fullScreenPi = PendingIntent.getActivity(this, 1001, activityIntent, piFlags)

        val alert = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("ProtecMe Emergency")
            .setContentText("Power-button SOS pattern detected — opening alert")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setFullScreenIntent(fullScreenPi, true)
            .build()

        try {
            NotificationManagerCompat.from(this).notify(ALERT_NOTIF_ID, alert)
        } catch (_: SecurityException) {
        }

        // When the app is in the foreground this brings the SOS screen up immediately.
        try {
            startActivity(activityIntent)
        } catch (_: Exception) {
        }
    }

    private fun startAsForeground() {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(FG_NOTIF_ID, buildFgNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(FG_NOTIF_ID, buildFgNotification())
        }
    }

    private fun buildFgNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, FG_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("ProtecMe protection active")
            .setContentText("Monitoring power button and voice code for emergencies")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    /** Switch the foreground-service type to include microphone while voice detection runs. */
    private fun updateForegroundType(includeMic: Boolean) {
        if (Build.VERSION.SDK_INT < 34) return
        val type = if (includeMic) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        }
        try {
            startForeground(FG_NOTIF_ID, buildFgNotification(), type)
        } catch (e: Exception) {
            Log.e("PowerButtonService", "updateForegroundType failed", e)
        }
    }

    private fun startVoice() {
        if (voiceDetector != null) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.w("PowerButtonService", "RECORD_AUDIO not granted; voice code disabled")
            return
        }
        val prefs = getSharedPreferences("protecme", Context.MODE_PRIVATE)
        val phrase = prefs.getString("voiceCode", "Blue Lotus") ?: "Blue Lotus"
        updateForegroundType(includeMic = true)
        val detector = VoiceCodeDetector(applicationContext)
        voiceDetector = detector
        detector.start(
            phrase = phrase,
            onDetected = { fireSos(0) },
            onLog = { msg -> Log.i("VoiceCode", msg) },
            onChunk = { file -> uploadEvidenceChunk(file) }
        )
    }

    /**
     * Uploads one finished 10s WAV evidence chunk to the backend, tagged with the registered
     * userId (Active-Mode session audio is linked to the user, not an incident). Runs here in the
     * foreground service so it keeps working in the background / screen off.
     */
    private fun uploadEvidenceChunk(file: File) {
        val prefs = getSharedPreferences("protecme", Context.MODE_PRIVATE)
        val userId = prefs.getString("apiUserId", "") ?: ""
        val serverUrl = prefs.getString("serverUrl", "") ?: ""
        if (userId.isEmpty() || serverUrl.isEmpty()) {
            file.delete() // not registered / no backend configured yet
            return
        }
        // If an SOS incident is currently active, tag the audio to that incident so investigators
        // can retrieve it by incidentId. With no active incident it stays linked to the user only.
        val incidentId = prefs.getString("activeIncidentId", "") ?: ""
        val api = ProtecMeApi { serverUrl }
        uploadScope.launch {
            try {
                api.uploadEvidence(
                    incidentId = incidentId,
                    userId = userId,
                    file = file,
                    contentType = "audio/wav"
                )
            } catch (_: Exception) {
            } finally {
                file.delete()
            }
        }
    }

    private fun stopVoice() {
        voiceDetector?.stop()
        voiceDetector = null
        updateForegroundType(includeMic = false)
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(FG_CHANNEL_ID, "Protection Service", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Keeps ProtecMe watching the power button in the background"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL_ID, "Emergency Alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Full-screen SOS alerts triggered by the power button"
                enableVibration(true)
            }
        )
    }

    private fun vibrate() {
        try {
            val effect = VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE)
            if (Build.VERSION.SDK_INT >= 31) {
                val manager = getSystemService(VibratorManager::class.java)
                manager.defaultVibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                val vibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator
                vibrator.vibrate(effect)
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        const val FG_CHANNEL_ID = "protecme_fg"
        const val ALERT_CHANNEL_ID = "protecme_alert"
        const val FG_NOTIF_ID = 1
        const val ALERT_NOTIF_ID = 2
        const val WINDOW_MS = 5000L

        const val EXTRA_TRIGGER_SOS = "trigger_sos"
        const val EXTRA_CLICKS = "clicks"

        const val ACTION_START_VOICE = "com.protecme.app.START_VOICE"
        const val ACTION_STOP_VOICE = "com.protecme.app.STOP_VOICE"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, PowerButtonService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PowerButtonService::class.java))
        }

        fun startVoice(context: Context) {
            val i = Intent(context, PowerButtonService::class.java).setAction(ACTION_START_VOICE)
            ContextCompat.startForegroundService(context, i)
        }

        fun stopVoice(context: Context) {
            val i = Intent(context, PowerButtonService::class.java).setAction(ACTION_STOP_VOICE)
            ContextCompat.startForegroundService(context, i)
        }
    }
}

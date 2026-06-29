package com.protecme.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.protecme.app.MainActivity
import com.protecme.app.R
import com.protecme.app.data.ProtecMeApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Live-tracking foreground service for an ACTIVE SOS incident.
 *
 * Live tracking is part of the SOS flow — there is no separate "start tracking" call. Once
 * [com.protecme.app.state.AppViewModel] receives an incidentId back from POST /api/sos/trigger it
 * starts this service, which then:
 *
 *  1. Shows a persistent notification (required for a location foreground service).
 *  2. Requests a fresh high-accuracy GPS fix from [FusedLocationProviderClient] every 15 s.
 *  3. POSTs each fix to /api/location/ping with battery + speed + accuracy.
 *  4. Stops itself (and clears the notification) the moment the backend replies with HTTP 410
 *     OR a JSON body containing "continue": false.
 *
 * incidentId arrives via the start Intent; userId + serverUrl are read from the shared
 * "protecme" SharedPreferences (same store AppViewModel writes to).
 */
class LocationTrackingService : Service() {

    private lateinit var fused: FusedLocationProviderClient
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var incidentId: String = ""
    private var userId: String = ""
    private var serverUrl: String = DEFAULT_BASE_URL
    private var api: ProtecMeApi? = null

    @Volatile private var updatesActive = false
    @Volatile private var stopping = false

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            sendPing(loc)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        fused = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getStringExtra(EXTRA_INCIDENT_ID)?.trim()?.let { if (it.isNotEmpty()) incidentId = it }

        val prefs = getSharedPreferences("protecme", Context.MODE_PRIVATE)
        userId = prefs.getString("apiUserId", "") ?: ""
        serverUrl = prefs.getString("serverUrl", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_BASE_URL
        api = ProtecMeApi { serverUrl }

        // Without an incident + user there is nothing to track.
        if (incidentId.isEmpty() || userId.isEmpty()) {
            Log.w(TAG, "Missing incidentId/userId; not starting tracking")
            stopSelf()
            return START_NOT_STICKY
        }

        startAsForeground()
        startLocationUpdates()
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        try { fused.removeLocationUpdates(locationCallback) } catch (_: Exception) {}
        try { scope.cancel() } catch (_: Exception) {}
    }

    // --- Location updates -----------------------------------------------------

    private fun startLocationUpdates() {
        if (updatesActive) return
        if (!hasLocationPermission()) {
            Log.w(TAG, "Location permission not granted; cannot send pings")
            stopTracking()
            return
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVAL_MS)
            .setMinUpdateIntervalMillis(INTERVAL_MS)
            .build()
        try {
            fused.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            updatesActive = true
        } catch (e: SecurityException) {
            Log.e(TAG, "requestLocationUpdates failed", e)
            stopTracking()
        }
    }

    private fun sendPing(loc: Location) {
        if (stopping) return
        val apiRef = api ?: return

        val bm = getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val batteryPercent = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val isCharging = bm?.isCharging ?: false
        val speedKmh = if (loc.hasSpeed()) loc.speed * 3.6 else 0.0
        val accuracyMeters = if (loc.hasAccuracy()) loc.accuracy.toDouble() else 0.0

        val body = JSONObject()
            .put("incidentId", incidentId)
            .put("userId", userId)
            .put("latitude", loc.latitude)
            .put("longitude", loc.longitude)
            .put("accuracyMeters", accuracyMeters)
            .put("speedKmh", speedKmh)
            .put("batteryPercent", batteryPercent)
            .put("isCharging", isCharging)
            .put("source", "GPS")

        scope.launch {
            val r = apiRef.locationPing(body)
            // Backend tells us to stop with HTTP 410 OR a body of { "continue": false }.
            val shouldStop = r.code == 410 || bodySaysStop(r.body)
            if (shouldStop) {
                Log.i(TAG, "Backend signalled stop (code=${r.code}); ending live tracking")
                withContext(Dispatchers.Main) { stopTracking() }
            } else {
                Log.i(TAG, "Ping sent | incident=$incidentId code=${r.code} battery=$batteryPercent%")
            }
        }
    }

    private fun bodySaysStop(body: String): Boolean = try {
        val o = JSONObject(body)
        o.has("continue") && !o.optBoolean("continue", true)
    } catch (_: Exception) {
        false
    }

    private fun stopTracking() {
        if (stopping) return
        stopping = true
        try { fused.removeLocationUpdates(locationCallback) } catch (_: Exception) {}
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    // --- Foreground notification ---------------------------------------------

    private fun startAsForeground() {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIF_ID, buildNotification())
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("ProtecMe live tracking")
            .setContentText("Sharing your live location with responders")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Live Location Tracking", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Streams your location to responders during an active SOS"
            }
        )
    }

    companion object {
        private const val TAG = "LocationTracking"
        const val CHANNEL_ID = "protecme_tracking"
        const val NOTIF_ID = 3
        const val EXTRA_INCIDENT_ID = "incident_id"
        const val INTERVAL_MS = 15_000L
        const val DEFAULT_BASE_URL = "http://10.0.2.2:7071/api"

        fun start(context: Context, incidentId: String) {
            val i = Intent(context, LocationTrackingService::class.java)
                .putExtra(EXTRA_INCIDENT_ID, incidentId)
            ContextCompat.startForegroundService(context, i)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LocationTrackingService::class.java))
        }
    }
}

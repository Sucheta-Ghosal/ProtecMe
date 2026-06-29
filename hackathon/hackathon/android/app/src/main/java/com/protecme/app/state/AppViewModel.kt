package com.protecme.app.state

import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.protecme.app.model.EvidenceItem
import com.protecme.app.model.Guardian
import com.protecme.app.model.Incident
import com.protecme.app.model.LogEntry
import com.protecme.app.model.Mode
import com.protecme.app.model.SosState
import com.protecme.app.model.UserState
import com.protecme.app.data.ProtecMeApi
import com.protecme.app.service.EvidenceRecorder
import com.protecme.app.service.LocationTrackingService
import com.protecme.app.service.PowerButtonService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.random.Random

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("protecme", Context.MODE_PRIVATE)

    // --- Observable state (mirrors App.jsx useState) ---
    var user by mutableStateOf(UserState())
        private set
    var mode by mutableStateOf(Mode.NORMAL)
        private set
    var sosState by mutableStateOf(SosState.IDLE)
        private set
    var countdown by mutableStateOf(10)
        private set
    var normalToActiveOnFiveClicks by mutableStateOf(true)
        private set

    // Transient one-shot message (mirrors window.alert in the web simulator)
    var transientMessage by mutableStateOf<String?>(null)

    // --- Backend (women safety/backend Azure Functions) integration ---
    var serverUrl by mutableStateOf(DEFAULT_BASE_URL)
        private set
    var backendStatus by mutableStateOf("Not checked")
        private set
    private var apiUserId: String = ""
    private var lastIncidentId: String? = null
    private var pendingTrigger: String = "MANUAL"
    private val api = ProtecMeApi { serverUrl }

    val logs = mutableStateListOf<LogEntry>()
    val notesCount = mutableStateOf(0)               // notes are append-only & not readable back
    val incidents = mutableStateListOf<Incident>()
    val evidence = mutableStateListOf<EvidenceItem>()

    private var countdownJob: Job? = null
    private var evidenceJob: Job? = null
    private var evidenceRecorder: EvidenceRecorder? = null

    init {
        loadUser()
        loadMode()
        loadBackendConfig()
    }

    // --- Logging --------------------------------------------------------------
    fun addLog(method: String, endpoint: String, status: String = "200 OK", payload: String? = null) {
        logs.add(
            LogEntry(
                id = Random.nextLong().toString(),
                timestamp = System.currentTimeMillis(),
                method = method,
                endpoint = endpoint,
                status = status,
                payload = payload
            )
        )
    }

    // --- Beep (Web Audio API equivalent) -------------------------------------
    private fun beep(durationMs: Int = 150) {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_ALARM, 80)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, durationMs)
            viewModelScope.launch {
                delay((durationMs + 80).toLong())
                tg.release()
            }
        } catch (_: Exception) {
            // Ignore audio failures (e.g. emulator without audio)
        }
    }

    // --- Onboarding completion -----------------------------------------------
    fun register(newUser: UserState) {
        user = newUser
        saveUser()
        prefs.edit().putString("voiceCode", newUser.voiceCode).apply()
        addLog("POST", "/api/users/register", "200 OK", "registered=${newUser.idType}")
        syncRegister()
    }

    // --- Mode switching -------------------------------------------------------
    fun activateMode() {
        mode = Mode.ACTIVE
        saveMode()
        addLog("POST", "/api/mode/activate", "200 OK", "modeChangedTo=ACTIVE")
        if (user.microphone) PowerButtonService.startVoice(getApplication<Application>())
    }

    /** Called after PIN is verified by the UI. */
    fun deactivateMode() {
        mode = Mode.NORMAL
        saveMode()
        addLog("POST", "/api/mode/deactivate", "200 OK", "modeChangedTo=NORMAL")
        PowerButtonService.stopVoice(getApplication<Application>())
    }

    fun verifyPin(input: String): Boolean = input == user.pin

    // --- SOS countdown lifecycle ---------------------------------------------
    fun triggerSosManual() {
        val secs = if (mode == Mode.ACTIVE) 5 else 10
        startCountdown(secs, "User manually pressed visual SOS button", "MANUAL")
    }

    private fun triggerSosFromHardware(triggerType: String) {
        if (sosState != SosState.IDLE) return
        val backendType = when (triggerType) {
            "POWER_BUTTON_5_CLICKS" -> "POWER_5"
            "POWER_BUTTON_3_CLICKS" -> "POWER_3"
            "MOCK_VOICE_CODE", "VOICE_CODE" -> "VOICE_CODE"
            else -> "MANUAL"
        }
        val secs = if (mode == Mode.ACTIVE) 5 else 10
        startCountdown(secs, "Hardware Event Trigger: $triggerType", backendType)
    }

    private fun startCountdown(secs: Int, reason: String, triggerType: String) {
        pendingTrigger = triggerType
        countdown = secs
        sosState = SosState.COUNTDOWN
        addLog("POST", "/api/sos/trigger", "202 Accepted", "reason=$reason; mode=$mode; timer=${secs}s")
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            beep(200)
            while (countdown > 0) {
                delay(1000)
                countdown -= 1
                if (countdown > 0) beep(150)
            }
            dispatchSos()
        }
    }

    fun cancelSos() {
        countdownJob?.cancel()
        sosState = SosState.IDLE
        addLog("POST", "/api/sos/cancel", "200 OK", "SOS Countdown Cancelled by User using PIN")
    }

    private fun dispatchSos() {
        val incId = "inc_sos_" + Random.nextInt(100000)
        incidents.add(
            Incident(
                id = incId,
                mode = mode,
                triggeredBy = if (mode == Mode.ACTIVE) "VOICE_CODE/POWER_3" else "POWER_5",
                hasLocation = user.gps,
                reason = "Active User Emergency Dispatch",
                status = "ACTIVE",
                timestamp = System.currentTimeMillis()
            )
        )
        sosState = SosState.TRIGGERED
        addLog("POST", "/api/sos/trigger", "201 Created", "incident=$incId")

        user.guardians.forEach { g ->
            addLog("POST", "/api/sms/send", "202 Sent", "to=${g.phone}; EMERGENCY ALERT with location")
        }

        val active = mode == Mode.ACTIVE
        if (active) {
            addLog("POST", "/api/nearby/notify", "200 OK", "nearbyUsers=3; community responders notified")
            // Offline-demo fallback only. When a backend user exists we capture and upload
            // REAL microphone audio once /sos/trigger returns the incidentId (see syncTriggerSos).
            if (apiUserId.isEmpty()) startEvidenceUploads(incId)
        }

        syncTriggerSos(pendingTrigger, null, startEvidence = active)
    }

    fun resolveSos(pin: String) {
        stopEvidenceUploads()
        // Live tracking ends as soon as the emergency is resolved (the backend will also reply
        // HTTP 410 on the next ping, but stop locally now for an immediate, clean shutdown).
        LocationTrackingService.stop(getApplication<Application>())
        // Evidence is no longer tied to an active incident once it's resolved.
        prefs.edit().remove("activeIncidentId").apply()
        // Per spec: resolving an SOS returns the app to Normal Mode. Leaving Active Mode stops the
        // continuous single-mic recording + voice detection running in the foreground service.
        if (mode == Mode.ACTIVE) {
            mode = Mode.NORMAL
            saveMode()
        }
        PowerButtonService.stopVoice(getApplication<Application>())
        for (i in incidents.indices) {
            if (incidents[i].status == "ACTIVE") {
                incidents[i] = incidents[i].copy(status = "RESOLVED")
            }
        }
        sosState = SosState.IDLE
        addLog("POST", "/api/sos/resolve", "200 OK", "Emergency incident marked RESOLVED")

        val inc = lastIncidentId
        if (inc != null && apiUserId.isNotEmpty()) {
            viewModelScope.launch {
                val r = api.cancelSos(JSONObject().put("incidentId", inc).put("pin", pin))
                addLog("POST", "/api/sos/cancel", httpStatus(r), r.body.take(180))
                if (r.ok) lastIncidentId = null
            }
        }
    }

    // --- Evidence streaming (Active Mode) ------------------------------------

    /**
     * REAL evidence pipeline: records microphone audio in chunks and uploads each chunk to
     * the backend (POST /api/evidence/upload -> MongoDB GridFS), linked to the incident.
     * Voice-code detection is stopped first so MediaRecorder can take the microphone.
     */
    private fun startRealEvidenceCapture(incidentId: String) {
        val app = getApplication<Application>()
        PowerButtonService.stopVoice(app)              // release the mic from Vosk
        evidenceRecorder?.stop()
        val recorder = EvidenceRecorder(app)
        evidenceRecorder = recorder
        addLog("POST", "/api/evidence/upload", "recording", "incident=$incidentId; capturing live audio")
        viewModelScope.launch {
            delay(400)                                 // let the mic settle after Vosk stops
            recorder.start(
                chunkMs = 10_000L,
                onChunk = { file, index -> uploadEvidenceChunk(incidentId, file, index) },
                onError = { msg -> addLog("ERROR", "/api/evidence/upload", "recorder", msg) }
            )
        }
    }

    private fun uploadEvidenceChunk(incidentId: String, file: File, index: Int) {
        viewModelScope.launch {
            val sizeKb = (file.length() / 1024).coerceAtLeast(1)
            val r = api.uploadEvidence(incidentId, apiUserId, file, "audio/mp4")
            if (r.ok) {
                val evId = try { JSONObject(r.body).optString("evidenceId", "") } catch (_: Exception) { "" }
                evidence.add(EvidenceItem(file.name, "audio", "$sizeKb KB", System.currentTimeMillis()))
                addLog("POST", "/api/evidence/upload", httpStatus(r), "chunk=$index; evidenceId=$evId; ${sizeKb}KB")
            } else {
                addLog("POST", "/api/evidence/upload", httpStatus(r), "chunk=$index FAILED: ${r.body.take(160)}")
            }
            file.delete()
        }
    }

    /** Simulated evidence stream used only when no backend user is configured (offline demo). */
    private fun startEvidenceUploads(incId: String) {
        evidenceJob?.cancel()
        evidenceJob = viewModelScope.launch {
            var index = 1
            while (true) {
                delay(5000)
                evidence.add(EvidenceItem("evidence-audio-chunk-$index.mp3", "audio", "184 KB", System.currentTimeMillis()))
                evidence.add(EvidenceItem("evidence-video-chunk-$index.webm", "video", "1.2 MB", System.currentTimeMillis()))
                addLog("POST", "/api/evidence/upload-url", "201 Created SAS Token", "incident=$incId; chunk=$index")
                index++
            }
        }
    }

    private fun stopEvidenceUploads() {
        evidenceJob?.cancel()
        evidenceJob = null
        evidenceRecorder?.stop()
        evidenceRecorder = null
    }

    // --- Hardware simulator hooks --------------------------------------------
    fun triggerHardwareSos(clicks: Int) {
        if (clicks == 5) {
            if (mode == Mode.NORMAL && normalToActiveOnFiveClicks) {
                mode = Mode.ACTIVE
                saveMode()
                addLog("POST", "/api/mode/activate", "200 OK", "Power button 5x in Normal Mode, auto-elevating")
                if (user.microphone) PowerButtonService.startVoice(getApplication<Application>())
            }
            triggerSosFromHardware("POWER_BUTTON_5_CLICKS")
        } else if (clicks == 3) {
            triggerSosFromHardware("POWER_BUTTON_3_CLICKS")
        }
    }

    fun triggerShutdown() {
        val incId = "inc_shutdown_" + Random.nextInt(100000)
        incidents.add(
            Incident(incId, mode, "SHUTDOWN", user.gps, "Device Powered Off - Sudden shutdown detected.", "ACTIVE", System.currentTimeMillis())
        )
        addLog("POST", "/api/sos/trigger", "201 Created (Instant Resilience Alert)", "incident=$incId")
        addLog("POST", "/api/nearby/notify", "202 Accepted", "Resilient safety alert dispatched to guardians and police.")
        beep(500)
        transientMessage = "Simulator: Device powered off. Resilient warning SMS dispatched to guardians."
        syncTriggerSos("SHUTDOWN", "SWITCHED_OFF_WITH_BATTERY")
    }

    fun triggerSimDeactivation() {
        val incId = "inc_sim_" + Random.nextInt(100000)
        incidents.add(
            Incident(incId, mode, "SIM_DEACTIVATION", user.gps, "Carrier SIM Card removed or deactivated.", "ACTIVE", System.currentTimeMillis())
        )
        addLog("POST", "/api/sos/trigger", "201 Created (Instant SIM Alert)", "incident=$incId")
        beep(500)
        transientMessage = "Simulator: SIM Card removed. Emergency alert dispatched to police and guardians."
        syncTriggerSos("SIM_DEACTIVATION", "SIM_REMOVED")
    }

    fun triggerVoiceCodeMock() {
        if (mode == Mode.ACTIVE) {
            addLog("SUCCESS", "Voice Code Simulation: \"${user.voiceCode}\" triggered manually.")
            triggerSosFromHardware("MOCK_VOICE_CODE")
        }
    }

    // --- Notes (append-only) --------------------------------------------------
    fun submitNote(text: String) {
        notesCount.value += 1
        addLog("POST", "/api/notes/append", "201 Created", "encrypted append-only note; visibleToUser=false")
        if (apiUserId.isNotEmpty()) {
            viewModelScope.launch {
                val r = api.appendNote(
                    JSONObject()
                        .put("userId", apiUserId)
                        .put("noteText", text)
                        .put("deviceId", "android")
                        .put("appVersion", "1.0")
                )
                addLog("POST", "/api/notes/append", httpStatus(r), r.body.take(180))
            }
        }
    }

    // --- Backend sync helpers -------------------------------------------------
    fun updateServerUrl(url: String) {
        val normalized = normalizeBaseUrl(url)
        serverUrl = normalized
        prefs.edit().putString("serverUrl", normalized).apply()
    }

    /**
     * Makes a user-typed address usable on a real device. Accepts forms like
     * "192.168.1.5:7071", "http://192.168.1.5:7071" or one already ending in "/api"
     * and always returns a clean "http(s)://host:port/api" base URL.
     */
    private fun normalizeBaseUrl(input: String): String {
        var s = input.trim()
        if (s.isEmpty()) return DEFAULT_BASE_URL
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
        s = s.trimEnd('/')
        if (!s.endsWith("/api")) s = "$s/api"
        return s
    }

    fun testConnection() {
        backendStatus = "Checking..."
        viewModelScope.launch {
            val r = api.health()
            backendStatus = if (r.ok) "Connected" else "Offline (${if (r.code > 0) r.code.toString() else "no route"})"
            addLog("GET", "/api/health", httpStatus(r), r.body.take(180))
        }
    }

    fun syncRegister() {
        if (!user.registered) return
        if (apiUserId.isEmpty()) {
            apiUserId = "protecme_" + Random.nextInt(10_000_000, 99_999_999)
            prefs.edit().putString("apiUserId", apiUserId).apply()
        }
        viewModelScope.launch {
            val guardians = JSONArray()
            user.guardians.forEachIndexed { i, g ->
                guardians.put(
                    JSONObject()
                        .put("name", g.name)
                        .put("phone", g.phone)
                        .put("relationship", g.relationship)
                        .put("priority", i + 1)
                )
            }
            val body = JSONObject()
                .put("userId", apiUserId)
                .put("phone", user.phone)
                .put("identityType", user.idType)
                .put("identityNumber", user.idNumber)
                .put("pin", user.pin)
                .put("voiceCode", user.voiceCode)
                .put("guardians", guardians)
            val r = api.registerUser(body)
            if (r.ok) backendStatus = "Connected"
            addLog("POST", "/api/users/register", httpStatus(r), if (r.ok) "userId=$apiUserId" else r.body.take(180))
        }
    }

    private fun syncTriggerSos(triggerType: String, reason: String?, startEvidence: Boolean = false) {
        if (apiUserId.isEmpty()) return
        viewModelScope.launch {
            val body = JSONObject()
                .put("userId", apiUserId)
                .put("triggerType", triggerType)
                .put("location", if (user.gps) "12.9716,77.5946" else "0,0")
                .put("mode", mode.name)
            if (reason != null) body.put("reason", reason)
            val r = api.triggerSos(body)
            if (r.ok) {
                backendStatus = "Connected"
                try {
                    val id = JSONObject(r.body).optString("incidentId", "")
                    if (id.isNotEmpty()) {
                        lastIncidentId = id
                        // Persist the active incident id so the already-running evidence pipeline
                        // (PowerButtonService voice-session uploads) tags each audio chunk to THIS
                        // incident, making it retrievable by investigators (GetEvidenceForIncidentAsync).
                        prefs.edit().putString("activeIncidentId", id).apply()
                        // Recording runs continuously in the foreground service while in Active Mode
                        // (single-mic engine), so we do NOT start a second recorder here.
                        // Live location tracking is part of the SOS flow (one trigger, then a ping
                        // loop): start the foreground service that pings /api/location/ping every 15s.
                        if (user.gps) {
                            LocationTrackingService.start(getApplication<Application>(), id)
                            addLog("POST", "/api/location/ping", "started", "incident=$id; live tracking every 15s")
                        }
                    }
                } catch (_: Exception) {
                }
            }
            addLog("POST", "/api/sos/trigger", httpStatus(r), if (r.ok) "incident=$lastIncidentId" else r.body.take(180))
        }
    }

    private fun httpStatus(r: ProtecMeApi.Result): String = if (r.code > 0) r.code.toString() else "ERR"

    private fun loadBackendConfig() {
        serverUrl = prefs.getString("serverUrl", DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL
        apiUserId = prefs.getString("apiUserId", "") ?: ""
    }

    companion object {
        const val DEFAULT_BASE_URL = "http://10.0.2.2:7071/api"
    }

    // --- Settings -------------------------------------------------------------
    fun changeVoiceCode(code: String) {
        user = user.copy(voiceCode = code)
        saveUser()
        prefs.edit().putString("voiceCode", code).apply()
        addLog("POST", "/api/users/select-voice-code", "200 OK", "selectedVoiceCode=$code")
        if (mode == Mode.ACTIVE && user.microphone) {
            PowerButtonService.stopVoice(getApplication<Application>())
            PowerButtonService.startVoice(getApplication<Application>())
        }
    }

    fun updatePin(newPin: String) {
        user = user.copy(pin = newPin)
        saveUser()
        addLog("POST", "/api/users/set-pin", "200 OK", "operation=Update PIN; status=Success")
    }

    fun setGps(enabled: Boolean) {
        user = user.copy(gps = enabled)
        saveUser()
    }

    fun setFiveClick(enabled: Boolean) {
        normalToActiveOnFiveClicks = enabled
    }

    fun resetAll() {
        countdownJob?.cancel()
        stopEvidenceUploads()
        try {
            PowerButtonService.stop(getApplication<Application>())
        } catch (_: Exception) {
        }
        try {
            LocationTrackingService.stop(getApplication<Application>())
        } catch (_: Exception) {
        }
        prefs.edit().clear().apply()
        user = UserState()
        mode = Mode.NORMAL
        sosState = SosState.IDLE
        evidence.clear()
        incidents.clear()
        logs.clear()
        notesCount.value = 0
        apiUserId = ""
        lastIncidentId = null
        backendStatus = "Not checked"
        serverUrl = DEFAULT_BASE_URL
        addLog("INFO", "LocalStorage cleared. Switched back to onboarding screen.")
    }

    private fun loadMode() {
        mode = if (prefs.getString("currentMode", "NORMAL") == "ACTIVE") Mode.ACTIVE else Mode.NORMAL
    }

    private fun saveMode() {
        prefs.edit().putString("currentMode", mode.name).apply()
    }

    // --- Persistence (SharedPreferences via org.json) ------------------------
    private fun saveUser() {
        if (!user.registered) {
            prefs.edit().remove("user").apply()
            return
        }
        val arr = JSONArray()
        user.guardians.forEach { g ->
            arr.put(
                JSONObject()
                    .put("id", g.id)
                    .put("name", g.name)
                    .put("phone", g.phone)
                    .put("relationship", g.relationship)
            )
        }
        val json = JSONObject()
            .put("registered", user.registered)
            .put("idType", user.idType)
            .put("idNumber", user.idNumber)
            .put("idHash", user.idHash)
            .put("phone", user.phone)
            .put("pin", user.pin)
            .put("voiceCode", user.voiceCode)
            .put("gps", user.gps)
            .put("microphone", user.microphone)
            .put("camera", user.camera)
            .put("sms", user.sms)
            .put("background", user.background)
            .put("guardians", arr)
        prefs.edit().putString("user", json.toString()).apply()
    }

    private fun loadUser() {
        val raw = prefs.getString("user", null) ?: return
        try {
            val json = JSONObject(raw)
            val arr = json.optJSONArray("guardians") ?: JSONArray()
            val guardians = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(Guardian(o.getString("id"), o.getString("name"), o.getString("phone"), o.getString("relationship")))
                }
            }
            user = UserState(
                registered = json.optBoolean("registered", false),
                idType = json.optString("idType", ""),
                idNumber = json.optString("idNumber", ""),
                idHash = json.optString("idHash", ""),
                phone = json.optString("phone", ""),
                pin = json.optString("pin", ""),
                guardians = guardians,
                voiceCode = json.optString("voiceCode", "Blue Lotus"),
                gps = json.optBoolean("gps", true),
                microphone = json.optBoolean("microphone", true),
                camera = json.optBoolean("camera", true),
                sms = json.optBoolean("sms", true),
                background = json.optBoolean("background", true)
            )
        } catch (_: Exception) {
            // Corrupt data -> ignore and start fresh
        }
    }
}

package com.protecme.app.model

// Mirrors the React app state shapes (App.jsx / Onboarding.jsx / Dashboard.jsx)

enum class Mode { NORMAL, ACTIVE }

enum class SosState { IDLE, COUNTDOWN, TRIGGERED }

data class Guardian(
    val id: String,
    val name: String,
    val phone: String,
    val relationship: String
)

data class UserState(
    val registered: Boolean = false,
    val idType: String = "",
    val idNumber: String = "",
    val idHash: String = "",
    val phone: String = "",
    val pin: String = "",
    val guardians: List<Guardian> = emptyList(),
    val voiceCode: String = "Blue Lotus",
    val gps: Boolean = true,
    val microphone: Boolean = true,
    val camera: Boolean = true,
    val sms: Boolean = true,
    val background: Boolean = true
)

data class LogEntry(
    val id: String,
    val timestamp: Long,
    val method: String,
    val endpoint: String,
    val status: String,
    val payload: String?
)

data class Incident(
    val id: String,
    val mode: Mode,
    val triggeredBy: String,
    val hasLocation: Boolean,
    val reason: String,
    var status: String,
    val timestamp: Long
)

data class EvidenceItem(
    val name: String,
    val type: String,
    val size: String,
    val timestamp: Long
)

val VOICE_CODES = listOf(
    "Delta Alert",
    "Nova Shield",
    "Alpha Guard",
    "Echo Signal",
    "Sigma Alert",
    "Orion Guard",
    "Quantum Safe",
    "Vector Alert",
    "Titan Signal",
    "Blue Lotus"
)

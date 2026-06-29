package com.protecme.app.ui.dashboard

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.protecme.app.model.Mode
import com.protecme.app.model.SosState
import com.protecme.app.model.VOICE_CODES
import com.protecme.app.state.AppViewModel
import com.protecme.app.ui.components.AppIcons
import com.protecme.app.ui.components.GlassCard
import com.protecme.app.ui.components.NeonButton
import com.protecme.app.ui.components.OutlineButton
import com.protecme.app.ui.components.PinDots
import com.protecme.app.ui.components.PinKeypad
import com.protecme.app.ui.components.PmSwitch
import com.protecme.app.ui.components.SelectableChip
import com.protecme.app.ui.onboarding.FlowChips
import com.protecme.app.ui.simulator.SimulatorSheet
import com.protecme.app.ui.theme.BgDark
import com.protecme.app.ui.theme.BorderGlass
import com.protecme.app.ui.theme.ColorBlue
import com.protecme.app.ui.theme.ColorGreen
import com.protecme.app.ui.theme.ColorGreenDeep
import com.protecme.app.ui.theme.ColorGreenGlow
import com.protecme.app.ui.theme.ColorPrimary
import com.protecme.app.ui.theme.ColorPrimaryGlow
import com.protecme.app.ui.theme.ColorRed
import com.protecme.app.ui.theme.ColorRedDeep
import com.protecme.app.ui.theme.TextMuted
import com.protecme.app.ui.theme.TextPrimary
import com.protecme.app.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PinPrompt(
    val isOpen: Boolean = false,
    val action: String = "",
    val input: String = "",
    val error: String = ""
)

@Composable
fun DashboardScreen(vm: AppViewModel) {
    var activeTab by remember { mutableStateOf("home") }
    var pinPrompt by remember { mutableStateOf(PinPrompt()) }
    var showSimulator by remember { mutableStateOf(false) }

    val mode = vm.mode
    val sosState = vm.sosState

    fun submitPin(action: String) {
        pinPrompt = PinPrompt(isOpen = true, action = action)
    }

    fun handlePinDigit(d: String) {
        if (pinPrompt.input.length >= 4) return
        val next = pinPrompt.input + d
        pinPrompt = pinPrompt.copy(input = next, error = "")
        if (next.length == 4) {
            if (vm.verifyPin(next)) {
                when (pinPrompt.action) {
                    "cancel_sos" -> vm.cancelSos()
                    "resolve_sos" -> vm.resolveSos(next)
                    "disable_active_mode" -> vm.deactivateMode()
                }
                pinPrompt = PinPrompt()
            } else {
                pinPrompt = pinPrompt.copy(input = "", error = "Incorrect PIN. Try again.")
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(BgDark)) {
        Column(modifier = Modifier.fillMaxSize()) {
            StatusBar()
            ScreenHeader(mode = mode)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                when {
                    activeTab == "home" && sosState == SosState.IDLE -> HomeTab(vm, mode, onActivate = { vm.activateMode() }, onDeactivate = { submitPin("disable_active_mode") })
                    activeTab == "notes" -> NotesTab(vm)
                    activeTab == "guardians" -> GuardiansTab(vm)
                    activeTab == "settings" -> SettingsTab(vm)
                }
            }

            if (sosState == SosState.IDLE) {
                BottomNav(activeTab = activeTab, onSelect = { activeTab = it })
            }
        }

        // Overlays
        if (sosState == SosState.COUNTDOWN) {
            CountdownOverlay(countdown = vm.countdown, totalSecs = if (mode == Mode.ACTIVE) 5 else 10, onCancel = { submitPin("cancel_sos") })
        }
        if (sosState == SosState.TRIGGERED) {
            TriggeredOverlay(vm = vm, mode = mode, onResolve = { submitPin("resolve_sos") })
        }
        if (pinPrompt.isOpen) {
            PinPromptOverlay(
                filled = pinPrompt.input.length,
                error = pinPrompt.error,
                onDigit = ::handlePinDigit,
                onClear = { pinPrompt = pinPrompt.copy(input = "", error = "") },
                onBackspace = { pinPrompt = pinPrompt.copy(input = pinPrompt.input.dropLast(1), error = "") },
                onCancel = { pinPrompt = PinPrompt() }
            )
        }

        // Floating simulator button (mirrors web console-toggle-btn) — hidden during SOS overlays
        if (sosState == SosState.IDLE && !pinPrompt.isOpen) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 80.dp)
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(ColorPrimary, ColorBlue)))
                    .clickable { showSimulator = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(AppIcons.Bolt, contentDescription = "Simulator", tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }

        // Transient message (mirrors window.alert)
        vm.transientMessage?.let { msg ->
            LaunchedEffect(msg) {
                kotlinx.coroutines.delay(3500)
                vm.transientMessage = null
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 90.dp, start = 20.dp, end = 20.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xEE111827))
                    .border(1.dp, BorderGlass, RoundedCornerShape(10.dp))
                    .padding(14.dp)
            ) {
                Text(msg, color = TextPrimary, fontSize = 13.sp)
            }
        }
    }

    if (showSimulator) {
        SimulatorSheet(vm = vm, onDismiss = { showSimulator = false })
    }
}

// --- Top chrome ----------------------------------------------------------

@Composable
private fun StatusBar() {
    var time by remember { mutableStateOf(currentTime()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = currentTime()
            kotlinx.coroutines.delay(30000)
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(time, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Signal, null, tint = TextPrimary, modifier = Modifier.size(14.dp))
            Icon(AppIcons.Wifi, null, tint = TextPrimary, modifier = Modifier.size(14.dp))
            Icon(AppIcons.Battery, null, tint = TextPrimary, modifier = Modifier.size(16.dp))
        }
    }
}

private fun currentTime(): String = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())

@Composable
private fun ScreenHeader(mode: Mode) {
    val accent = if (mode == Mode.ACTIVE) ColorPrimary else ColorGreen
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x4D0F1326))
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(AppIcons.Shield, null, tint = accent, modifier = Modifier.size(20.dp))
            Text("ProtecMe", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(ColorPrimaryGlow)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text("MVP", color = ColorPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Text(mode.name, color = accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

// --- Home tab ------------------------------------------------------------

@Composable
private fun HomeTab(vm: AppViewModel, mode: Mode, onActivate: () -> Unit, onDeactivate: () -> Unit) {
    // Mode toggle
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x800F172A))
            .border(1.dp, BorderGlass, RoundedCornerShape(14.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ModeButton("Normal Mode", selected = mode == Mode.NORMAL, accent = ColorGreen, modifier = Modifier.weight(1f)) {
            if (mode != Mode.NORMAL) onDeactivate()
        }
        ModeButton("Active Mode", selected = mode == Mode.ACTIVE, accent = ColorPrimary, modifier = Modifier.weight(1f)) {
            if (mode != Mode.ACTIVE) onActivate()
        }
    }

    // Info card
    GlassCard(padding = 14.dp, background = Color(0x03FFFFFF)) {
        if (mode == Mode.NORMAL) {
            Text("\uD83D\uDEE1\uFE0F Normal Mode Running in Background", color = ColorGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            Text("Standard background protection. Minimal battery usage.", color = TextSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            BulletLine("GPS Location tracking is ${if (vm.user.gps) "Enabled" else "Disabled"}")
            BulletLine("Power button 5 clicks triggers a 10s countdown alert")
            BulletLine("Resilient SMS alerts guardians if phone suddenly powers off")
        } else {
            Text("\u26A1 Active Mode (High Alert) Enabled", color = ColorPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            Text("Audio/Video/GPS components are streaming evidence to cloud storage.", color = TextSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            BulletLine("Continuous GPS, Camera and Audio recording ACTIVE")
            BulletLine("Power button 3 clicks dispatches emergency immediately")
            BulletLine("Predefined voice code detection is running")
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0x1A8B5CF6))
                    .border(1.dp, Color(0x268B5CF6), RoundedCornerShape(6.dp))
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PulsingDot(ColorPrimary)
                Text("Listening for voice code: \"${vm.user.voiceCode}\"", color = ColorPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    // SOS button
    Box(modifier = Modifier.fillMaxWidth().height(210.dp), contentAlignment = Alignment.Center) {
        SosPulse(active = mode == Mode.ACTIVE)
        val gradient = if (mode == Mode.ACTIVE) listOf(ColorRed, ColorRedDeep) else listOf(ColorGreen, ColorGreenDeep)
        Box(
            modifier = Modifier
                .size(170.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(gradient))
                .clickable { vm.triggerSosManual() },
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("SOS", color = Color.White, fontWeight = FontWeight.Black, fontSize = 36.sp)
                Text(
                    if (mode == Mode.ACTIVE) "INSTANT ALERT" else "TAP TO TRIGGER",
                    color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    Text(
        if (mode == Mode.NORMAL) "Need quick help? Press 5 times on power button to trigger alarm"
        else "Say \"${vm.user.voiceCode}\" to trigger silent SOS instantly",
        color = TextMuted, fontSize = 12.sp, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ModeButton(text: String, selected: Boolean, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.18f) else Color.Transparent)
            .then(if (selected) Modifier.border(1.dp, accent.copy(alpha = 0.3f), RoundedCornerShape(10.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (selected) accent else TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
private fun BulletLine(text: String) {
    Row(modifier = Modifier.padding(vertical = 2.dp)) {
        Text("•  ", color = TextSecondary, fontSize = 13.sp)
        Text(text, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun PulsingDot(color: Color, size: Int = 8) {
    val t = rememberInfiniteTransition(label = "dot")
    val a by t.animateFloat(
        initialValue = 0.4f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1000), RepeatMode.Reverse), label = "a"
    )
    Box(modifier = Modifier.size(size.dp).clip(CircleShape).background(color).alpha(a))
}

@Composable
private fun SosPulse(active: Boolean) {
    val t = rememberInfiniteTransition(label = "pulse")
    val scale by t.animateFloat(
        initialValue = 0.85f, targetValue = 1.3f,
        animationSpec = infiniteRepeatable(tween(if (active) 2000 else 3000), RepeatMode.Restart), label = "scale"
    )
    val alpha by t.animateFloat(
        initialValue = 0.8f, targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(if (active) 2000 else 3000), RepeatMode.Restart), label = "alpha"
    )
    Box(
        modifier = Modifier
            .size(170.dp)
            .scale(scale)
            .alpha(alpha)
            .clip(CircleShape)
            .border(4.dp, if (active) ColorRed else ColorGreen, CircleShape)
    )
}

// --- Notes tab -----------------------------------------------------------

@Composable
private fun NotesTab(vm: AppViewModel) {
    var note by remember { mutableStateOf("") }
    var success by remember { mutableStateOf(false) }

    Text("Append-Only Notes", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 19.sp)
    Text(
        "Write down any incident details or concerns (e.g. \"Feeling unsafe from a specific person\").",
        color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp
    )
    OutlinedTextField(
        value = note,
        onValueChange = { note = it },
        placeholder = { Text("Enter details here... This note cannot be viewed, updated, or deleted by anyone once submitted. It is encrypted directly for investigation support.") },
        modifier = Modifier.fillMaxWidth().height(160.dp),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
            focusedContainerColor = Color(0x990F172A), unfocusedContainerColor = Color(0x990F172A),
            cursorColor = ColorPrimary, focusedBorderColor = ColorPrimary, unfocusedBorderColor = BorderGlass,
            focusedPlaceholderColor = TextMuted, unfocusedPlaceholderColor = TextMuted
        )
    )
    if (success) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(ColorGreenGlow)
                .border(1.dp, ColorGreen, RoundedCornerShape(8.dp))
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(AppIcons.Check, null, tint = ColorGreen, modifier = Modifier.size(16.dp))
            Text("Note securely encrypted and saved to Azure Cosmos DB.", color = ColorGreen, fontSize = 13.sp)
        }
    }
    NeonButton("Encrypt & Submit Note", modifier = Modifier.fillMaxWidth(), enabled = note.isNotBlank()) {
        vm.submitNote(note)
        note = ""
        success = true
    }
    LaunchedEffect(success) {
        if (success) { kotlinx.coroutines.delay(3000); success = false }
    }
    GlassCard(padding = 12.dp, background = Color(0x03FFFFFF)) {
        Text("\uD83D\uDD12 Privacy Policy Guarantee:", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "To prevent tampering or forced deactivations, submitted notes are append-only. The app user cannot read past notes. They are visible only to authorized legal investigators.",
            color = TextMuted, fontSize = 12.sp, lineHeight = 17.sp
        )
    }
}

// --- Guardians tab -------------------------------------------------------

@Composable
private fun GuardiansTab(vm: AppViewModel) {
    Text("Trusted Guardians", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 19.sp)
    Text("These contacts receive emergency coordinates via SMS.", color = TextSecondary, fontSize = 13.sp)
    vm.user.guardians.forEach { g ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xB30F1326))
                .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f)) {
                Text(g.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Row {
                    Text("${g.phone} · Relationship: ", color = TextSecondary, fontSize = 12.sp)
                    Text(g.relationship, color = ColorPrimary, fontSize = 12.sp)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(ColorGreenGlow)
                    .border(1.dp, Color(0x3310B981), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text("Active Alert", color = ColorGreen, fontSize = 11.sp)
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, BorderGlass, RoundedCornerShape(12.dp))
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text("Add / Edit Guardians via App Settings", color = TextMuted, fontSize = 13.sp)
    }
}

// --- Settings tab --------------------------------------------------------

@Composable
private fun SettingsTab(vm: AppViewModel) {
    var pin1 by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var success by remember { mutableStateOf("") }
    var serverUrlField by remember { mutableStateOf(vm.serverUrl) }

    Text("App Settings", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 19.sp)
    Text("Customize safety features and verification details.", color = TextSecondary, fontSize = 13.sp)

    GlassCard(padding = 14.dp) {
        Text("Features Configuration", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        SettingRow("Share GPS Coordinates", "Required for location tracking", vm.user.gps) { vm.setGps(it) }
        SettingRow("Power 5 Clicks Activates Active Mode", "Automatically shift mode on Normal SOS", vm.normalToActiveOnFiveClicks) { vm.setFiveClick(it) }
    }

    GlassCard(padding = 14.dp) {
        Text("Change Voice Code", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        FlowChips(VOICE_CODES, vm.user.voiceCode) { vm.changeVoiceCode(it) }
    }

    GlassCard(padding = 14.dp) {
        Text("Change Privacy PIN", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = pin1, onValueChange = { if (it.length <= 4) pin1 = it.filter { c -> c.isDigit() } },
            placeholder = { Text("New 4-Digit PIN") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp),
            colors = settingsFieldColors()
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = pin2, onValueChange = { if (it.length <= 4) pin2 = it.filter { c -> c.isDigit() } },
            placeholder = { Text("Confirm New PIN") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp),
            colors = settingsFieldColors()
        )
        if (error.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(error, color = ColorRed, fontSize = 12.sp) }
        if (success.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(success, color = ColorGreen, fontSize = 12.sp) }
        Spacer(Modifier.height(10.dp))
        OutlineButton("Update PIN", modifier = Modifier.fillMaxWidth()) {
            error = ""; success = ""
            when {
                pin1.length != 4 || pin2.length != 4 -> error = "PIN must be a 4-digit number"
                pin1 != pin2 -> error = "New PINs do not match"
                else -> { vm.updatePin(pin1); pin1 = ""; pin2 = ""; success = "PIN updated successfully!" }
            }
        }
    }

    GlassCard(padding = 14.dp) {
        Text("Backend Server (women safety/backend)", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = serverUrlField,
            onValueChange = { serverUrlField = it },
            placeholder = { Text("http://10.0.2.2:7071/api") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            colors = settingsFieldColors()
        )
        Spacer(Modifier.height(6.dp))
        Text("Status: ${vm.backendStatus}", color = TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineButton("Save & Test", modifier = Modifier.weight(1f)) {
                vm.updateServerUrl(serverUrlField.trim())
                serverUrlField = vm.serverUrl
                vm.testConnection()
            }
            OutlineButton("Sync account", modifier = Modifier.weight(1f)) {
                vm.updateServerUrl(serverUrlField.trim())
                serverUrlField = vm.serverUrl
                vm.syncRegister()
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Emulator: use 10.0.2.2. Real phone on same Wi-Fi: use your PC's LAN IP, e.g. http://192.168.1.5:7071/api",
            color = TextMuted, fontSize = 11.sp, lineHeight = 15.sp
        )
    }

    OutlineButton("Reset App Data", modifier = Modifier.fillMaxWidth(), leadingIcon = AppIcons.Refresh) { vm.resetAll() }
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun settingsFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
    focusedContainerColor = Color(0x990F172A), unfocusedContainerColor = Color(0x990F172A),
    cursorColor = ColorPrimary, focusedBorderColor = ColorPrimary, unfocusedBorderColor = BorderGlass,
    focusedPlaceholderColor = TextMuted, unfocusedPlaceholderColor = TextMuted
)

@Composable
private fun SettingRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 14.sp)
            Text(subtitle, color = TextMuted, fontSize = 11.sp)
        }
        PmSwitch(checked = checked, onCheckedChange = onChange)
    }
}

// --- Bottom nav ----------------------------------------------------------

@Composable
private fun BottomNav(activeTab: String, onSelect: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x990F1326))
            .border(width = 1.dp, color = BorderGlass)
            .padding(vertical = 4.dp)
    ) {
        NavItem("Home", AppIcons.Shield, activeTab == "home", Modifier.weight(1f)) { onSelect("home") }
        NavItem("Notes", AppIcons.Notes, activeTab == "notes", Modifier.weight(1f)) { onSelect("notes") }
        NavItem("Guardians", AppIcons.Users, activeTab == "guardians", Modifier.weight(1f)) { onSelect("guardians") }
        NavItem("Settings", AppIcons.Settings, activeTab == "settings", Modifier.weight(1f)) { onSelect("settings") }
    }
}

@Composable
private fun NavItem(label: String, icon: ImageVector, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val color = if (active) ColorPrimary else TextMuted
    Column(
        modifier = modifier.clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(20.dp))
        Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

// --- Overlays ------------------------------------------------------------

@Composable
private fun CountdownOverlay(countdown: Int, totalSecs: Int, onCancel: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xF2060814)).padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier.size(130.dp).clip(CircleShape).border(4.dp, ColorRed, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text("$countdown", color = ColorRed, fontWeight = FontWeight.Black, fontSize = 56.sp)
            }
            Spacer(Modifier.height(24.dp))
            Text("EMERGENCY SOS", color = ColorRed, fontWeight = FontWeight.Black, fontSize = 22.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                "Alert dispatching to Guardians, Police & local responders in $countdown seconds.",
                color = TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 18.sp,
                modifier = Modifier.fillMaxWidth(0.8f)
            )
            Spacer(Modifier.height(20.dp))
            Box(
                modifier = Modifier.fillMaxWidth(0.8f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x1AFFFFFF))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(countdown.toFloat() / totalSecs.toFloat())
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(ColorRed)
                )
            }
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PulsingDot(ColorRed, 12)
                Text("WARNING BEEP ACTIVE", color = ColorRed, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            Spacer(Modifier.height(40.dp))
            NeonButton("CANCEL ALERT", modifier = Modifier.fillMaxWidth(), danger = true, leadingIcon = AppIcons.Lock, onClick = onCancel)
        }
    }
}

@Composable
private fun TriggeredOverlay(vm: AppViewModel, mode: Mode, onResolve: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xFF0A050B)).padding(24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(20.dp))
            Box(
                modifier = Modifier.size(76.dp).clip(CircleShape).background(Color(0x26F43F5E)).border(2.dp, ColorRed, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(AppIcons.Alert, null, tint = ColorRed, modifier = Modifier.size(36.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text("SOS DISPATCHED", color = ColorRed, fontWeight = FontWeight.Black, fontSize = 20.sp)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PulsingDot(ColorRed)
                Text("EMERGENCY ACTIVE", color = ColorRed, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            }
            Spacer(Modifier.height(16.dp))

            // GPS card
            GlassCard(padding = 12.dp, background = Color(0x660A050B)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(AppIcons.Location, null, tint = ColorGreen, modifier = Modifier.size(14.dp))
                    Text("Azure Maps GPS Tracking", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                Spacer(Modifier.height(4.dp))
                if (vm.user.gps) {
                    Text("Latitude: 12.971600", color = TextSecondary, fontSize = 12.sp)
                    Text("Longitude: 77.594600", color = TextSecondary, fontSize = 12.sp)
                    Text("\u2713 GPS coordinate stream is live", color = ColorGreen, fontSize = 12.sp)
                } else {
                    Text("\u26A0\uFE0F GPS Permission Denied. Alert sent without coordinates.", color = ColorRed, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(12.dp))

            // Recipients card
            GlassCard(padding = 12.dp, background = Color(0x660A050B)) {
                Text("Alert Dispatched Recipients:", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                vm.user.guardians.forEach { g ->
                    RecipientRow("\uD83D\uDCF1 Guardian SMS: ${g.name} (${g.phone})", "Sent")
                }
                RecipientRow("\uD83D\uDEA8 Local Police Station Control Desk", "Sent")
                if (mode == Mode.ACTIVE) {
                    RecipientRow("\uD83D\uDC65 Nearby Verified Members (3 users found)", "Notified")
                }
            }
            Spacer(Modifier.height(20.dp))
            NeonButton(
                "RESOLVE & END SOS",
                modifier = Modifier.fillMaxWidth(),
                gradient = listOf(ColorGreen, Color(0xFF065F46)),
                leadingIcon = AppIcons.Check,
                onClick = onResolve
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun RecipientRow(label: String, state: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text("\u2713 $state", color = ColorGreen, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
    }
}

@Composable
private fun PinPromptOverlay(
    filled: Int,
    error: String,
    onDigit: (String) -> Unit,
    onClear: () -> Unit,
    onBackspace: () -> Unit,
    onCancel: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xFA050712)).padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Enter Privacy PIN", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 22.sp)
            Spacer(Modifier.height(8.dp))
            Text("Confirm your 4-digit PIN to authorize action", color = TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            PinDots(filled = filled)
            Spacer(Modifier.height(16.dp))
            if (error.isNotEmpty()) {
                Text(error, color = ColorRed, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
            }
            PinKeypad(onDigit = onDigit, onClear = onClear, onBackspace = onBackspace, keySize = 56.dp)
            Spacer(Modifier.height(20.dp))
            Text("Cancel", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onCancel).padding(10.dp))
        }
    }
}

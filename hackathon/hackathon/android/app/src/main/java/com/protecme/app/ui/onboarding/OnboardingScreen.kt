package com.protecme.app.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.protecme.app.model.Guardian
import com.protecme.app.model.UserState
import com.protecme.app.model.VOICE_CODES
import com.protecme.app.state.AppViewModel
import com.protecme.app.ui.components.AppIcons
import com.protecme.app.ui.components.GhostButton
import com.protecme.app.ui.components.GlassCard
import com.protecme.app.ui.components.NeonButton
import com.protecme.app.ui.components.OutlineButton
import com.protecme.app.ui.components.PinDots
import com.protecme.app.ui.components.PinKeypad
import com.protecme.app.ui.components.PmSwitch
import com.protecme.app.ui.components.SelectableChip
import com.protecme.app.ui.theme.BgGlass
import com.protecme.app.ui.theme.BorderGlass
import com.protecme.app.ui.theme.ColorGreen
import com.protecme.app.ui.theme.ColorGreenGlow
import com.protecme.app.ui.theme.ColorPrimary
import com.protecme.app.ui.theme.ColorRed
import com.protecme.app.ui.theme.TextMuted
import com.protecme.app.ui.theme.TextPrimary
import com.protecme.app.ui.theme.TextSecondary
import kotlin.random.Random

@Composable
fun OnboardingScreen(vm: AppViewModel) {
    var step by remember { mutableIntStateOf(1) }

    // Step 2 — identity
    var idType by remember { mutableStateOf("AADHAAR") }
    var idNumber by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }

    // Step 3 — pin
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var isConfirming by remember { mutableStateOf(false) }
    var pinError by remember { mutableStateOf("") }

    // Step 4 — guardians
    val guardians = remember { mutableStateListOf<Guardian>() }

    // Step 5 — config
    var voiceCode by remember { mutableStateOf("Blue Lotus") }
    var gps by remember { mutableStateOf(true) }
    var microphone by remember { mutableStateOf(true) }
    var camera by remember { mutableStateOf(true) }
    var sms by remember { mutableStateOf(true) }
    var background by remember { mutableStateOf(true) }

    // PIN entry effects
    LaunchedEffect(pin, confirmPin, isConfirming) {
        if (pin.length == 4 && !isConfirming) {
            isConfirming = true
        } else if (confirmPin.length == 4 && isConfirming) {
            if (pin == confirmPin) {
                step = 4
            } else {
                pinError = "PINs do not match. Resetting..."
                pin = ""
                confirmPin = ""
                isConfirming = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
    ) {
        when (step) {
            1 -> WelcomeStep(onStart = { step = 2 })
            2 -> IdentityStep(
                idType = idType,
                onIdType = { idType = it },
                idNumber = idNumber,
                onIdNumber = { idNumber = it },
                phone = phone,
                onPhone = { phone = it },
                onBack = { step = 1 },
                onVerified = {
                    vm.addLog("POST", "/users/verify-identity/mock", "200 OK", "documentVerified=$idType")
                    step = 3
                }
            )
            3 -> PinStep(
                isConfirming = isConfirming,
                filled = if (isConfirming) confirmPin.length else pin.length,
                error = pinError,
                onDigit = { d ->
                    pinError = ""
                    if (isConfirming) { if (confirmPin.length < 4) confirmPin += d }
                    else { if (pin.length < 4) pin += d }
                },
                onClear = { if (isConfirming) confirmPin = "" else pin = "" },
                onBackspace = {
                    if (isConfirming) confirmPin = confirmPin.dropLast(1)
                    else pin = pin.dropLast(1)
                },
                onBack = {
                    pin = ""; confirmPin = ""; isConfirming = false; step = 2
                }
            )
            4 -> GuardianStep(
                guardians = guardians,
                onAdd = { g -> guardians.add(g); vm.addLog("POST", "/guardians", "201 Created", g.name) },
                onDelete = { id -> guardians.removeAll { it.id == id } },
                onBack = { step = 3 },
                onContinue = { step = 5 }
            )
            5 -> ConfigStep(
                voiceCode = voiceCode,
                onVoiceCode = { voiceCode = it },
                gps = gps, onGps = { gps = it },
                microphone = microphone, onMic = { microphone = it },
                camera = camera, onCam = { camera = it },
                sms = sms, onSms = { sms = it },
                background = background, onBackground = { background = it },
                onBack = { step = 4 },
                onComplete = {
                    vm.register(
                        UserState(
                            registered = true,
                            idType = idType,
                            idNumber = idNumber,
                            idHash = "sha256_verified_" + Random.nextInt(100000),
                            phone = phone,
                            pin = pin,
                            guardians = guardians.toList(),
                            voiceCode = voiceCode,
                            gps = gps,
                            microphone = microphone,
                            camera = camera,
                            sms = sms,
                            background = background
                        )
                    )
                }
            )
        }
    }
}

// --- Reusable bits --------------------------------------------------------

@Composable
private fun OnboardingHeader(title: String, subtitle: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 28.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, color = TextSecondary, fontSize = 15.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 6.dp))
}

@Composable
private fun pmTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedContainerColor = Color(0x990F172A),
    unfocusedContainerColor = Color(0x990F172A),
    cursorColor = ColorPrimary,
    focusedBorderColor = ColorPrimary,
    unfocusedBorderColor = BorderGlass,
    focusedPlaceholderColor = TextMuted,
    unfocusedPlaceholderColor = TextMuted
)

// --- Step 1: Welcome ------------------------------------------------------

@Composable
private fun WelcomeStep(onStart: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(ColorPrimary, ColorRed))),
                contentAlignment = Alignment.Center
            ) {
                Icon(AppIcons.Shield, contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text("ProtecMe", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 30.sp)
            Spacer(Modifier.height(10.dp))
            Text("Secure & Resilient Women Safety App", color = TextSecondary, fontSize = 16.sp, textAlign = TextAlign.Center)
        }

        Spacer(Modifier.height(20.dp))
        GlassCard {
            Text(
                "ProtecMe is a Microsoft/Azure-backed emergency system built exclusively to protect women.",
                color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp
            )
            Spacer(Modifier.height(12.dp))
            listOf(
                "\uD83D\uDD12  Secure Identity Verification",
                "\u26A1  Background SOS (5 Power clicks)",
                "\uD83C\uDF99\uFE0F  Active voice-code silent trigger",
                "\uD83D\uDD0B  Sudden shutdown & SIM removal alert",
                "\uD83D\uDEE1\uFE0F  Encrypted append-only daily notes"
            ).forEach {
                Text(it, color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(vertical = 4.dp))
            }
        }
        Spacer(Modifier.height(20.dp))
        NeonButton("Get Started", modifier = Modifier.fillMaxWidth(), onClick = onStart)
    }
}

// --- Step 2: Identity verification ---------------------------------------

@Composable
private fun IdentityStep(
    idType: String,
    onIdType: (String) -> Unit,
    idNumber: String,
    onIdNumber: (String) -> Unit,
    phone: String,
    onPhone: (String) -> Unit,
    onBack: () -> Unit,
    onVerified: () -> Unit
) {
    var scanning by remember { mutableStateOf(false) }
    var scanFinished by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    val context = LocalContext.current
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraGranted = granted
        scanning = true
    }

    LaunchedEffect(scanning) {
        if (scanning) {
            // Give CameraX time to initialise so the live front-camera preview is clearly visible.
            kotlinx.coroutines.delay(5000)
            scanning = false
            scanFinished = true
        }
    }

    OnboardingHeader("Identity Verification", "Verify your identity to authenticate account")
    Spacer(Modifier.height(20.dp))

    if (!scanning && !scanFinished) {
        FieldLabel("Document Type")
        Box {
            OutlineButton(
                text = when (idType) {
                    "AADHAAR" -> "Aadhaar Card"
                    "PAN" -> "PAN Card"
                    else -> "Passport"
                },
                modifier = Modifier.fillMaxWidth(),
                onClick = { menuOpen = true }
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text("Aadhaar Card") }, onClick = { onIdType("AADHAAR"); menuOpen = false })
                DropdownMenuItem(text = { Text("PAN Card") }, onClick = { onIdType("PAN"); menuOpen = false })
                DropdownMenuItem(text = { Text("Passport") }, onClick = { onIdType("PASSPORT"); menuOpen = false })
            }
        }
        Spacer(Modifier.height(16.dp))
        FieldLabel("Document Number")
        OutlinedTextField(
            value = idNumber,
            onValueChange = onIdNumber,
            placeholder = { Text(if (idType == "AADHAAR") "12 Digit Aadhaar Number" else "Enter Document ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            colors = pmTextFieldColors()
        )
        Spacer(Modifier.height(16.dp))
        FieldLabel("Phone Number")
        OutlinedTextField(
            value = phone,
            onValueChange = { onPhone(it.filter { c -> c.isDigit() }) },
            placeholder = { Text("10-digit mobile number") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            colors = pmTextFieldColors()
        )
        Spacer(Modifier.height(16.dp))
        NeonButton(
            "Start Face & ID Scan",
            modifier = Modifier.fillMaxWidth(),
            enabled = idNumber.isNotBlank() && phone.isNotBlank(),
            onClick = {
                if (cameraGranted) scanning = true
                else cameraLauncher.launch(Manifest.permission.CAMERA)
            }
        )
        Spacer(Modifier.height(12.dp))
        GhostButton("Back", modifier = Modifier.fillMaxWidth(), onClick = onBack)
    } else if (scanning) {
        FaceScanCircle(hasCamera = cameraGranted)
        Text(
            "Align face in screen... Scanning",
            color = ColorPrimary, fontSize = 16.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    } else {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(90.dp)
                    .clip(CircleShape)
                    .background(ColorGreenGlow)
                    .border(2.dp, ColorGreen, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(AppIcons.Check, contentDescription = null, tint = ColorGreen, modifier = Modifier.size(48.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text("Verification Complete", color = ColorGreen, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.height(8.dp))
            Text("$idType successfully verified with Azure Face AI", color = TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(30.dp))
            NeonButton("Next: Set Privacy PIN", modifier = Modifier.fillMaxWidth(), onClick = onVerified)
        }
    }
}

@Composable
private fun ScannerAnimation() {
    val transition = rememberInfiniteTransition(label = "scan")
    val offset by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "laser"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 30.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(220.dp)
                .clip(CircleShape)
                .background(Color.Black)
                .border(3.dp, ColorPrimary, CircleShape),
            contentAlignment = Alignment.TopCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = (220 * offset).dp.coerceAtMost(216.dp))
                    .height(4.dp)
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, ColorPrimary, Color.Transparent)))
            )
        }
    }
}

// --- Step 3: PIN ----------------------------------------------------------

@Composable
private fun PinStep(
    isConfirming: Boolean,
    filled: Int,
    error: String,
    onDigit: (String) -> Unit,
    onClear: () -> Unit,
    onBackspace: () -> Unit,
    onBack: () -> Unit
) {
    OnboardingHeader(
        if (isConfirming) "Confirm Privacy PIN" else "Set Privacy PIN",
        if (isConfirming) "Re-enter your 4-digit PIN" else "Create a 4-digit PIN to secure cancellation"
    )
    Spacer(Modifier.height(30.dp))
    PinDots(filled = filled)
    Spacer(Modifier.height(24.dp))
    if (error.isNotEmpty()) {
        Text(error, color = ColorRed, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp))
    }
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        PinKeypad(onDigit = onDigit, onClear = onClear, onBackspace = onBackspace)
    }
    Spacer(Modifier.height(20.dp))
    GhostButton("Back", modifier = Modifier.fillMaxWidth(), onClick = onBack)
}

// --- Step 4: Guardians ----------------------------------------------------

@Composable
private fun GuardianStep(
    guardians: List<Guardian>,
    onAdd: (Guardian) -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit,
    onContinue: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var relation by remember { mutableStateOf("Parent") }
    var relMenu by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    OnboardingHeader("Register Guardians", "Add contacts to notify during emergencies (Min 1)")
    Spacer(Modifier.height(16.dp))

    if (guardians.isNotEmpty()) {
        GlassCard(padding = 12.dp) {
            Text("Added Guardians (${guardians.size})", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            guardians.forEach { g ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x08FFFFFF))
                        .border(1.dp, Color(0x0DFFFFFF), RoundedCornerShape(8.dp))
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${g.name} (${g.relationship})", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(g.phone, color = TextSecondary, fontSize = 12.sp)
                    }
                    Box(modifier = Modifier.clip(CircleShape).clickable { onDelete(g.id) }.padding(6.dp)) {
                        Icon(AppIcons.Trash, contentDescription = "Delete", tint = ColorRed, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    GlassCard(padding = 14.dp, background = Color(0x4D0F172A)) {
        OutlinedTextField(
            value = name, onValueChange = { name = it },
            placeholder = { Text("Guardian's Name") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp), colors = pmTextFieldColors()
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = phone, onValueChange = { phone = it.filter { c -> c.isDigit() || c == '+' } },
            placeholder = { Text("Phone Number (e.g. +91XXXXXXXXXX)") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            shape = RoundedCornerShape(10.dp), colors = pmTextFieldColors()
        )
        Spacer(Modifier.height(12.dp))
        Box {
            OutlineButton(relation, modifier = Modifier.fillMaxWidth(), onClick = { relMenu = true })
            DropdownMenu(expanded = relMenu, onDismissRequest = { relMenu = false }) {
                listOf("Parent", "Friend", "Spouse", "Sibling", "Other Guardian").forEach { r ->
                    DropdownMenuItem(text = { Text(r) }, onClick = { relation = r; relMenu = false })
                }
            }
        }
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(error, color = ColorRed, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        OutlineButton("Add Contact", modifier = Modifier.fillMaxWidth(), leadingIcon = AppIcons.Plus, onClick = {
            error = ""
            when {
                name.isBlank() -> error = "Name is required"
                phone.length < 10 -> error = "Enter a valid 10-digit phone number"
                else -> {
                    onAdd(Guardian(Random.nextLong().toString(), name.trim(), phone.trim(), relation))
                    name = ""; phone = ""; relation = "Parent"
                }
            }
        })
    }

    Spacer(Modifier.height(16.dp))
    NeonButton("Continue", modifier = Modifier.fillMaxWidth(), enabled = guardians.isNotEmpty(), onClick = {
        if (guardians.isEmpty()) error = "Please add at least one guardian for safety alerts." else onContinue()
    })
    Spacer(Modifier.height(10.dp))
    GhostButton("Back", modifier = Modifier.fillMaxWidth(), onClick = onBack)
}

// --- Step 5: Config -------------------------------------------------------

@Composable
private fun ConfigStep(
    voiceCode: String,
    onVoiceCode: (String) -> Unit,
    gps: Boolean, onGps: (Boolean) -> Unit,
    microphone: Boolean, onMic: (Boolean) -> Unit,
    camera: Boolean, onCam: (Boolean) -> Unit,
    sms: Boolean, onSms: (Boolean) -> Unit,
    background: Boolean, onBackground: (Boolean) -> Unit,
    onBack: () -> Unit,
    onComplete: () -> Unit
) {
    OnboardingHeader("Safety Config", "Configure system permissions & Voice Code")
    Spacer(Modifier.height(16.dp))

    GlassCard(padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(AppIcons.Microphone, contentDescription = null, tint = ColorPrimary, modifier = Modifier.size(20.dp))
            Text("Select Safety Voice Code", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "In Active Mode, continuous microphone capture is enabled. Saying this word triggers immediate SOS.",
            color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp
        )
        Spacer(Modifier.height(12.dp))
        FlowChips(VOICE_CODES, voiceCode, onVoiceCode)
    }

    Spacer(Modifier.height(16.dp))
    GlassCard(padding = 16.dp) {
        Text("System Permissions", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        PermissionRow("Share GPS Coordinates", "Required for location tracking", gps, onGps)
        PermissionRow("Microphone Access", "For voice-code and audio evidence", microphone, onMic)
        PermissionRow("Camera Access", "For video evidence in Active Mode", camera, onCam)
        PermissionRow("Send Emergency SMS", "Alerts guardians and police", sms, onSms)
        PermissionRow("Background Monitoring", "Resilient shutdown / SIM alerts", background, onBackground)
    }

    Spacer(Modifier.height(16.dp))
    NeonButton("Complete Setup", modifier = Modifier.fillMaxWidth(), onClick = onComplete)
    Spacer(Modifier.height(10.dp))
    GhostButton("Back", modifier = Modifier.fillMaxWidth(), onClick = onBack)
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun PermissionRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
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

@Composable
fun FlowChips(items: List<String>, selected: String, onSelect: (String) -> Unit) {
    // Simple 2-per-row wrap to mimic flex-wrap
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { item ->
                    Box(modifier = Modifier.wrapContentWidth()) {
                        SelectableChip(text = item, selected = selected == item, onClick = { onSelect(item) })
                    }
                }
            }
        }
    }
}

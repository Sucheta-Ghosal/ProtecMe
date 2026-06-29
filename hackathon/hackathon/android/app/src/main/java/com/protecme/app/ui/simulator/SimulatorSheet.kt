package com.protecme.app.ui.simulator

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.protecme.app.model.Mode
import com.protecme.app.model.SosState
import com.protecme.app.state.AppViewModel
import com.protecme.app.ui.components.AppIcons
import com.protecme.app.ui.theme.BgCard
import com.protecme.app.ui.theme.BorderGlass
import com.protecme.app.ui.theme.ColorGreen
import com.protecme.app.ui.theme.ColorPrimary
import com.protecme.app.ui.theme.ColorRed
import com.protecme.app.ui.theme.TextMuted
import com.protecme.app.ui.theme.TextPrimary
import com.protecme.app.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimulatorSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val idle = vm.sosState == SosState.IDLE

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BgCard
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(AppIcons.Alert, null, tint = ColorPrimary, modifier = Modifier.size(18.dp))
                Text("Hardware & System Simulator", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Trigger physical device events that the app would normally detect natively in the background.",
                color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp
            )
            Spacer(Modifier.height(14.dp))

            SimButton(AppIcons.Power, "Click Power Button 5x", "Normal Mode Trigger", enabled = idle) { vm.triggerHardwareSos(5); onDismiss() }
            SimButton(AppIcons.Power, "Click Power Button 3x", "Active Mode Trigger", enabled = idle) { vm.triggerHardwareSos(3); onDismiss() }
            SimButton(AppIcons.Power, "Simulate Sudden Shutdown", "Trigger off-line emergency alert") { vm.triggerShutdown(); onDismiss() }
            SimButton(AppIcons.Sim, "Deactivate SIM Card", "Simulate SIM removal emergency") { vm.triggerSimDeactivation(); onDismiss() }
            SimButton(
                AppIcons.Microphone, "Simulate Speaking Voice Code", "Triggers when Active Mode is ON",
                enabled = vm.mode == Mode.ACTIVE && idle, accent = ColorPrimary
            ) { vm.triggerVoiceCodeMock(); onDismiss() }

            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x05FFFFFF))
                    .padding(10.dp)
            ) {
                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Current Mode:", color = TextMuted, fontSize = 12.sp)
                        Text(
                            "${vm.mode} MODE",
                            color = if (vm.mode == Mode.ACTIVE) ColorPrimary else ColorGreen,
                            fontWeight = FontWeight.SemiBold, fontSize = 12.sp
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Emergency State:", color = TextMuted, fontSize = 12.sp)
                        Text(
                            vm.sosState.name,
                            color = if (vm.sosState == SosState.TRIGGERED) ColorRed else TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SimButton(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    accent: Color = TextPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF111827))
            .border(1.dp, BorderGlass, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(18.dp))
        Column {
            Text(title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(subtitle, color = TextSecondary, fontSize = 11.sp)
        }
    }
}

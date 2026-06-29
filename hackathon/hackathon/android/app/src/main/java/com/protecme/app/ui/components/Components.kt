package com.protecme.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.protecme.app.ui.theme.BgGlass
import com.protecme.app.ui.theme.BorderGlass
import com.protecme.app.ui.theme.ColorPrimary
import com.protecme.app.ui.theme.ColorPrimaryDeep
import com.protecme.app.ui.theme.ColorPrimaryGlow
import com.protecme.app.ui.theme.ColorRed
import com.protecme.app.ui.theme.ColorRedDeep
import com.protecme.app.ui.theme.TextMuted
import com.protecme.app.ui.theme.TextPrimary
import com.protecme.app.ui.theme.TextSecondary
import com.protecme.app.ui.theme.TrackOff

/** .glass-card */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    padding: Dp = 20.dp,
    background: Color = BgGlass,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .border(1.dp, BorderGlass, RoundedCornerShape(16.dp))
            .padding(padding),
        content = content
    )
}

/** .btn-neon (purple gradient) and .btn-danger (red gradient) */
@Composable
fun NeonButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    gradient: List<Color>? = null,
    leadingIcon: ImageVector? = null,
    onClick: () -> Unit
) {
    val colors = gradient ?: if (danger) {
        listOf(ColorRed, ColorRedDeep)
    } else {
        listOf(ColorPrimary, ColorPrimaryDeep)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .alpha(if (enabled) 1f else 0.6f)
            .background(Brush.linearGradient(colors))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(20.dp))
            }
            Text(text, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
    }
}

/** .btn-outline */
@Composable
fun OutlineButton(
    text: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, BorderGlass, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
            }
            Text(text, color = TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
    }
}

/** Plain text "Back"-style button */
@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

/** .pin-dots */
@Composable
fun PinDots(filled: Int, total: Int = 4, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until total) {
            val isFilled = i < filled
            Box(
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .then(
                        if (isFilled) Modifier.background(ColorPrimary)
                        else Modifier.border(2.dp, TextMuted, CircleShape)
                    )
            )
        }
    }
}

/** .pin-grid / .pin-key */
@Composable
fun PinKeypad(
    onDigit: (String) -> Unit,
    onClear: () -> Unit,
    onBackspace: () -> Unit,
    keySize: Dp = 64.dp
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("CLEAR", "0", "<")
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { key ->
                    PinKey(label = key, size = keySize) {
                        when (key) {
                            "CLEAR" -> onClear()
                            "<" -> onBackspace()
                            else -> onDigit(key)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PinKey(label: String, size: Dp, onClick: () -> Unit) {
    val isAction = label == "CLEAR" || label == "<"
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .then(
                if (isAction) Modifier
                else Modifier
                    .background(Color(0x0DFFFFFF))
                    .border(1.dp, BorderGlass, CircleShape)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (label == "<") "\u232B" else label,
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (isAction) 13.sp else 24.sp
        )
    }
}

/** Custom-coloured toggle matching the web .switch */
@Composable
fun PmSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = ColorPrimary,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = TrackOff,
            uncheckedBorderColor = Color.Transparent
        )
    )
}

/** Selectable pill (voice codes) */
@Composable
fun SelectableChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) ColorPrimaryGlow else Color(0x08FFFFFF))
            .border(
                BorderStroke(1.dp, if (selected) ColorPrimary else BorderGlass),
                RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (selected) ColorPrimary else TextSecondary,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp
        )
    }
}

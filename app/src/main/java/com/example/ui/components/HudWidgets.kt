package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.ChatMessageEntity
import com.example.data.prefs.AppLanguage
import com.example.device.DeviceTelemetry
import com.example.i18n.JarvisStrings
import com.example.ui.theme.LocalJarvisHudColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HudPanel(
    modifier: Modifier = Modifier,
    accentColor: Color = LocalJarvisHudColors.current.glowPrimary,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                    )
                )
            )
            .border(1.dp, accentColor.copy(alpha = 0.30f), shape)
            .drawBehind {
                val tick = 10.dp.toPx()
                val stroke = 2.dp.toPx()
                val tickColor = accentColor.copy(alpha = 0.75f)
                // Top-left corner bracket
                drawLine(tickColor, Offset(0f, 0f), Offset(tick, 0f), stroke)
                drawLine(tickColor, Offset(0f, 0f), Offset(0f, tick), stroke)
                // Bottom-right corner bracket
                drawLine(tickColor, Offset(size.width, size.height), Offset(size.width - tick, size.height), stroke)
                drawLine(tickColor, Offset(size.width, size.height), Offset(size.width, size.height - tick), stroke)
            }
            .padding(14.dp),
        content = content
    )
}

@Composable
fun HudTelemetryStrip(
    strings: JarvisStrings,
    telemetry: DeviceTelemetry,
    language: AppLanguage,
    localOnlyPrivacy: Boolean,
    onCycleLanguage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hudColors = LocalJarvisHudColors.current
    val glow = hudColors.glowPrimary

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (localOnlyPrivacy) hudColors.statusWarning else hudColors.statusNominal)
            )
            Text(
                text = strings.appTitle,
                style = MaterialTheme.typography.titleLarge,
                color = glow,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (localOnlyPrivacy) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = strings.coreOfflinePrivacy,
                    tint = hudColors.statusWarning,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Battery pill
            HudBadgeChip(
                icon = {
                    Icon(
                        imageVector = if (telemetry.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                        contentDescription = strings.batteryLabel,
                        tint = if (telemetry.batteryPercent <= 20) hudColors.statusCritical else glow,
                        modifier = Modifier.size(14.dp)
                    )
                },
                label = "${telemetry.batteryPercent}%"
            )

            // Network pill
            HudBadgeChip(
                icon = {
                    Icon(
                        imageVector = if (telemetry.networkStatus == "Offline") Icons.Default.WifiOff else Icons.Default.Wifi,
                        contentDescription = strings.networkLabel,
                        tint = if (telemetry.networkStatus == "Offline") hudColors.statusWarning else glow,
                        modifier = Modifier.size(14.dp)
                    )
                },
                label = telemetry.networkStatus
            )

            // Quick language switcher pill
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = glow.copy(alpha = 0.14f),
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .border(1.dp, glow.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                    .clickable(onClick = onCycleLanguage)
                    .testTag("language_cycle_chip")
            ) {
                Text(
                    text = language.code.uppercase(),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = glow,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
fun HudBadgeChip(
    icon: @Composable () -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    val glow = LocalJarvisHudColors.current.glowPrimary
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f))
            .border(1.dp, glow.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        icon()
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun ChatMessageCard(
    message: ChatMessageEntity,
    strings: JarvisStrings,
    onSpeak: (String) -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isUser = message.role == "user"
    val hudColors = LocalJarvisHudColors.current
    val accent = when {
        message.isError -> hudColors.statusCritical
        isUser -> hudColors.glowSecondary
        else -> hudColors.glowPrimary
    }
    val timeText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.timestamp))
    val textShadow = Shadow(color = Color.Black, offset = Offset(0f, 2f), blurRadius = 8f)
    val textColor = when {
        message.isError -> hudColors.statusCritical
        isUser -> accent
        else -> Color(0xFFEAF6F4)
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(0.92f),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
        ) {
            // Remote feature (preserved): speaker label + timestamp row.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isUser) "YOU" else "J.A.R.V.I.S.",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, shadow = textShadow),
                    color = accent
                )
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                    color = hudColors.textMuted
                )
            }
            Spacer(modifier = Modifier.size(2.dp))

            if (!message.actionBadge.isNullOrBlank()) {
                Text(
                    text = message.actionBadge,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = accent,
                    modifier = Modifier.padding(bottom = 1.dp)
                )
            }

            Text(
                text = com.example.device.VoiceTags.strip(message.content),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    shadow = textShadow
                ),
                textAlign = if (isUser) TextAlign.End else TextAlign.Start,
                color = textColor
            )

            if (!isUser && !message.isError) {
                Row(
                    modifier = Modifier.padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { onSpeak(message.content) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = strings.speakReply,
                            tint = accent.copy(alpha = 0.8f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    IconButton(
                        onClick = { onCopy(com.example.device.VoiceTags.strip(message.content)) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = strings.copyReply,
                            tint = Color(0xFFB8C7C4).copy(alpha = 0.7f),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

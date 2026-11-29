package com.example.ui.components

import android.content.Context
import android.view.ViewGroup
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.domain.model.HardwareTelemetry
import com.example.domain.model.QuotaUsageState
import com.example.domain.model.StreamFormat
import com.example.domain.model.ThermalLevel
import com.example.ui.theme.BroadcastCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TelemetryCyan
import com.pedro.library.view.OpenGlView

@Composable
fun StudioBannerHeader(
    title: String,
    subtitle: String,
    badgeText: String,
    badgeColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_studio_banner),
            contentDescription = "Estúdio LivePulse",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xEB0B0E14),
                            Color(0xBB0B0E14),
                            Color(0x660B0E14)
                        )
                    )
                )
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFB8C4D9),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Surface(
                color = badgeColor.copy(alpha = 0.2f),
                shape = RoundedCornerShape(999.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, badgeColor)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
fun TelemetryStripCard(
    telemetry: HardwareTelemetry,
    quota: QuotaUsageState,
    modifier: Modifier = Modifier
) {
    val thermalColor = when (telemetry.thermalLevel) {
        ThermalLevel.NORMAL -> SignalEmerald
        ThermalLevel.MODERATE -> StudioAmber
        ThermalLevel.SEVERE, ThermalLevel.CRITICAL -> BroadcastCrimson
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TelemetryMetric(
                icon = if (telemetry.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                label = "${telemetry.batteryPercent}%",
                tint = if (telemetry.batteryPercent < 20) BroadcastCrimson else SignalEmerald
            )
            TelemetryMetric(
                icon = Icons.Default.Thermostat,
                label = "${"%.1f".format(telemetry.batteryTempCelsius)}°C",
                tint = thermalColor
            )
            TelemetryMetric(
                icon = Icons.Default.Memory,
                label = "${telemetry.availableRamMb} MB",
                tint = TelemetryCyan
            )
            TelemetryMetric(
                icon = if (telemetry.isNetworkConnected) Icons.Default.Wifi else Icons.Default.WifiOff,
                label = telemetry.networkLabel,
                tint = if (telemetry.isNetworkConnected) SignalEmerald else BroadcastCrimson
            )
            Text(
                text = "API ${quota.usedUnitsToday}/10k",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TelemetryMetric(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun OriginBadge(format: StreamFormat, modifier: Modifier = Modifier) {
    val isVertical = format == StreamFormat.VERTICAL_9_16
    val color = if (isVertical) TelemetryCyan else BroadcastCrimson
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(8.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.7f))
    ) {
        Text(
            text = if (isVertical) "VERTICAL 9:16" else "HORIZONTAL 16:9",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = color,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun VuMeterBar(
    label: String,
    level: Float,
    gainPercent: Int,
    activeBadge: String? = null,
    modifier: Modifier = Modifier
) {
    val animatedLevel by animateFloatAsState(targetValue = level.coerceIn(0f, 1f), label = "vu")
    val barColor by animateColorAsState(
        targetValue = when {
            animatedLevel > 0.85f -> BroadcastCrimson
            animatedLevel > 0.62f -> StudioAmber
            else -> SignalEmerald
        },
        label = "vuColor"
    )
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!activeBadge.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = TelemetryCyan.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = activeBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(
                text = "$gainPercent%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedLevel)
                    .height(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(barColor)
            )
        }
    }
}

@Composable
fun LiveCameraPreviewBox(
    hasPermissions: Boolean,
    format: StreamFormat,
    isLive: Boolean,
    onRequestPermissions: () -> Unit,
    onAttachOpenGlView: (OpenGlView) -> Unit,
    onSwitchCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ratio = if (format == StreamFormat.HORIZONTAL_16_9) 16f / 9f else 9f / 16f
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (format == StreamFormat.VERTICAL_9_16) {
                    Modifier.height(340.dp)
                } else {
                    Modifier.aspectRatio(ratio)
                }
            )
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF06080C))
            .border(
                width = if (isLive) 2.dp else 1.dp,
                color = if (isLive) BroadcastCrimson else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(18.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        if (hasPermissions) {
            AndroidView(
                factory = { ctx: Context ->
                    OpenGlView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        onAttachOpenGlView(this)
                    }
                },
                modifier = if (format == StreamFormat.VERTICAL_9_16) {
                    Modifier
                        .aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(14.dp))
                } else {
                    Modifier.fillMaxSize()
                }
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = if (isLive) BroadcastCrimson else Color(0xCC131823),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (isLive) Color.White else TelemetryCyan)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isLive) "AO VIVO • ${format.shortLabel}" else "PRÉVIA • ${format.shortLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
            IconButton(
                onClick = onSwitchCamera,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .minimumInteractiveComponentSize()
                    .background(Color(0x990B0E14), CircleShape)
                    .testTag("switch_camera_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Cameraswitch,
                    contentDescription = "Alternar câmera frontal/traseira",
                    tint = Color.White
                )
            }
        } else {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Videocam,
                    contentDescription = "Câmera",
                    tint = TelemetryCyan,
                    modifier = Modifier.size(36.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Permissão de Câmera e Microfone",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Autorize câmera e microfone para exibir a prévia 16:9/9:16, gravar cortes e transmitir.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF9AA5BA)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onRequestPermissions,
                    modifier = Modifier.testTag("grant_media_permissions_button")
                ) {
                    Text("Autorizar Agora")
                }
            }
        }
    }
}

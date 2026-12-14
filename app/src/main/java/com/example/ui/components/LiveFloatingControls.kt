package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush as ComposeBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.ChatMessageEntity
import kotlin.math.roundToInt

@Composable
fun LiveFloatingControls(
    viewerCount: Int?,
    messages: List<ChatMessageEntity>,
    onOpenChat: () -> Unit,
    onOpenTools: () -> Unit,
    onEndLive: () -> Unit,
    onMarkMoment: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    var dragX by remember { mutableStateOf(0f) }
    var dragY by remember { mutableStateOf(0f) }

    Box(
        modifier = modifier
            .offset { IntOffset(dragX.roundToInt(), dragY.roundToInt()) }
            .pointerInput(Unit) {
                detectDragGestures { change, amount ->
                    change.consume()
                    dragX += amount.x
                    dragY += amount.y
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (!expanded) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    onClick = onOpenChat,
                    color = Color(0xE6101219),
                    shape = RoundedCornerShape(20.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x553C465A))
                ) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Visibility, null, tint = Color(0xFF43D6A2), modifier = Modifier.size(13.dp))
                        Text(" " + (viewerCount?.toString() ?: "—"), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(5.dp))
                        Icon(Icons.Default.Chat, "Abrir chat", tint = Color(0xFFFF7A1A), modifier = Modifier.size(13.dp))
                    }
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .shadow(8.dp, CircleShape)
                        .background(ComposeBrush.linearGradient(listOf(Color(0xFFFF6A00), Color(0xFFFF315D), Color(0xFF9B43E8))), CircleShape)
                        .padding(3.dp)
                        .background(Color(0xFF10131B), CircleShape)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF171B25))
                        .clickable { expanded = true },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_art_1795983866867),
                        contentDescription = "Abrir controles N LIVE",
                        modifier = Modifier.size(32.dp).clip(CircleShape)
                    )
                    Surface(
                        modifier = Modifier.align(Alignment.BottomCenter),
                        color = Color(0xCC10131B),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("AO VIVO", color = Color.White, fontSize = 6.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                    }
                }
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .background(Color(0xE6101219), RoundedCornerShape(30.dp))
                    .border(1.dp, Color(0x553C465A), RoundedCornerShape(30.dp))
                    .padding(12.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    ControlCircle(Icons.Default.Pause, Color(0xFFFF5264), "Recolher controles") { expanded = false }
                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .background(ComposeBrush.linearGradient(listOf(Color(0xFFFF6A00), Color(0xFFFF315D), Color(0xFF9B43E8))), CircleShape)
                            .padding(4.dp)
                            .background(Color(0xFF10131B), CircleShape)
                            .padding(2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(painterResource(R.drawable.ic_launcher_art_1795983866867), "N LIVE", Modifier.size(90.dp).clip(CircleShape))
                        Text("AO VIVO", Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    ControlCircle(Icons.Default.Build, Color(0xFFFF7A1A), "Ferramentas e central", onOpenTools)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(34.dp), verticalAlignment = Alignment.CenterVertically) {
                    ControlCircle(Icons.Default.Stop, Color(0xFFFF4055), "Encerrar transmissão", onEndLive)
                    ControlCircle(Icons.Default.Brush, Color(0xFF65C8FF), "Marcar momento", onMarkMoment)
                }
                Surface(
                    onClick = onOpenChat,
                    color = Color(0xF01A1E28),
                    shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x553C465A))
                ) {
                    Column(Modifier.width(236.dp).padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Visibility, null, tint = Color(0xFF43D6A2), modifier = Modifier.size(13.dp))
                            Text(" " + (viewerCount?.toString() ?: "—") + " assistindo", color = Color(0xFF43D6A2), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Text("CHAT", color = Color(0xFFFF8A32), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        if (messages.isEmpty()) {
                            Text("As mensagens da live aparecerão aqui.", color = Color(0xFFB7BECC), fontSize = 10.sp, maxLines = 2)
                        } else {
                            messages.takeLast(2).forEach { message ->
                                Row(verticalAlignment = Alignment.Top) {
                                    Text(message.authorName + ": ", color = Color(0xFFFFB16B), fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    Text(message.text, color = Color.White, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlCircle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(76.dp),
        shape = CircleShape,
        color = Color(0xFF2B303D),
        border = androidx.compose.foundation.BorderStroke(2.dp, Color(0xFF626C80)),
        shadowElevation = 5.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(30.dp))
        }
    }
}

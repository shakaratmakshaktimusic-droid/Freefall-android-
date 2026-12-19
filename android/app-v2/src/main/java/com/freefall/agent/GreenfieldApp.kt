package com.freefall.agent

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Backdrop = Color(0xFF101216)
private val SurfaceA = Color(0xFF191D23)
private val SurfaceB = Color(0xFF242A32)
private val Quiet = Color(0xFF9BA5B2)
private val Accent = Color(0xFFFF805C)
private val Cyan = Color(0xFF9CD7E7)

private enum class Destination { CONTROL, SESSIONS, SETTINGS }

@Composable
fun GreenfieldApp() {
    var destination by remember { mutableStateOf(Destination.CONTROL) }
    var mode by remember { mutableStateOf(ControlMode.PREVIEW) }
    var instruction by remember { mutableStateOf("") }
    var sessionStarted by remember { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize(), color = Backdrop) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("FREEFALL", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.weight(1f))
                Text(if (sessionStarted) "SESSION READY" else "STANDBY", color = Quiet, fontSize = 10.sp, letterSpacing = 1.sp)
            }
            AnimatedContent(destination, modifier = Modifier.weight(1f), label = "destination") { page ->
                when (page) {
                    Destination.CONTROL -> ControlSurface(
                        mode = mode,
                        onMode = { mode = it },
                        instruction = instruction,
                        onInstruction = { instruction = it },
                        sessionStarted = sessionStarted,
                        onStart = { sessionStarted = true },
                        onStop = { sessionStarted = false }
                    )
                    Destination.SESSIONS -> EmptySurface("Sessions", "Completed sessions and verified action history will appear here.")
                    Destination.SETTINGS -> EmptySurface("Setup", "Permissions, model destinations and privacy controls will be introduced as separate, explicit setup steps.")
                }
            }
            NavigationBar(containerColor = SurfaceA) {
                NavigationBarItem(destination == Destination.CONTROL, { destination = Destination.CONTROL }, icon = { Text("◉") }, label = { Text("Control") })
                NavigationBarItem(destination == Destination.SESSIONS, { destination = Destination.SESSIONS }, icon = { Icon(Icons.Default.History, null) }, label = { Text("Sessions") })
                NavigationBarItem(destination == Destination.SETTINGS, { destination = Destination.SETTINGS }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Setup") })
            }
        }
    }
}

@Composable
private fun ControlSurface(
    mode: ControlMode,
    onMode: (ControlMode) -> Unit,
    instruction: String,
    onInstruction: (String) -> Unit,
    sessionStarted: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 22.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Spacer(Modifier.height(20.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            DropMark(active = sessionStarted, modifier = Modifier.size(116.dp))
        }
        Spacer(Modifier.height(22.dp))
        Text(if (sessionStarted) "Ready for your instruction" else "Your apps, at your direction.", color = Color.White, fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text("Start a session when you want Freefall to observe and assist in another app.", color = Quiet, fontSize = 14.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(22.dp))
        OutlinedTextField(
            value = instruction,
            onValueChange = onInstruction,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Describe what you want done…", color = Quiet) },
            minLines = 2,
            shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedBorderColor = Accent, unfocusedBorderColor = SurfaceB,
                focusedContainerColor = SurfaceA, unfocusedContainerColor = SurfaceA
            )
        )
        Spacer(Modifier.height(18.dp))
        Text("CONTROL MODE", color = Quiet, fontSize = 10.sp, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(9.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ControlMode.entries.forEach { option ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (mode == option) SurfaceB else SurfaceA)
                        .clickable { onMode(option) }.padding(13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (mode == option) Accent else Quiet))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(option.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(option.explanation, color = Quiet, fontSize = 11.sp, lineHeight = 15.sp)
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (sessionStarted) {
            OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                Icon(Icons.Default.Stop, null)
                Spacer(Modifier.width(8.dp))
                Text("Stop session")
            }
        } else {
            Button(
                onClick = onStart,
                enabled = instruction.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(54.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.White)
            ) { Text("Start session", fontWeight = FontWeight.SemiBold) }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun DropMark(active: Boolean, modifier: Modifier = Modifier) {
    val motion = rememberInfiniteTransition(label = "drop")
    val float by motion.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(2300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "float"
    )
    Canvas(modifier) {
        val center = androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2 + (if (active) 0f else (float - .5f) * 5f))
        val radius = size.minDimension * .29f
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(center.x, center.y - radius * 1.2f)
            cubicTo(center.x + radius * 1.5f, center.y - radius * .25f, center.x + radius * 1.2f, center.y + radius, center.x, center.y + radius)
            cubicTo(center.x - radius * 1.2f, center.y + radius, center.x - radius * 1.5f, center.y - radius * .25f, center.x, center.y - radius * 1.2f)
            close()
        }
        drawPath(path, Accent)
        if (active) drawCircle(Cyan.copy(alpha = .28f), radius * 1.65f, center)
        drawCircle(Color.White.copy(alpha = .2f), radius * .18f, androidx.compose.ui.geometry.Offset(center.x - radius * .25f, center.y - radius * .35f))
    }
}

@Composable
private fun EmptySurface(title: String, message: String) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text(title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        Text(message, color = Quiet, fontSize = 14.sp, lineHeight = 21.sp)
    }
}

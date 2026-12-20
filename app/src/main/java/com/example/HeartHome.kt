package com.example

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.example.live.GeminiLiveService
import com.example.live.LiveUiState
import kotlin.math.*

@Composable
private fun Glass(modifier: Modifier, click: () -> Unit, body: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .89f else 1f, spring(.46f, 365f))
    Box(modifier.graphicsLayer { scaleX = scale; scaleY = scale }
        .shadow(12.dp, CircleShape, ambientColor = Color(0x5520314B), spotColor = Color(0x5520314B))
        .clip(CircleShape)
        .background(Brush.verticalGradient(listOf(Color.White, Color(0xBFF6F8FB), Color(0xCCDDE4EF), Color(0xEEFAFCFF))))
        .border(1.dp, Brush.verticalGradient(listOf(Color.White, Color(0x66B8C3D5), Color.White)), CircleShape)
        .clickable(source, null, role = Role.Button, onClick = click),
        contentAlignment = Alignment.Center) { body() }
}

@Composable
internal fun HeartHome(state: LiveUiState, error: String, settings: () -> Unit, startStop: () -> Unit) {
    var requested by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.connected, requested) {
        if (requested && state.connected) {
            requested = false
            GeminiLiveService.listenNow()
        }
    }
    LaunchedEffect(error, state.status) {
        if (error.isNotBlank() || (!state.active && state.status != "Hazır")) requested = false
    }
    LaunchedEffect(requested, state.active) {
        if (requested && !state.active) {
            kotlinx.coroutines.delay(5000)
            requested = false
        }
    }
    val ink = Color(0xFF202531)
    Box(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding().padding(20.dp)) {
        val art = remember { HeartArt() }
        val beat = rememberInfiniteTransition()
        val time = beat.animateFloat(0f, 1f, infiniteRepeatable(tween(1000, easing = LinearEasing)))
        Canvas(Modifier.align(Alignment.Center).fillMaxWidth(.83f).heightIn(max = 410.dp).fillMaxHeight(.56f)) {
            art.draw(drawContext.canvas.nativeCanvas, size.width, size.height, time.value)
        }
        Glass(Modifier.align(Alignment.TopEnd).size(54.dp), settings) {
            Icon(Icons.Filled.Settings, "Ayarlar", tint = ink)
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            val message = when {
                !state.active && error.isNotBlank() -> error
                state.approval.isNotBlank() && state.active -> "Onay için ayarları aç"
                state.active && !state.mic -> "Mikrofon kapalı"
                state.active && state.connected -> if (state.phase == "Dinliyor") "İstediğini söyle" else state.phase
                state.active || requested -> "İstediğini söyle"
                state.status.contains("hata", true) || state.status.contains("başarısız", true) -> state.status
                else -> ""
            }
            if (message.isNotEmpty()) Text(message, Modifier.padding(bottom = 18.dp), color = ink, fontSize = 19.sp)
            Glass(Modifier.width(202.dp).height(64.dp), {
                if (!requested || state.active || error.isNotEmpty()) { requested = !state.active; startStop() }
            }) {
                Text(if (state.active) "Durdur" else "Başla", color = ink, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
            }
        }
    }
}

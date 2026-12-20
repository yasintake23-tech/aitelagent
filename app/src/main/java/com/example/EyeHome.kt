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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import com.example.live.LiveUiState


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
internal fun EyeHome(state: LiveUiState, error: String, settings: () -> Unit, startStop: () -> Unit) {
    val ink = Color(0xFF202531)
    Box(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding().padding(20.dp)) {
        val eye = remember { IrisArt() }
        var focus by remember { mutableStateOf(Offset.Zero) }
        val target by animateOffsetAsState(focus, spring(.74f, 190f))
        val motion = rememberInfiniteTransition()
        val clock = motion.animateFloat(0f, 24f, infiniteRepeatable(tween(24000, easing = LinearEasing)))
        val alert by animateFloatAsState(if(state.connected) 1f else 0f, spring(.65f, 90f))
        Canvas(Modifier.align(Alignment.Center).fillMaxWidth(.92f).heightIn(max=360.dp).fillMaxHeight(.52f)
            .pointerInput(Unit) {
                detectDragGestures(onDragEnd={focus=Offset.Zero},onDragCancel={focus=Offset.Zero}) { change, _ ->
                    focus=Offset((change.position.x/size.width*2-1).coerceIn(-1f,1f),
                        (change.position.y/size.height*2-1).coerceIn(-1f,1f))
                }
            }) {
            eye.draw(drawContext.canvas.nativeCanvas, size.width, size.height, clock.value, alert,
                if(state.active) state.phase else "",target.x,target.y)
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
                state.active -> "Bağlanıyor…"
                state.status.startsWith("Kamera") || state.status.startsWith("Yüz") || state.status.startsWith("Canlı oturum başlatılamadı") || state.status.startsWith("Yüzen panel") || state.status.contains("hata", true) || state.status.contains("başarısız", true) -> state.status
                else -> ""
            }
            if (message.isNotEmpty()) Text(message, Modifier.padding(bottom = 18.dp), color = ink, fontSize = 19.sp)
            Glass(Modifier.width(202.dp).height(64.dp), startStop) {
                Text(if (state.active) "Durdur" else "Başla", color = ink, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
            }
        }
    }
}

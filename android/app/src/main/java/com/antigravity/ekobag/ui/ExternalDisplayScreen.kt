package com.antigravity.ekobag.ui

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.antigravity.ekobag.display.H264DisplayReceiver
import com.antigravity.ekobag.display.VideoStreamStats
import com.antigravity.ekobag.model.ActiveDisplaySession

@Composable
fun ExternalDisplayScreen(
    session: ActiveDisplaySession,
    receiver: H264DisplayReceiver,
    stats: VideoStreamStats,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var trackpadMode by rememberSaveable { mutableStateOf(false) }
    var showKeyboardBar by rememberSaveable { mutableStateOf(false) }
    var textDraft by rememberSaveable { mutableStateOf("") }
    var cursorX by remember { mutableStateOf(0.5f) }
    var cursorY by remember { mutableStateOf(0.5f) }

    DisposableEffect(Unit) {
        onDispose { receiver.stop() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            receiver.start(scope, session.hostIp, session.port, holder.surface)
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            receiver.stop()
                        }
                    })
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(trackpadMode) {
                    detectTapGestures(
                        onTap = { off ->
                            if (session.mode != "phone") {
                                val nx = if (trackpadMode) cursorX else (off.x / size.width).coerceIn(0f, 1f)
                                val ny = if (trackpadMode) cursorY else (off.y / size.height).coerceIn(0f, 1f)
                                cursorX = nx
                                cursorY = ny
                                receiver.sendPointer("down", nx, ny)
                                receiver.sendPointer("up", nx, ny)
                            }
                        },
                        onLongPress = { off ->
                            if (session.mode != "phone") {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                val nx = if (trackpadMode) cursorX else (off.x / size.width).coerceIn(0f, 1f)
                                val ny = if (trackpadMode) cursorY else (off.y / size.height).coerceIn(0f, 1f)
                                receiver.sendPointer("rightClick", nx, ny)
                            }
                        }
                    )
                }
                .pointerInput(trackpadMode) {
                    detectDragGestures(
                        onDragStart = { off ->
                            if (session.mode != "phone" && !trackpadMode) {
                                val nx = (off.x / size.width).coerceIn(0f, 1f)
                                val ny = (off.y / size.height).coerceIn(0f, 1f)
                                cursorX = nx
                                cursorY = ny
                                receiver.sendPointer("down", nx, ny)
                            }
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            if (session.mode != "phone") {
                                if (trackpadMode) {
                                    cursorX = (cursorX + dragAmount.x / size.width * 1.4f).coerceIn(0f, 1f)
                                    cursorY = (cursorY + dragAmount.y / size.height * 1.4f).coerceIn(0f, 1f)
                                } else {
                                    cursorX = (change.position.x / size.width).coerceIn(0f, 1f)
                                    cursorY = (change.position.y / size.height).coerceIn(0f, 1f)
                                }
                                receiver.sendPointer("move", cursorX, cursorY)
                            }
                        },
                        onDragEnd = {
                            if (session.mode != "phone" && !trackpadMode) {
                                receiver.sendPointer("up", cursorX, cursorY)
                            }
                        }
                    )
                }
        )

        // Top-left live stats badge + Top-right close button (opposite corners)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = Color(0xCC0D101B),
                border = BorderStroke(1.dp, EkoPalette.BorderStrong)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (stats.connected) EkoPalette.Mint else EkoPalette.Amber)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = "${session.title} · ${stats.statusText}",
                        color = EkoPalette.TextPrimary,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            val closeSrc = remember { MutableInteractionSource() }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .pressBounce(closeSrc, 0.88f)
                    .clip(CircleShape)
                    .background(Color(0xD8111522))
                    .border(1.dp, EkoPalette.Coral.copy(alpha = 0.6f), CircleShape)
                    .clickable(closeSrc, null) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClose()
                    }
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Kapat", tint = EkoPalette.Coral, modifier = Modifier.size(20.dp))
            }
        }

        // Bottom opposite-corner floating controls for Mac display sessions
        if (session.mode != "phone") {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AnimatedVisibility(visible = showKeyboardBar, enter = fadeIn(), exit = fadeOut()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xE8111522),
                        border = BorderStroke(1.dp, EkoPalette.BorderStrong)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            OutlinedTextField(
                                value = textDraft,
                                onValueChange = { textDraft = it },
                                placeholder = { Text("Mac'e yazılacak metin…", fontSize = 12.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = EkoPalette.Amber,
                                    unfocusedBorderColor = EkoPalette.BorderStrong,
                                    focusedTextColor = EkoPalette.TextPrimary,
                                    unfocusedTextColor = EkoPalette.TextPrimary
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            val sendSrc = remember { MutableInteractionSource() }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(44.dp)
                                    .pressBounce(sendSrc, 0.88f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(EkoPalette.Amber)
                                    .clickable(sendSrc, null) {
                                        if (textDraft.isNotEmpty()) {
                                            receiver.sendText(textDraft)
                                            textDraft = ""
                                        }
                                    }
                            ) {
                                Icon(Icons.Rounded.Send, contentDescription = "Gönder", tint = Color(0xFF0A0C12), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val modeSrc = remember { MutableInteractionSource() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .pressBounce(modeSrc, 0.90f)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color(0xD8111522))
                            .border(1.dp, if (trackpadMode) EkoPalette.Indigo else EkoPalette.BorderStrong, RoundedCornerShape(99.dp))
                            .clickable(modeSrc, null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                trackpadMode = !trackpadMode
                            }
                            .padding(horizontal = 13.dp, vertical = 9.dp)
                    ) {
                        Icon(
                            imageVector = if (trackpadMode) Icons.Rounded.Mouse else Icons.Rounded.TouchApp,
                            contentDescription = null,
                            tint = if (trackpadMode) EkoPalette.Indigo else EkoPalette.TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (trackpadMode) "Trackpad" else "Dokunmatik",
                            color = EkoPalette.TextPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    val kbSrc = remember { MutableInteractionSource() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .pressBounce(kbSrc, 0.90f)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color(0xD8111522))
                            .border(1.dp, if (showKeyboardBar) EkoPalette.Amber else EkoPalette.BorderStrong, RoundedCornerShape(99.dp))
                            .clickable(kbSrc, null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showKeyboardBar = !showKeyboardBar
                            }
                            .padding(horizontal = 13.dp, vertical = 9.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Keyboard,
                            contentDescription = null,
                            tint = if (showKeyboardBar) EkoPalette.Amber else EkoPalette.TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Klavye",
                            color = EkoPalette.TextPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

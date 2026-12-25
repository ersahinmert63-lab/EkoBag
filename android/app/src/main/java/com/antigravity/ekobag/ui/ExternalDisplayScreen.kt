package com.antigravity.ekobag.ui

import android.app.Activity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.antigravity.ekobag.display.H264DisplayReceiver
import com.antigravity.ekobag.display.VideoStreamStats
import com.antigravity.ekobag.model.ActiveDisplaySession
import kotlin.math.abs

@Composable
fun ExternalDisplayScreen(
    session: ActiveDisplaySession,
    receiver: H264DisplayReceiver,
    stats: VideoStreamStats,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var trackpadMode by rememberSaveable { mutableStateOf(false) }
    var showKeyboardBar by rememberSaveable { mutableStateOf(false) }
    var showHud by rememberSaveable { mutableStateOf(true) }
    var textDraft by rememberSaveable { mutableStateOf("") }
    var cursorX by remember { mutableFloatStateOf(0.5f) }
    var cursorY by remember { mutableFloatStateOf(0.5f) }
    var lastTapMs by remember { mutableStateOf(0L) }

    // Keep screen awake & enable sticky immersive fullscreen while acting as external monitor
    DisposableEffect(Unit) {
        val activity = context as? Activity
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            receiver.stop()
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val aspect = if (stats.width > 0 && stats.height > 0) {
        (stats.width.toFloat() / stats.height.toFloat()).coerceIn(0.45f, 2.5f)
    } else 16f / 10f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        // Aspect-ratio locked SurfaceView for 1:1 exact touch-to-cursor mapping
        Box(
            modifier = Modifier
                .fillMaxSize()
                .aspectRatio(aspect, matchHeightConstraintsFirst = false),
            contentAlignment = Alignment.Center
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
                    .pointerInput(trackpadMode, session.mode) {
                        if (session.mode == "phone") return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startTime = System.currentTimeMillis()
                            val startPos = down.position
                            var lastPos = startPos
                            var moved = false
                            var longPressed = false
                            var twoFingerScroll = false

                            val normX = { x: Float -> (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) }
                            val normY = { y: Float -> (y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f) }

                            if (!trackpadMode) {
                                cursorX = normX(startPos.x)
                                cursorY = normY(startPos.y)
                                receiver.sendPointer("move", cursorX, cursorY)
                            }

                            var leftButtonDown = false

                            while (true) {
                                val event = awaitPointerEvent()
                                val activePointers = event.changes.filter { it.pressed }
                                if (activePointers.isEmpty()) break

                                if (activePointers.size >= 2) {
                                    // Two-finger smooth scroll wheel!
                                    twoFingerScroll = true
                                    val p0 = activePointers[0]
                                    val delta = p0.position - p0.previousPosition
                                    p0.consume()
                                    if (abs(delta.x) > 0.5f || abs(delta.y) > 0.5f) {
                                        receiver.sendPointer("scroll", cursorX, cursorY, delta.x, delta.y)
                                    }
                                    continue
                                }

                                val p = activePointers[0]
                                val delta = p.position - p.previousPosition
                                val totalDist = (p.position - startPos).getDistance()
                                lastPos = p.position

                                if (totalDist > 12f) {
                                    moved = true
                                    p.consume()
                                    if (trackpadMode) {
                                        cursorX = (cursorX + delta.x / size.width.coerceAtLeast(1) * 1.45f).coerceIn(0f, 1f)
                                        cursorY = (cursorY + delta.y / size.height.coerceAtLeast(1) * 1.45f).coerceIn(0f, 1f)
                                        receiver.sendPointer("move", cursorX, cursorY)
                                    } else {
                                        if (!leftButtonDown && !twoFingerScroll) {
                                            leftButtonDown = true
                                            receiver.sendPointer("down", cursorX, cursorY)
                                        }
                                        cursorX = normX(p.position.x)
                                        cursorY = normY(p.position.y)
                                        receiver.sendPointer("move", cursorX, cursorY)
                                    }
                                } else if (!moved && !longPressed && System.currentTimeMillis() - startTime > 520L) {
                                    longPressed = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val tx = if (trackpadMode) cursorX else normX(startPos.x)
                                    val ty = if (trackpadMode) cursorY else normY(startPos.y)
                                    receiver.sendPointer("rightClick", tx, ty)
                                }
                            }

                            if (leftButtonDown) {
                                receiver.sendPointer("up", cursorX, cursorY)
                            } else if (!moved && !longPressed && !twoFingerScroll) {
                                val now = System.currentTimeMillis()
                                val tx = if (trackpadMode) cursorX else normX(lastPos.x)
                                val ty = if (trackpadMode) cursorY else normY(lastPos.y)
                                cursorX = tx
                                cursorY = ty
                                if (now - lastTapMs < 280L) {
                                    lastTapMs = 0L
                                    receiver.sendPointer("doubleClick", tx, ty)
                                } else {
                                    lastTapMs = now
                                    receiver.sendPointer("down", tx, ty)
                                    receiver.sendPointer("up", tx, ty)
                                }
                            }
                        }
                    }
            )
        }

        // Top HUD row (collapsible)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(visible = showHud, enter = fadeIn(), exit = fadeOut()) {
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
            }
            if (!showHud) Spacer(Modifier.width(1.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val eyeSrc = remember { MutableInteractionSource() }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .pressBounce(eyeSrc, 0.88f)
                        .clip(CircleShape)
                        .background(Color(0xB8111522))
                        .border(1.dp, EkoPalette.BorderStrong, CircleShape)
                        .clickable(eyeSrc, null) { showHud = !showHud }
                ) {
                    Icon(
                        imageVector = if (showHud) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = "Arayüzü gizle/göster",
                        tint = EkoPalette.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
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
        }

        // Bottom controls (hidden when HUD collapsed)
        AnimatedVisibility(
            visible = showHud && session.mode != "phone",
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Gönder", tint = Color(0xFF0A0C12), modifier = Modifier.size(18.dp))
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

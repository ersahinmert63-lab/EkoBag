package com.antigravity.ekobag.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.Monitor
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TabletMac
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.ekobag.model.DeviceRole
import com.antigravity.ekobag.model.DisplayPosition
import com.antigravity.ekobag.model.DisplayPreset

@Composable
fun EkoBagAppScreen(
    state: EkoBagUiState,
    vm: EkoBagViewModel,
    onPickFiles: () -> Unit,
    onRequestPhoneShare: () -> Unit,
    onOpenNotificationSettings: () -> Unit
) {
    val activeSession = state.activeDisplay
    if (activeSession != null) {
        ExternalDisplayScreen(
            session = activeSession,
            receiver = vm.displayReceiver,
            stats = state.videoStats,
            onClose = { vm.closeDisplaySession() }
        )
        return
    }

    val haptic = LocalHapticFeedback.current
    val isWide = LocalConfiguration.current.screenWidthDp >= 600
    var urlDraft by rememberSaveable { mutableStateOf("") }
    var ipDraft by rememberSaveable(state.manualHostIp) { mutableStateOf(state.manualHostIp) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EkoPalette.Bg)
    ) {
        LivingAuraBackdrop(connected = state.isConnected)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = if (isWide) 920.dp else 680.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 14.dp,
                    bottom = 112.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                item(key = "header", contentType = "header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "EkoBağ",
                                    color = EkoPalette.TextPrimary,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "v1.2",
                                    color = EkoPalette.Amber,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(EkoPalette.Amber.copy(alpha = 0.18f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = state.connectionTypeLabel,
                                color = if (state.isConnected) EkoPalette.Mint else EkoPalette.TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        ConnectionOrb(connected = state.isConnected)
                    }
                }

                // Device Role Switcher (Xiaomi Pad 8 / Oppo Find N5)
                item(key = "role", contentType = "role") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        RoleCard(
                            title = "Xiaomi Pad 8",
                            subtitle = "Harici Ekran Modu",
                            icon = Icons.Rounded.TabletMac,
                            selected = state.role == DeviceRole.PAD,
                            accent = EkoPalette.Amber,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.setRole(DeviceRole.PAD)
                            },
                            modifier = Modifier.weight(1f)
                        )
                        RoleCard(
                            title = "Oppo Find N5",
                            subtitle = "Ekosistem & Yayın",
                            icon = Icons.Rounded.PhoneAndroid,
                            selected = state.role == DeviceRole.PHONE,
                            accent = EkoPalette.Indigo,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.setRole(DeviceRole.PHONE)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // External Display & Screen Mirroring Card
                item(key = "display", contentType = "display") {
                    GlassCard {
                        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Icon(Icons.Rounded.Monitor, contentDescription = null, tint = EkoPalette.Amber, modifier = Modifier.size(18.dp))
                                    Text("Harici Ekran & Yansıtma", color = EkoPalette.TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    text = "USB-C kablosu takılıyken 3:2 Retina ve 45–50 Mbps kalite otomatik açılır.",
                                    color = EkoPalette.TextMuted,
                                    fontSize = 11.sp
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                DisplayPreset.entries.forEach { preset ->
                                    val selected = state.selectedPreset == preset
                                    val pSrc = remember { MutableInteractionSource() }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pressBounce(pSrc, 0.96f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (selected) EkoPalette.Amber.copy(alpha = 0.18f) else EkoPalette.Pill)
                                            .border(1.dp, if (selected) EkoPalette.Amber else EkoPalette.Border, RoundedCornerShape(12.dp))
                                            .clickable(pSrc, null) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                vm.setPreset(preset)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 9.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = preset.labelTr,
                                                color = if (selected) EkoPalette.Amber else EkoPalette.TextPrimary,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = preset.subtitleTr,
                                                color = EkoPalette.TextMuted,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                        if (selected) {
                                            Box(
                                                modifier = Modifier
                                                    .size(9.dp)
                                                    .clip(RoundedCornerShape(99.dp))
                                                    .background(EkoPalette.Amber)
                                            )
                                        }
                                    }
                                }
                            }

                            // Interactive 4-Way Monitor Placement Diagram
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(EkoPalette.Pill.copy(alpha = 0.65f))
                                    .border(1.dp, EkoPalette.Border, RoundedCornerShape(14.dp))
                                    .padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text(
                                    text = "Tablet Mac'in Hangi Tarafında?",
                                    color = EkoPalette.TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Mac faresi seçtiğin kenardan doğrudan tablete geçer.",
                                    color = EkoPalette.TextMuted,
                                    fontSize = 10.5.sp
                                )
                                PositionChip(
                                    pos = DisplayPosition.TOP,
                                    selected = state.displayPosition == DisplayPosition.TOP,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        vm.setDisplayPosition(DisplayPosition.TOP)
                                    }
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    PositionChip(
                                        pos = DisplayPosition.LEFT,
                                        selected = state.displayPosition == DisplayPosition.LEFT,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            vm.setDisplayPosition(DisplayPosition.LEFT)
                                        }
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color.White.copy(alpha = 0.08f))
                                            .border(1.dp, EkoPalette.BorderStrong, RoundedCornerShape(10.dp))
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        Icon(Icons.Rounded.LaptopMac, contentDescription = null, tint = EkoPalette.TextPrimary, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("MacBook", color = EkoPalette.TextPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                    PositionChip(
                                        pos = DisplayPosition.RIGHT,
                                        selected = state.displayPosition == DisplayPosition.RIGHT,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            vm.setDisplayPosition(DisplayPosition.RIGHT)
                                        }
                                    )
                                }
                                PositionChip(
                                    pos = DisplayPosition.BOTTOM,
                                    selected = state.displayPosition == DisplayPosition.BOTTOM,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        vm.setDisplayPosition(DisplayPosition.BOTTOM)
                                    }
                                )
                            }

                            // Opposite-corner display actions with concise clarity
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val mSrc = remember { MutableInteractionSource() }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .pressBounce(mSrc, 0.91f)
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(EkoPalette.Pill)
                                        .border(1.dp, EkoPalette.Indigo.copy(alpha = 0.55f), RoundedCornerShape(13.dp))
                                        .clickable(mSrc, null) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            vm.startMacDisplay("mirror")
                                        }
                                        .padding(horizontal = 13.dp, vertical = 10.dp)
                                ) {
                                    Icon(Icons.Rounded.Cast, contentDescription = null, tint = EkoPalette.Indigo, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Mac Yansıt", color = EkoPalette.Indigo, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }

                                val vSrc = remember { MutableInteractionSource() }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .pressBounce(vSrc, 0.91f)
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(EkoPalette.Amber)
                                        .clickable(vSrc, null) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            vm.startMacDisplay("virtual")
                                        }
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Icon(Icons.Rounded.Monitor, contentDescription = null, tint = Color(0xFF0A0C12), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Mac 2. Ekranı Başlat", color = Color(0xFF0A0C12), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            // Oppo screen share toggle (Phone -> Tablet direct)
                            val shSrc = remember { MutableInteractionSource() }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pressBounce(shSrc, 0.95f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (state.isSharingOwnScreen) EkoPalette.Coral.copy(alpha = 0.16f) else EkoPalette.Pill)
                                    .border(1.dp, if (state.isSharingOwnScreen) EkoPalette.Coral else EkoPalette.Border, RoundedCornerShape(12.dp))
                                    .clickable(shSrc, null) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (state.isSharingOwnScreen) vm.stopOwnScreenBroadcast() else onRequestPhoneShare()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (state.isSharingOwnScreen) "Ekran Paylaşımını Durdur" else "Bu Cihazın Ekranını Yayınla",
                                        color = if (state.isSharingOwnScreen) EkoPalette.Coral else EkoPalette.TextPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = state.phoneShareStatus,
                                        color = EkoPalette.TextMuted,
                                        fontSize = 10.5.sp
                                    )
                                }
                                Icon(
                                    imageVector = if (state.isSharingOwnScreen) Icons.Rounded.Stop else Icons.Rounded.Cast,
                                    contentDescription = null,
                                    tint = if (state.isSharingOwnScreen) EkoPalette.Coral else EkoPalette.Mint,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Connection & LAN Peers Card
                item(key = "peers", contentType = "peers") {
                    GlassCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Icon(Icons.Rounded.Devices, contentDescription = null, tint = EkoPalette.Mint, modifier = Modifier.size(18.dp))
                                    Text("Cihazlar & Bağlantı", color = EkoPalette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                }
                                val usbSrc = remember { MutableInteractionSource() }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .pressBounce(usbSrc, 0.90f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(EkoPalette.Mint.copy(alpha = 0.16f))
                                        .border(1.dp, EkoPalette.Mint.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                        .clickable(usbSrc, null) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            vm.connectToHost("127.0.0.1")
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Icon(Icons.Rounded.Usb, contentDescription = null, tint = EkoPalette.Mint, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("USB Kablo", color = EkoPalette.Mint, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = ipDraft,
                                    onValueChange = {
                                        ipDraft = it
                                        vm.setManualHostIp(it)
                                    },
                                    placeholder = { Text("Mac IP (ör. 192.168.1.25)", fontSize = 12.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = EkoPalette.Mint,
                                        unfocusedBorderColor = EkoPalette.BorderStrong,
                                        focusedTextColor = EkoPalette.TextPrimary,
                                        unfocusedTextColor = EkoPalette.TextPrimary
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                val cSrc = remember { MutableInteractionSource() }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .pressBounce(cSrc, 0.90f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (state.isConnected) EkoPalette.Coral else EkoPalette.Mint)
                                        .clickable(cSrc, null) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (state.isConnected) vm.disconnect() else vm.connectToHost(ipDraft)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 15.dp)
                                ) {
                                    Text(
                                        text = if (state.isConnected) "Kes" else "Bağlan",
                                        color = if (state.isConnected) Color.White else Color(0xFF0A0C12),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            if (state.peers.isEmpty()) {
                                Text(
                                    text = "Aynı Wi-Fi'da Mac veya diğer Android cihaz bekleniyor…",
                                    color = EkoPalette.TextMuted,
                                    fontSize = 11.5.sp
                                )
                            } else {
                                state.peers.forEach { peer ->
                                    val pSrc = remember { MutableInteractionSource() }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .pressBounce(pSrc, 0.96f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(EkoPalette.Pill)
                                            .border(1.dp, EkoPalette.Border, RoundedCornerShape(12.dp))
                                            .clickable(pSrc, null) {
                                                if (peer.platform == "mac") vm.connectToHost(peer.ipAddress, peer.controlPort)
                                                else vm.openPeerPhoneStream(peer)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${peer.name} · ${peer.platformLabelTr}", color = EkoPalette.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            Text("${peer.ipAddress} · Pil %${peer.battery}${if (peer.charging) " ⚡" else ""}", color = EkoPalette.TextMuted, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                                        }
                                        Text(
                                            text = if (peer.platform == "mac") "Bağlan" else "Ekranı Aç",
                                            color = if (peer.platform == "mac") EkoPalette.Mint else EkoPalette.Indigo,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Clipboard & Quick Link Card
                item(key = "clipboard", contentType = "clipboard") {
                    GlassCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = EkoPalette.Indigo, modifier = Modifier.size(18.dp))
                                    Text("Ortak Pano & Hızlı Link", color = EkoPalette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                }
                                val cbSrc = remember { MutableInteractionSource() }
                                Box(
                                    modifier = Modifier
                                        .pressBounce(cbSrc, 0.90f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(EkoPalette.Indigo.copy(alpha = 0.18f))
                                        .border(1.dp, EkoPalette.Indigo.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                        .clickable(cbSrc, null) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            vm.sendCurrentClipboard()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text("Panoyu Gönder", color = EkoPalette.Indigo, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = urlDraft,
                                    onValueChange = { urlDraft = it },
                                    placeholder = { Text("https://… link gönder", fontSize = 12.sp) },
                                    leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null, tint = EkoPalette.TextMuted, modifier = Modifier.size(16.dp)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = EkoPalette.Indigo,
                                        unfocusedBorderColor = EkoPalette.BorderStrong,
                                        focusedTextColor = EkoPalette.TextPrimary,
                                        unfocusedTextColor = EkoPalette.TextPrimary
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                val sendSrc = remember { MutableInteractionSource() }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .pressBounce(sendSrc, 0.88f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(EkoPalette.Indigo)
                                        .clickable(sendSrc, null) {
                                            vm.sendUrl(urlDraft)
                                            urlDraft = ""
                                        }
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Gönder", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }

                            state.clipboardHistory.take(3).forEach { cb ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(EkoPalette.Pill)
                                        .padding(10.dp)
                                ) {
                                    Text(cb.senderName, color = EkoPalette.Amber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    Text(cb.text, color = EkoPalette.TextPrimary, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                // File Transfer History Card
                item(key = "transfers", contentType = "transfers") {
                    GlassCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Dosya Transferleri", color = EkoPalette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (state.transfers.isEmpty()) {
                                Text("Alınan ve gönderilen dosyalar burada listelenir.", color = EkoPalette.TextMuted, fontSize = 11.5.sp)
                            } else {
                                state.transfers.take(5).forEach { t ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(EkoPalette.Pill)
                                            .clickable(enabled = t.completed && t.incoming) { vm.openReceivedFile(t) }
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(
                                                text = "${if (t.incoming) "↓" else "↑"} ${t.fileName}",
                                                color = EkoPalette.TextPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = if (t.completed) "Tamam" else "%${(t.progress * 100f).toInt()}",
                                                color = if (t.completed) EkoPalette.Mint else EkoPalette.Amber,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        LinearProgressIndicator(
                                            progress = { t.progress },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(99.dp)),
                                            color = if (t.completed) EkoPalette.Mint else EkoPalette.Amber,
                                            trackColor = EkoPalette.BorderStrong
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Notifications Sync Card
                item(key = "notifs", contentType = "notifs") {
                    GlassCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = EkoPalette.Amber, modifier = Modifier.size(18.dp))
                                    Text("Bildirim Köprüsü", color = EkoPalette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                }
                                if (state.notifications.isNotEmpty()) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "Temizle",
                                        tint = EkoPalette.TextMuted,
                                        modifier = Modifier
                                            .size(19.dp)
                                            .clickable { vm.clearNotifications() }
                                    )
                                }
                            }

                            AnimatedVisibility(visible = !state.notificationAccessEnabled, enter = fadeIn(), exit = fadeOut()) {
                                val permSrc = remember { MutableInteractionSource() }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .pressBounce(permSrc, 0.94f)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(EkoPalette.Amber.copy(alpha = 0.14f))
                                        .border(1.dp, EkoPalette.Amber.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
                                        .clickable(permSrc, null, onClick = onOpenNotificationSettings)
                                        .padding(horizontal = 12.dp, vertical = 9.dp)
                                ) {
                                    Text("Bildirimleri Mac & Tablet'e iletmek için izin ver", color = EkoPalette.Amber, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    Text("Aç →", color = EkoPalette.Amber, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            if (state.notifications.isEmpty()) {
                                Text("Bildirimler burada canlı listelenir.", color = EkoPalette.TextMuted, fontSize = 11.5.sp)
                            } else {
                                state.notifications.take(5).forEach { n ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(EkoPalette.Pill)
                                            .padding(10.dp)
                                    ) {
                                        Text("${n.appName} · ${n.senderName}", color = EkoPalette.Indigo, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        Text(n.title, color = EkoPalette.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text(n.body, color = EkoPalette.TextSecondary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Opposite-Corner Action Dock (Sol alt: Dosya Gönder · Sağ alt: Mac 2. Ekran)
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xFA101420),
                border = BorderStroke(1.dp, EkoPalette.BorderStrong),
                shadowElevation = 20.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = if (isWide) 920.dp else 680.dp)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val fileSrc = remember { MutableInteractionSource() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .pressBounce(fileSrc, 0.91f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(EkoPalette.Pill)
                            .border(1.dp, EkoPalette.Mint.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                            .clickable(fileSrc, null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPickFiles()
                            }
                            .padding(horizontal = 15.dp, vertical = 12.dp)
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = EkoPalette.Mint, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Dosya Gönder", color = EkoPalette.TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }

                    val screenSrc = remember { MutableInteractionSource() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .pressBounce(screenSrc, 0.90f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(EkoPalette.Amber)
                            .clickable(screenSrc, null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.startMacDisplay("virtual")
                            }
                            .padding(horizontal = 17.dp, vertical = 12.dp)
                    ) {
                        Icon(Icons.Rounded.Monitor, contentDescription = null, tint = Color(0xFF0A0C12), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("2. Ekranı Aç", color = Color(0xFF0A0C12), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun PositionChip(
    pos: DisplayPosition,
    selected: Boolean,
    onClick: () -> Unit
) {
    val src = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .pressBounce(src, 0.90f)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) EkoPalette.Amber else EkoPalette.Card)
            .border(1.dp, if (selected) EkoPalette.Amber else EkoPalette.BorderStrong, RoundedCornerShape(9.dp))
            .clickable(src, null, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp)
    ) {
        Text(
            text = pos.labelTr,
            color = if (selected) Color(0xFF0A0C12) else EkoPalette.TextPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun GlassCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = EkoPalette.Card,
        border = BorderStroke(1.dp, EkoPalette.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.padding(14.dp)) {
            content()
        }
    }
}

@Composable
private fun RoleCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val src = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (selected) accent.copy(alpha = 0.16f) else EkoPalette.Card, label = "rBg")
    val border by animateColorAsState(if (selected) accent else EkoPalette.Border, label = "rBorder")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .pressBounce(src, 0.94f)
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .border(1.4.dp, border, RoundedCornerShape(18.dp))
            .clickable(src, null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (selected) accent.copy(alpha = 0.22f) else EkoPalette.Pill)
        ) {
            Icon(icon, contentDescription = null, tint = if (selected) accent else EkoPalette.TextSecondary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, color = EkoPalette.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = if (selected) accent else EkoPalette.TextMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

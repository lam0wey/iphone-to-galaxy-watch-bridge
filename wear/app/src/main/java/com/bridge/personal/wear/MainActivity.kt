package com.bridge.personal.wear

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhonelinkRing
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Reply
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Card
import androidx.wear.compose.material.CardDefaults
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import com.bridge.personal.wear.ble.AmsClient
import com.bridge.personal.wear.ble.AncsNotification
import com.bridge.personal.wear.ble.BridgeForegroundService
import com.bridge.personal.wear.ble.BridgeRepository
import com.bridge.personal.wear.ble.ConnectionState
import com.bridge.personal.wear.ble.MediaState
import com.bridge.personal.wear.ui.AppRegistry
import androidx.compose.material.icons.rounded.Watch
import com.bridge.personal.wear.ui.CameraViewfinderScreen
import com.bridge.personal.wear.ui.GalleryScreen
import com.bridge.personal.wear.ui.HealthScreen
import com.bridge.personal.wear.ui.WatchColors
import com.bridge.personal.wear.ui.WatchFaceScreen

private enum class WatchTab { HOME, GALLERY, ALARMS, HEALTH, WATCHFACE, CAMERA }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BridgeWatchApp()
        }
    }
}

@Composable
fun BridgeWatchApp() {
    val context = LocalContext.current
    val connectionState by BridgeRepository.connectionState.collectAsState()
    val deviceName by BridgeRepository.connectedDeviceName.collectAsState()
    val iphoneBattery by BridgeRepository.iphoneBattery.collectAsState()
    val notifications by BridgeRepository.notifications.collectAsState()
    val media by BridgeRepository.mediaState.collectAsState()
    val photoProgress by BridgeRepository.photoProgress.collectAsState()
    val clipboardText by BridgeRepository.clipboardText.collectAsState()
    val alarms by BridgeRepository.alarms.collectAsState()
    val isFindingWatch by BridgeRepository.isFindingWatch.collectAsState()
    val muteAll by BridgeRepository.muteAll.collectAsState()

    var currentTab by remember { mutableStateOf(WatchTab.HOME) }
    var findingIphone by remember { mutableStateOf(false) }

    val requiredPermissions = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_ADVERTISE)
            add(Manifest.permission.BLUETOOTH_CONNECT)
            add(Manifest.permission.BLUETOOTH_SCAN)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
        add(Manifest.permission.BODY_SENSORS)
        add(Manifest.permission.ACTIVITY_RECOGNITION)
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.all { it }) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, BridgeForegroundService::class.java)
            )
        }
    }

    LaunchedEffect(Unit) {
        val missing = requiredPermissions.any {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing) {
            permLauncher.launch(requiredPermissions.toTypedArray())
        } else if (connectionState == ConnectionState.STOPPED) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, BridgeForegroundService::class.java)
            )
        }
    }

    MaterialTheme {
        Scaffold(timeText = { TimeText() }) {
            when (currentTab) {
                WatchTab.GALLERY -> GalleryScreen(onBack = { currentTab = WatchTab.HOME })
                WatchTab.HEALTH -> HealthScreen(onBack = { currentTab = WatchTab.HOME })
                WatchTab.WATCHFACE -> WatchFaceScreen(onBack = { currentTab = WatchTab.HOME })
                WatchTab.CAMERA -> CameraViewfinderScreen(onBack = { currentTab = WatchTab.HOME })
                WatchTab.ALARMS -> {
                    ScalingLazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(WatchColors.BgBlack),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        item {
                            Button(
                                onClick = { currentTab = WatchTab.HOME },
                                colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
                            }
                        }
                        if (alarms.isEmpty()) {
                            item {
                                Text(
                                    "Нет будильников.\nСоздайте в iOS Bridge.",
                                    style = MaterialTheme.typography.caption2,
                                    color = WatchColors.TextSecondary,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        } else {
                            items(alarms, key = { it.id }) { alarm ->
                                Card(
                                    onClick = {},
                                    backgroundPainter = CardDefaults.cardBackgroundPainter(
                                        startBackgroundColor = WatchColors.SurfaceCard,
                                        endBackgroundColor = WatchColors.SurfaceCard
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text(
                                                text = "%02d:%02d".format(alarm.hour, alarm.minute),
                                                style = MaterialTheme.typography.title2,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = alarm.label,
                                                style = MaterialTheme.typography.caption2,
                                                color = if (alarm.enabled) WatchColors.AccentGreen else WatchColors.TextSecondary
                                            )
                                        }
                                        Icon(
                                            imageVector = if (alarm.vibrateOnly) Icons.Rounded.Vibration else Icons.Rounded.NotificationsActive,
                                            contentDescription = null,
                                            tint = if (alarm.enabled) WatchColors.AccentBlue else WatchColors.TextSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                WatchTab.HOME -> {
                    ScalingLazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(WatchColors.BgBlack),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (isFindingWatch) {
                            item {
                                Button(
                                    onClick = { BridgeForegroundService.activeInstance?.stopFindWatch() },
                                    colors = ButtonDefaults.primaryButtonColors(backgroundColor = WatchColors.AccentRed),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp)
                                ) {
                                    Text("Я тут! (Стоп)", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        item {
                            StatusPill(
                                state = connectionState,
                                deviceName = deviceName,
                                iphoneBatteryPercent = iphoneBattery.percent,
                                onToggle = {
                                    val intent = Intent(context, BridgeForegroundService::class.java)
                                    if (connectionState == ConnectionState.STOPPED) {
                                        ContextCompat.startForegroundService(context, intent)
                                    } else {
                                        context.stopService(intent)
                                    }
                                }
                            )
                        }

                        if (photoProgress != null && photoProgress!!.status != "verified") {
                            item {
                                val pct = if (photoProgress!!.totalBytes > 0) {
                                    (photoProgress!!.receivedBytes * 100 / photoProgress!!.totalBytes).toInt()
                                } else 0
                                Text(
                                    text = "Фото: $pct%",
                                    style = MaterialTheme.typography.caption2,
                                    color = WatchColors.AccentBlue,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }

                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    DockIconButton(
                                        icon = Icons.Rounded.Favorite,
                                        tint = WatchColors.AccentRed,
                                        onClick = { currentTab = WatchTab.HEALTH }
                                    )
                                    DockIconButton(
                                        icon = Icons.Rounded.PhotoLibrary,
                                        tint = WatchColors.AccentBlue,
                                        onClick = { currentTab = WatchTab.GALLERY }
                                    )
                                    DockIconButton(
                                        icon = Icons.Rounded.CameraAlt,
                                        tint = Color.White,
                                        onClick = { currentTab = WatchTab.CAMERA }
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    DockIconButton(
                                        icon = Icons.Rounded.Watch,
                                        tint = Color(0xFF38BDF8),
                                        onClick = { currentTab = WatchTab.WATCHFACE }
                                    )
                                    DockIconButton(
                                        icon = Icons.Rounded.Alarm,
                                        tint = WatchColors.AccentAmber,
                                        onClick = { currentTab = WatchTab.ALARMS }
                                    )
                                    DockIconButton(
                                        icon = Icons.Rounded.PhonelinkRing,
                                        tint = if (findingIphone) Color.White else WatchColors.AccentGreen,
                                        background = if (findingIphone) WatchColors.AccentRed else WatchColors.SurfaceCard,
                                        onClick = {
                                            findingIphone = !findingIphone
                                            BridgeForegroundService.activeInstance?.sendFindIphone(findingIphone)
                                        }
                                    )
                                    DockIconButton(
                                        icon = if (muteAll) Icons.Rounded.NotificationsOff else Icons.Rounded.NotificationsActive,
                                        tint = if (muteAll) Color.White else WatchColors.TextSecondary,
                                        background = if (muteAll) WatchColors.AccentRed else WatchColors.SurfaceCard,
                                        onClick = { BridgeForegroundService.activeInstance?.toggleMuteAllFromWatch() }
                                    )
                                }
                            }
                        }

                        item {
                            var brightness by remember {
                                mutableStateOf(
                                    runCatching {
                                        android.provider.Settings.System.getInt(
                                            context.contentResolver,
                                            android.provider.Settings.System.SCREEN_BRIGHTNESS
                                        )
                                    }.getOrDefault(140)
                                )
                            }
                            val canWrite = android.provider.Settings.System.canWrite(context)
                            Card(
                                onClick = {
                                    if (!canWrite) {
                                        val i = Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                                            data = android.net.Uri.parse("package:${context.packageName}")
                                        }
                                        context.startActivity(i)
                                    }
                                },
                                backgroundPainter = CardDefaults.cardBackgroundPainter(
                                    startBackgroundColor = WatchColors.SurfaceCard,
                                    endBackgroundColor = WatchColors.SurfaceCard
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (canWrite) "Яркость ${(brightness * 100 / 255).coerceIn(5, 100)}%" else "Яркость (разрешить)",
                                        color = Color.White,
                                        fontSize = 11.sp
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = "−",
                                            color = Color(0xFF38BDF8),
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.12f))
                                                .clickable {
                                                    brightness = (brightness - 38).coerceIn(15, 255)
                                                    val cmd = org.json.JSONObject().put("action", "setBrightness").put("value", brightness).toString().toByteArray()
                                                    com.bridge.personal.wear.ble.DeviceControlHandler.handleCommand(context, cmd)
                                                }
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                        Text(
                                            text = "+",
                                            color = Color(0xFF38BDF8),
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.12f))
                                                .clickable {
                                                    brightness = (brightness + 38).coerceIn(15, 255)
                                                    val cmd = org.json.JSONObject().put("action", "setBrightness").put("value", brightness).toString().toByteArray()
                                                    com.bridge.personal.wear.ble.DeviceControlHandler.handleCommand(context, cmd)
                                                }
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (clipboardText.isNotBlank()) {
                            item {
                                Card(
                                    onClick = {},
                                    backgroundPainter = CardDefaults.cardBackgroundPainter(
                                        startBackgroundColor = WatchColors.SurfaceCard,
                                        endBackgroundColor = WatchColors.SurfaceCard
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = clipboardText,
                                        style = MaterialTheme.typography.caption2,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        if (media.trackTitle.isNotBlank() || media.playerName.isNotBlank()) {
                            item {
                                MediaCard(media = media)
                            }
                        }

                        if (notifications.isEmpty()) {
                            item {
                                Text(
                                    text = "Нет уведомлений",
                                    style = MaterialTheme.typography.caption2,
                                    color = WatchColors.TextSecondary,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        } else {
                            items(notifications, key = { it.uid }) { notif ->
                                NotificationCard(notif = notif)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockIconButton(
    icon: ImageVector,
    tint: Color,
    background: Color = WatchColors.SurfaceCard,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun StatusPill(
    state: ConnectionState,
    deviceName: String?,
    iphoneBatteryPercent: Int,
    onToggle: () -> Unit
) {
    val batSuffix = if (iphoneBatteryPercent >= 0) " • $iphoneBatteryPercent%" else ""
    val (label, dotColor) = when (state) {
        ConnectionState.CONNECTED -> "${deviceName ?: "iPhone"}$batSuffix" to WatchColors.AccentGreen
        ConnectionState.ADVERTISING -> "Поиск iPhone..." to WatchColors.AccentBlue
        ConnectionState.STOPPED -> "Запустить мост" to WatchColors.TextSecondary
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(WatchColors.SurfaceCard)
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.caption2,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MediaCard(media: MediaState) {
    Card(
        onClick = { BridgeForegroundService.activeInstance?.sendMediaCommand(AmsClient.CMD_TOGGLE_PLAY_PAUSE) },
        backgroundPainter = CardDefaults.cardBackgroundPainter(
            startBackgroundColor = WatchColors.SurfaceCard,
            endBackgroundColor = WatchColors.SurfaceCard
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Column {
            Text(
                text = media.trackTitle.ifBlank { media.playerName },
                style = MaterialTheme.typography.title3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (media.trackArtist.isNotBlank()) {
                Text(
                    text = media.trackArtist,
                    style = MaterialTheme.typography.caption2,
                    color = WatchColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Button(
                    onClick = { BridgeForegroundService.activeInstance?.sendMediaCommand(AmsClient.CMD_PREVIOUS_TRACK) },
                    colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceElevated),
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Prev", modifier = Modifier.size(18.dp))
                }
                Button(
                    onClick = { BridgeForegroundService.activeInstance?.sendMediaCommand(AmsClient.CMD_TOGGLE_PLAY_PAUSE) },
                    colors = ButtonDefaults.primaryButtonColors(backgroundColor = WatchColors.AccentBlue),
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        if (media.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = "Play/Pause",
                        modifier = Modifier.size(20.dp)
                    )
                }
                Button(
                    onClick = { BridgeForegroundService.activeInstance?.sendMediaCommand(AmsClient.CMD_NEXT_TRACK) },
                    colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceElevated),
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun NotificationCard(notif: AncsNotification) {
    val meta = AppRegistry.resolve(notif.appId)

    Card(
        onClick = {},
        backgroundPainter = CardDefaults.cardBackgroundPainter(
            startBackgroundColor = WatchColors.SurfaceCard,
            endBackgroundColor = WatchColors.SurfaceCard
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color(meta.colorHex)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = meta.icon,
                        contentDescription = meta.displayName,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = meta.displayName,
                    style = MaterialTheme.typography.caption2,
                    color = WatchColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (notif.appId.isNotBlank()) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsOff,
                        contentDescription = "Mute",
                        tint = WatchColors.TextSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable {
                                BridgeForegroundService.activeInstance?.muteAppFromWatch(notif.appId)
                            }
                    )
                }
            }
            if (notif.title.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = notif.title,
                    style = MaterialTheme.typography.title3,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val body = notif.message.ifBlank { notif.subtitle }
            if (body.isNotBlank()) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.body2,
                    color = Color(0xFFE5E5EA),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = {
                        BridgeForegroundService.activeInstance?.performAncsAction(notif.uid, positive = false)
                    },
                    colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceElevated),
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                ) {
                    Text("Скрыть", style = MaterialTheme.typography.caption2)
                }
                if (notif.hasPositiveAction) {
                    Button(
                        onClick = {
                            BridgeForegroundService.activeInstance?.performAncsAction(notif.uid, positive = true)
                        },
                        colors = ButtonDefaults.primaryButtonColors(backgroundColor = WatchColors.AccentBlue),
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                    ) {
                        Text("Ок", style = MaterialTheme.typography.caption2)
                    }
                }
            }
        }
    }
}

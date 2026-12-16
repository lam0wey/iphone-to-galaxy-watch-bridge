package com.bridge.personal.wear.ui

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.bridge.personal.wear.ble.BridgeForegroundService
import com.bridge.personal.wear.ble.BridgeRepository

@Composable
fun HealthScreen(onBack: () -> Unit) {
    val summary by BridgeRepository.healthSummary.collectAsState()
    val hr by BridgeRepository.latestHeartRate.collectAsState()
    val spo2 by BridgeRepository.latestSpO2.collectAsState()
    val workoutActive by BridgeRepository.isWorkoutActive.collectAsState()
    val workoutType by BridgeRepository.activeWorkoutType.collectAsState()
    val sensorMgr = BridgeForegroundService.activeInstance?.samsungSensorManager
    val measureState by (sensorMgr?.measureState?.collectAsState() ?: remember { androidx.compose.runtime.mutableStateOf(com.bridge.personal.wear.health.SensorMeasureState()) })
    val isSleepTracking by (sensorMgr?.isSleepTracking?.collectAsState() ?: remember { androidx.compose.runtime.mutableStateOf(false) })

    val stepProgress = (summary.totalSteps / 10_000f).coerceIn(0f, 1f)

    ScalingLazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(WatchColors.BgBlack),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Button(
                onClick = onBack,
                colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                modifier = Modifier.size(38.dp)
            ) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
            }
        }

        item {
            Box(
                modifier = Modifier
                    .padding(vertical = 6.dp)
                    .size(116.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    progress = stepProgress,
                    modifier = Modifier.fillMaxSize(),
                    indicatorColor = WatchColors.AccentGreen,
                    trackColor = WatchColors.SurfaceCard,
                    strokeWidth = 7.dp
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${summary.totalSteps}",
                        style = MaterialTheme.typography.title2,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "${summary.activeCalories} ккал",
                        style = MaterialTheme.typography.caption2,
                        color = WatchColors.AccentAmber
                    )
                }
            }
        }

        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Icon(
                    Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = WatchColors.AccentRed,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = buildString {
                        append(if (hr > 0) "$hr уд/мин" else "— уд/мин")
                        if (spo2 > 0) append(" • $spo2%")
                    },
                    style = MaterialTheme.typography.caption1,
                    color = Color.White
                )
            }
        }

        item {
            if (workoutActive) {
                Button(
                    onClick = { BridgeForegroundService.activeInstance?.stopWorkout() },
                    colors = ButtonDefaults.primaryButtonColors(backgroundColor = WatchColors.AccentRed),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                ) {
                    Text("Стоп: ${workoutType ?: "Тренировка"}", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { BridgeForegroundService.activeInstance?.startWorkout("running") },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Icon(Icons.Rounded.DirectionsRun, contentDescription = "Бег", tint = WatchColors.AccentGreen)
                        }
                        Button(
                            onClick = { BridgeForegroundService.activeInstance?.startWorkout("walking") },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Icon(Icons.Rounded.DirectionsWalk, contentDescription = "Ходьба", tint = WatchColors.AccentBlue)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { BridgeForegroundService.activeInstance?.startWorkout("strength") },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Icon(Icons.Rounded.FitnessCenter, contentDescription = "Зал", tint = WatchColors.AccentAmber)
                        }
                        Button(
                            onClick = { BridgeForegroundService.activeInstance?.startWorkout("cycling") },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Icon(Icons.Rounded.DirectionsBike, contentDescription = "Вело", tint = Color.White)
                        }
                    }
                }
            }
        }
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("BioActive Датчики", style = MaterialTheme.typography.caption2, color = WatchColors.AccentBlue)
                if (measureState.countdownSec > 0) {
                    Text(
                        text = "${measureState.countdownSec}",
                        style = MaterialTheme.typography.display2,
                        fontWeight = FontWeight.Bold,
                        color = WatchColors.AccentAmber
                    )
                }
                if (measureState.statusText.isNotBlank()) {
                    Text(
                        text = measureState.statusText,
                        style = MaterialTheme.typography.caption2,
                        color = if (measureState.isMeasuring) WatchColors.AccentAmber else WatchColors.AccentGreen
                    )
                }
                if (measureState.hintText.isNotBlank() && measureState.isMeasuring) {
                    Text(
                        text = measureState.hintText,
                        style = MaterialTheme.typography.caption3,
                        color = WatchColors.TextSecondary
                    )
                }
                if (measureState.isMeasuring) {
                    Button(
                        onClick = { sensorMgr?.stopActiveMeasurement() },
                        colors = ButtonDefaults.primaryButtonColors(backgroundColor = WatchColors.AccentRed),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Стоп (${measureState.activeSensor})") }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { sensorMgr?.measureEcg() },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) { Text("ЭКГ", style = MaterialTheme.typography.caption2) }
                        Button(
                            onClick = { sensorMgr?.measureBia() },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) { Text("BIA", style = MaterialTheme.typography.caption2) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { sensorMgr?.measureSpO2() },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) { Text("SpO2", style = MaterialTheme.typography.caption2) }
                        Button(
                            onClick = { sensorMgr?.measureSkinTemp() },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) { Text("Темп", style = MaterialTheme.typography.caption2) }
                        Button(
                            onClick = { sensorMgr?.measureHrv() },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) { Text("HRV", style = MaterialTheme.typography.caption2) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { sensorMgr?.measurePpgAndResp() },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) { Text("Дых", style = MaterialTheme.typography.caption2) }
                        Button(
                            onClick = { sensorMgr?.measureSweatLoss() },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) { Text("Пот", style = MaterialTheme.typography.caption2) }
                        Button(
                            onClick = { sensorMgr?.measureEda() },
                            colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) { Text("EDA", style = MaterialTheme.typography.caption2) }
                    }
                    Button(
                        onClick = { sensorMgr?.toggleSleepTracking() },
                        colors = ButtonDefaults.primaryButtonColors(
                            backgroundColor = if (isSleepTracking) WatchColors.AccentAmber else WatchColors.SurfaceCard
                        ),
                        modifier = Modifier.fillMaxWidth().height(36.dp)
                    ) {
                        Text(
                            text = if (isSleepTracking) "Стоп сон (идёт запись)" else "Ночной сон",
                            style = MaterialTheme.typography.caption2,
                            color = if (isSleepTracking) Color.Black else Color.White
                        )
                    }
                    Button(
                        onClick = { BridgeForegroundService.activeInstance?.logWaterFromWatch(250) },
                        colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                        modifier = Modifier.fillMaxWidth().height(34.dp)
                    ) {
                        Text("+250 мл воды", style = MaterialTheme.typography.caption2, color = WatchColors.AccentBlue)
                    }
                }
            }
        }
    }
}

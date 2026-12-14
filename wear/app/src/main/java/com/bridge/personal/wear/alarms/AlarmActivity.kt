package com.bridge.personal.wear.alarms

import android.content.Context
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Bundle
import android.os.VibrationEffect
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.bridge.personal.wear.ble.BridgeForegroundService
import com.bridge.personal.wear.ble.PacketType
import org.json.JSONObject

class AlarmActivity : ComponentActivity() {
    private var ringtone: Ringtone? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )

        val alarmId = intent.getStringExtra("id") ?: ""
        val label = intent.getStringExtra("label") ?: "Будильник"
        val vibrateOnly = intent.getBooleanExtra("vibrateOnly", true)

        startAlert(vibrateOnly)

        setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(label, style = MaterialTheme.typography.title2, color = Color.White)
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = {
                            stopAlert()
                            sendAlarmAction(alarmId, "dismiss")
                            finish()
                        },
                        colors = ButtonDefaults.primaryButtonColors(backgroundColor = Color(0xFFD32F2F))
                    ) {
                        Text("Стоп")
                    }
                }
            }
        }
    }

    private fun startAlert(vibrateOnly: Boolean) {
        val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 500, 300, 500), 0)
        vm.defaultVibrator.vibrate(effect)

        if (!vibrateOnly) {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ringtone = RingtoneManager.getRingtone(this, uri)?.apply { play() }
        }
    }

    private fun stopAlert() {
        val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        vm.defaultVibrator.cancel()
        ringtone?.stop()
        ringtone = null
    }

    private fun sendAlarmAction(id: String, action: String) {
        val payload = JSONObject().apply {
            put("id", id)
            put("action", action)
        }.toString().toByteArray(Charsets.UTF_8)
        BridgeForegroundService.activeInstance?.sendL2capPacket(PacketType.ALARM_ACTION, payload)
    }

    override fun onDestroy() {
        stopAlert()
        super.onDestroy()
    }
}

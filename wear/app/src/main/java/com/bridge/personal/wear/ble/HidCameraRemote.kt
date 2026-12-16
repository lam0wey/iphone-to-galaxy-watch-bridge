package com.bridge.personal.wear.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.util.Log
import java.util.concurrent.Executors

/**
 * Emulates a Bluetooth HID Consumer Control device (Volume Up)
 * so the watch can trigger iPhone's native Camera shutter without opening BridgeApp.
 */
@SuppressLint("MissingPermission")
class HidCameraRemote(
    private val context: Context,
    private val adapter: BluetoothAdapter
) {
    companion object {
        private const val TAG = "HidCameraRemote"
        private const val REPORT_ID: Int = 1

        // Consumer Control HID descriptor with Volume Increment (0xE9)
        private val HID_DESCRIPTOR = byteArrayOf(
            0x05, 0x0C,       // Usage Page (Consumer)
            0x09, 0x01,       // Usage (Consumer Control)
            0xA1.toByte(), 0x01, // Collection (Application)
            0x85.toByte(), REPORT_ID.toByte(),
            0x15, 0x00,       // Logical Minimum (0)
            0x25, 0x01,       // Logical Maximum (1)
            0x09, 0xE9.toByte(), // Usage (Volume Increment)
            0x75, 0x01,       // Report Size (1)
            0x95.toByte(), 0x01, // Report Count (1)
            0x81.toByte(), 0x02, // Input (Data,Var,Abs)
            0x75, 0x07,       // Report Size (7) padding
            0x95.toByte(), 0x01,
            0x81.toByte(), 0x03, // Input (Const)
            0xC0.toByte()     // End Collection
        )
    }

    private var hidDevice: BluetoothHidDevice? = null
    private var hostDevice: BluetoothDevice? = null
    private val executor = Executors.newSingleThreadExecutor()

    fun start(targetHost: BluetoothDevice?) {
        hostDevice = targetHost
        if (hidDevice != null) {
            targetHost?.let {
                if (it.bondState == BluetoothDevice.BOND_BONDED) hidDevice?.connect(it)
            }
            return
        }
        adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                val hid = proxy as? BluetoothHidDevice ?: return
                hidDevice = hid
                val sdp = BluetoothHidDeviceAppSdpSettings(
                    "Bridge Shutter",
                    "Camera Remote",
                    "Bridge",
                    BluetoothHidDevice.SUBCLASS1_COMBO,
                    HID_DESCRIPTOR
                )
                hid.registerApp(sdp, null, null, executor, object : BluetoothHidDevice.Callback() {
                    override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
                        if (registered) {
                            (pluggedDevice ?: hostDevice)?.let {
                                if (it.bondState == BluetoothDevice.BOND_BONDED) hid.connect(it)
                            }
                        }
                    }

                    override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
                        if (state == BluetoothProfile.STATE_CONNECTED) {
                            hostDevice = device
                            Log.i(TAG, "HID connected to ${device.name}")
                        }
                    }
                })
            }

            override fun onServiceDisconnected(profile: Int) {
                hidDevice = null
            }
        }, BluetoothProfile.HID_DEVICE)
    }

    fun triggerShutter(): Boolean {
        val hid = hidDevice ?: return false
        val host = hostDevice ?: return false
        executor.execute {
            try {
                hid.sendReport(host, REPORT_ID, byteArrayOf(0x01))
                Thread.sleep(60)
                hid.sendReport(host, REPORT_ID, byteArrayOf(0x00))
            } catch (e: Exception) {
                Log.w(TAG, "HID shutter failed: ${e.message}")
            }
        }
        return true
    }

    fun stop() {
        try {
            hidDevice?.unregisterApp()
            hidDevice?.let { adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, it) }
        } catch (_: Exception) {
        }
        hidDevice = null
        executor.shutdownNow()
    }
}

package com.bridge.personal.wear.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.util.Log
import java.io.IOException
import java.util.concurrent.Executors

/**
 * BLE L2CAP CoC server on Wear OS 5.
 * Exposes a dynamic PSM that iPhone reads via L2CAP_PSM_CHAR and connects with CBL2CAPChannel.
 */
@SuppressLint("MissingPermission")
class L2capBridgeServer(
    private val adapter: BluetoothAdapter,
    private val onFrameReceived: (BridgeFrame) -> Unit,
    private val onClientConnected: () -> Unit,
    private val onClientDisconnected: () -> Unit,
    private val isAllowedRemoteDevice: (BluetoothDevice?) -> Boolean = { true }
) {
    companion object {
        private const val TAG = "L2capBridgeServer"
    }

    @Volatile
    private var serverSocket: BluetoothServerSocket? = null
    @Volatile
    private var activeSocket: BluetoothSocket? = null
    private val acceptExecutor = Executors.newSingleThreadExecutor()
    private val readExecutor = BackgroundExecutors.newLittleCoreExecutor("L2capRead")
    private val writeExecutor = BackgroundExecutors.newLittleCoreExecutor("L2capWrite")
    private val dispatchExecutor = BackgroundExecutors.newLittleCoreExecutor("L2capDispatch")

    @Volatile
    var psm: Int = 0
        private set

    @Volatile
    private var running = false
    private var lastRestartMs = 0L

    @Synchronized
    fun start(): Int {
        if (running) return psm
        serverSocket = adapter.listenUsingInsecureL2capChannel()
        psm = serverSocket?.psm ?: 0
        running = true
        Log.i(TAG, "Listening on L2CAP PSM: $psm")

        acceptExecutor.execute {
            while (running) {
                val currentServer = serverSocket
                if (currentServer == null) {
                    try { Thread.sleep(300) } catch (_: InterruptedException) { break }
                    continue
                }
                try {
                    val socket = currentServer.accept() ?: continue
                    if (!isAllowedRemoteDevice(socket.remoteDevice)) {
                        Log.w(TAG, "Rejected unauthorized L2CAP peer: ${socket.remoteDevice?.address}")
                        runCatching { socket.close() }
                        continue
                    }
                    Log.i(TAG, "L2CAP client connected")
                    closeActiveClient()
                    activeSocket = socket
                    onClientConnected()
                    readExecutor.execute {
                        try {
                            readLoop(socket)
                        } catch (t: Throwable) {
                            if (running) Log.w(TAG, "L2CAP read error: ${t.message}")
                        } finally {
                            try { socket.close() } catch (_: Exception) {}
                            if (activeSocket === socket) {
                                activeSocket = null
                                onClientDisconnected()
                            }
                        }
                    }
                } catch (e: IOException) {
                    if (running) Log.w(TAG, "L2CAP accept error: ${e.message}")
                    if (serverSocket === currentServer) {
                        try { Thread.sleep(300) } catch (_: InterruptedException) { break }
                    }
                }
            }
        }
        return psm
    }

    fun closeActiveClient() {
        try {
            activeSocket?.close()
        } catch (_: Exception) {
        }
        activeSocket = null
    }

    @Synchronized
    fun restartServer(): Int {
        if (!running) return 0
        val now = System.currentTimeMillis()
        if (now - lastRestartMs < 1500L && psm > 0) {
            closeActiveClient()
            return psm
        }
        lastRestartMs = now
        closeActiveClient()
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        val next = runCatching { adapter.listenUsingInsecureL2capChannel() }.getOrNull()
        serverSocket = next
        psm = next?.psm ?: 0
        Log.i(TAG, "Restarted L2CAP server on PSM: $psm")
        return psm
    }

    fun send(type: Byte, payload: ByteArray, onWriteSuccess: () -> Unit = {}): Boolean {
        val socket = activeSocket ?: return false
        return try {
            writeExecutor.execute {
                try {
                    L2capFraming.writeFrame(socket.outputStream, type, payload)
                    onWriteSuccess()
                } catch (e: IOException) {
                    Log.w(TAG, "L2CAP write error: ${e.message}")
                    runCatching { socket.close() }
                    if (activeSocket === socket) {
                        activeSocket = null
                        onClientDisconnected()
                    }
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun stop() {
        running = false
        try {
            activeSocket?.close()
        } catch (_: Exception) {
        }
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        activeSocket = null
        serverSocket = null
        psm = 0
        acceptExecutor.shutdownNow()
        readExecutor.shutdownNow()
        writeExecutor.shutdownNow()
        dispatchExecutor.shutdownNow()
    }

    private fun readLoop(socket: BluetoothSocket) {
        val input = socket.inputStream
        while (running && socket.isConnected) {
            val frame = L2capFraming.readFrame(input)
            dispatchExecutor.execute {
                try {
                    onFrameReceived(frame)
                } catch (t: Throwable) {
                    Log.e(TAG, "Frame handler error (type=${frame.type}): ${t.message}", t)
                }
            }
        }
    }
}

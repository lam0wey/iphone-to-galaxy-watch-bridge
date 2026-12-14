package com.bridge.personal.wear.ble

import android.bluetooth.BluetoothGattCharacteristic
import java.util.UUID

data class MediaState(
    val playerName: String = "",
    val trackTitle: String = "",
    val trackArtist: String = "",
    val isPlaying: Boolean = false,
    val volume: Float = 0.5f
)

/**
 * Apple Media Service (AMS) GATT client for controlling iPhone playback and volume.
 */
class AmsClient(
    private val onMediaUpdated: ((MediaState) -> MediaState) -> Unit,
    private val enqueueDescriptorWrite: (BluetoothGattCharacteristic) -> Unit,
    private val enqueueCharacteristicWrite: (BluetoothGattCharacteristic, ByteArray) -> Unit
) {
    companion object {
        // Entity IDs
        private const val ENTITY_PLAYER: Byte = 0
        private const val ENTITY_TRACK: Byte = 2

        // Player attributes: 0=Name, 1=PlaybackInfo, 2=Volume
        private const val PLAYER_ATTR_NAME: Byte = 0
        private const val PLAYER_ATTR_PLAYBACK: Byte = 1
        private const val PLAYER_ATTR_VOLUME: Byte = 2

        // Track attributes: 0=Artist, 2=Title
        private const val TRACK_ATTR_ARTIST: Byte = 0
        private const val TRACK_ATTR_TITLE: Byte = 2

        // Remote commands
        const val CMD_PLAY: Byte = 0
        const val CMD_PAUSE: Byte = 1
        const val CMD_TOGGLE_PLAY_PAUSE: Byte = 2
        const val CMD_NEXT_TRACK: Byte = 3
        const val CMD_PREVIOUS_TRACK: Byte = 4
        const val CMD_VOLUME_UP: Byte = 5
        const val CMD_VOLUME_DOWN: Byte = 6
    }

    private var remoteCommandChar: BluetoothGattCharacteristic? = null

    fun attachCharacteristics(
        remoteCommand: BluetoothGattCharacteristic,
        entityUpdate: BluetoothGattCharacteristic
    ) {
        remoteCommandChar = remoteCommand
        enqueueDescriptorWrite(entityUpdate)
        // Subscribe to Player Name, PlaybackInfo, Volume
        enqueueCharacteristicWrite(
            entityUpdate,
            byteArrayOf(ENTITY_PLAYER, PLAYER_ATTR_NAME, PLAYER_ATTR_PLAYBACK, PLAYER_ATTR_VOLUME)
        )
        // Subscribe to Track Artist, Title
        enqueueCharacteristicWrite(
            entityUpdate,
            byteArrayOf(ENTITY_TRACK, TRACK_ATTR_ARTIST, TRACK_ATTR_TITLE)
        )
    }

    fun sendCommand(command: Byte) {
        val char = remoteCommandChar ?: return
        enqueueCharacteristicWrite(char, byteArrayOf(command))
    }

    fun onCharacteristicChanged(uuid: UUID, value: ByteArray) {
        if (uuid != BridgeUuids.AMS_ENTITY_UPDATE || value.size < 3) return
        val entityId = value[0]
        val attrId = value[1]
        val text = String(value, 3, value.size - 3, Charsets.UTF_8)

        when (entityId) {
            ENTITY_PLAYER -> when (attrId) {
                PLAYER_ATTR_NAME -> onMediaUpdated { it.copy(playerName = text) }
                PLAYER_ATTR_PLAYBACK -> {
                    // Format: "<state>,<rate>,<elapsed>" where state 1 = Playing
                    val stateChar = text.split(",").firstOrNull()
                    onMediaUpdated { it.copy(isPlaying = stateChar == "1") }
                }
                PLAYER_ATTR_VOLUME -> {
                    val vol = text.toFloatOrNull() ?: return
                    onMediaUpdated { it.copy(volume = vol) }
                }
            }
            ENTITY_TRACK -> when (attrId) {
                TRACK_ATTR_ARTIST -> onMediaUpdated { it.copy(trackArtist = text) }
                TRACK_ATTR_TITLE -> onMediaUpdated { it.copy(trackTitle = text) }
            }
        }
    }
}

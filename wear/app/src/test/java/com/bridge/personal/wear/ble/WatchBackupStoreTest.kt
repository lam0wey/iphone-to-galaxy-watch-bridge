package com.bridge.personal.wear.ble

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchBackupStoreTest {

    @Test
    fun isValidBackupPayload_checksBounds() {
        assertFalse(WatchBackupStore.isValidBackupPayload(ByteArray(0)))
        assertTrue(WatchBackupStore.isValidBackupPayload(byteArrayOf(1, 2, 3, 4)))
        assertFalse(WatchBackupStore.isValidBackupPayload(ByteArray(WatchBackupStore.MAX_BACKUP_BYTES + 1)))
    }
}

package com.bridge.personal.wear.photos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoReceiverValidationTest {

    @Test
    fun isValidChunkBounds_rejectsInvalidAndAcceptsValid() {
        assertTrue(PhotoReceiver.isValidChunkBounds(0L, 1024, 2048L))
        assertTrue(PhotoReceiver.isValidChunkBounds(1024L, 1024, 2048L))
        assertFalse(PhotoReceiver.isValidChunkBounds(-1L, 512, 2048L))
        assertFalse(PhotoReceiver.isValidChunkBounds(1500L, 1024, 2048L))
        assertFalse(PhotoReceiver.isValidChunkBounds(0L, 1024, PhotoReceiver.MAX_FILE_BYTES + 1L))
    }

    @Test
    fun isPrivateLocalHttpUrl_allowsOnlyPrivateIpv4Http() {
        assertTrue(PhotoReceiver.isPrivateLocalHttpUrl("http://192.168.31.100:8080"))
        assertTrue(PhotoReceiver.isPrivateLocalHttpUrl("http://172.20.10.1:5000"))
        assertTrue(PhotoReceiver.isPrivateLocalHttpUrl("http://10.0.0.2:8080"))

        assertFalse(PhotoReceiver.isPrivateLocalHttpUrl("https://192.168.31.100:8080"))
        assertFalse(PhotoReceiver.isPrivateLocalHttpUrl("http://8.8.8.8:8080"))
        assertFalse(PhotoReceiver.isPrivateLocalHttpUrl("http://example.com:8080"))
        assertFalse(PhotoReceiver.isPrivateLocalHttpUrl("file:///etc/passwd"))
    }

    @Test
    fun naturalCompare_sortsNumericFilenamesNaturally() {
        val input = listOf("img_10.jpg", "img_2.jpg", "img_1.jpg", "a.jpg")
        val sorted = input.sortedWith { a, b -> PhotoReceiver.naturalCompare(a, b) }
        assertEquals(listOf("a.jpg", "img_1.jpg", "img_2.jpg", "img_10.jpg"), sorted)
    }
}

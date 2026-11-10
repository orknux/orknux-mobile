package io.mszymanski.orknux.mobile.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoCaptureTest {
    @Test
    fun aPhotoIsNeverDecodedSmallerThanItWillBeSent() {
        assertEquals(1, decodeSampleSize(2048, 2048))
        assertEquals(1, decodeSampleSize(4095, 2048))
        assertEquals(2, decodeSampleSize(4096, 2048))
        assertEquals(4, decodeSampleSize(8192, 2048))
    }

    @Test
    fun aSmallPhotoIsLeftAtItsSize() {
        assertEquals(1, decodeSampleSize(640, 2048))
    }
}

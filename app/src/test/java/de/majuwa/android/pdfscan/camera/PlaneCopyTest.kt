package de.majuwa.android.pdfscan.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer

private const val PADDING: Byte = -1

class PlaneCopyTest {
    private val wanted = byteArrayOf(1, 2, 3, 4, 5, 6)

    @Test
    fun `the padding of the rows is left out, also when the last row has none`() {
        val buffer = ByteBuffer.wrap(byteArrayOf(1, 2, 3, PADDING, PADDING, 4, 5, 6))
        val into = ByteArray(wanted.size)

        copyPlane(buffer, width = 3, height = 2, rowStride = 5, pixelStride = 1, into)

        assertArrayEquals(wanted, into)
        assertEquals(0, buffer.position())
    }

    @Test
    fun `gaps between the pixels are left out`() {
        val buffer = ByteBuffer.wrap(byteArrayOf(1, PADDING, 2, PADDING, 3, PADDING, 4, PADDING, 5, PADDING, 6))
        val into = ByteArray(wanted.size)

        copyPlane(buffer, width = 3, height = 2, rowStride = 6, pixelStride = 2, into)

        assertArrayEquals(wanted, into)
    }

    @Test
    fun `the plane begins at the position of the buffer`() {
        val buffer = ByteBuffer.wrap(byteArrayOf(PADDING, 1, 2, 3, 4, 5, 6))
        buffer.position(1)
        val into = ByteArray(wanted.size)

        copyPlane(buffer, width = 3, height = 2, rowStride = 3, pixelStride = 1, into)

        assertArrayEquals(wanted, into)
    }
}

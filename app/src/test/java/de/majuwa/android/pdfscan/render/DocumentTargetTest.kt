package de.majuwa.android.pdfscan.render

import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class DocumentTargetTest {
    @Test
    fun `every refusal of a provider is a write error`() {
        for (refusal in listOf(IllegalArgumentException(), UnsupportedOperationException())) {
            val error = assertThrows(IOException::class.java) { openForWriting { throw refusal } }
            assertSame(refusal, error.cause)
        }
        assertThrows(IOException::class.java) { openForWriting { null } }
    }

    @Test
    fun `the opened stream is returned`() {
        val stream = ByteArrayOutputStream()

        assertSame(stream, openForWriting { stream })
    }
}

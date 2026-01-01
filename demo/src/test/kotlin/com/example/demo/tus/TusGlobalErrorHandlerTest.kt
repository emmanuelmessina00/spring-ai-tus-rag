package com.example.demo.tus

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TusGlobalErrorHandlerTest {

    @Test
    fun `OutOfMemoryError is translated to 413 with Tus-Resumable header`() {
        val handler = TusGlobalErrorHandler()
        val res = handler.handleOutOfMemory(OutOfMemoryError("oom"))
        assertEquals(413, res.statusCode.value())
        assertEquals(TusConstants.TUS_RESUMABLE_VERSION, res.headers.getFirst(TusConstants.HEADER_TUS_RESUMABLE))
    }
}

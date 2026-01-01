package com.example.demo.tus

import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * Global safety net for catastrophic memory pressure during large request bodies.
 *
 * If Spring attempts to materialize a huge request body into memory (e.g., due to
 * ByteArrayHttpMessageConverter on @RequestBody ByteArray) and the JVM throws
 * OutOfMemoryError before reaching our controllers/services, we convert it to a
 * clean HTTP 413 Payload Too Large with the Tus-Resumable header so TUS clients
 * can handle it gracefully.
 */
@RestControllerAdvice
class TusGlobalErrorHandler {
    private val log = LoggerFactory.getLogger(TusGlobalErrorHandler::class.java)

    @ExceptionHandler(OutOfMemoryError::class)
    fun handleOutOfMemory(e: OutOfMemoryError): ResponseEntity<Void> {
        // Log minimally to avoid further memory pressure
        try {
            log.error("event=oom_caught message={}", e.message)
        } catch (_: Throwable) {
            // ignore logging failures
        }
        val headers = HttpHeaders().apply {
            add(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
        }
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).headers(headers).build()
    }
}

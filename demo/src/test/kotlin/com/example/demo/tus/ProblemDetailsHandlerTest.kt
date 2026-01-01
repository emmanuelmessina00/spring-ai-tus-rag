package com.example.demo.tus

import com.example.demo.tus.exceptions.*
import jakarta.validation.ConstraintViolationException
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.core.MethodParameter
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.context.request.ServletWebRequest
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.server.ResponseStatusException
import org.springframework.validation.BeanPropertyBindingResult
import org.springframework.validation.FieldError
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class ProblemDetailsHandlerTest {

    // Test helper to expose protected method for unit testing
    private class ExposedHandler : ProblemDetailsHandler() {
        fun callHandleMethodArgumentNotValid(
            ex: org.springframework.web.bind.MethodArgumentNotValidException,
            headers: HttpHeaders,
            status: org.springframework.http.HttpStatusCode,
            request: org.springframework.web.context.request.WebRequest
        ): ResponseEntity<Any> = super.handleMethodArgumentNotValid(ex, headers, status, request)
    }

    private val handler = ProblemDetailsHandler()

    // helper to obtain a MethodParameter for MethodArgumentNotValidException
    private fun dummyBinding(arg: String) { /* no-op */ }

    @Test
    fun `unsupported tus version maps to 412 with Tus-Version header`() {
        val ex = UnsupportedTusVersionException("0.0.1")
        val res: ResponseEntity<ProblemDetail> = handler.handleUnsupportedTus(ex)
        assertEquals(412, res.statusCode.value())
        assertEquals("Unsupported TUS version", res.body!!.title)
        assertEquals(TusProblemTypes.UNSUPPORTED_VERSION, res.body!!.type)
        assertEquals("0.0.1", res.headers.getFirst(TusConstants.HEADER_TUS_VERSION))
    }

    @Test
    fun `missing Tus-Resumable maps to 412 and includes Tus-Version header`() {
        val ex = MissingHeaderException(TusConstants.HEADER_TUS_RESUMABLE)
        val res = handler.handleMissingHeader(ex)
        assertEquals(412, res.statusCode.value())
        assertEquals(TusConstants.TUS_RESUMABLE_VERSION, res.headers.getFirst(TusConstants.HEADER_TUS_VERSION))
        assertEquals("Missing Tus-Resumable", res.body!!.title)
    }

    @Test
    fun `missing normal header maps to 400`() {
        val ex = MissingHeaderException("Upload-Length")
        val res = handler.handleMissingHeader(ex)
        assertEquals(400, res.statusCode.value())
        assertEquals("Missing required header", res.body!!.title)
    }

    @Test
    fun `invalid header value maps to 400`() {
        val ex = InvalidHeaderValueException("Upload-Length", "bad")
        val pd = handler.handleInvalidHeader(ex)
        assertEquals(400, pd.status)
        assertEquals(TusProblemTypes.INVALID_HEADER, pd.type)
    }

    @Test
    fun `payload too large maps to 413`() {
        val ex = RequestEntityTooLargeException(10)
        val pd = handler.handleTooLarge(ex)
        assertEquals(413, pd.status)
        assertEquals("Payload too large", pd.title)
    }

    @Test
    fun `upload not found maps to 404`() {
        val ex = UploadNotFoundException("id")
        val pd = handler.handleNotFound(ex)
        assertEquals(404, pd.status)
        assertEquals("Upload not found", pd.title)
    }

    @Test
    fun `unsupported media type maps to 415`() {
        val ex = UnsupportedMediaTypeTusException("application/json")
        val pd = handler.handleUnsupportedMedia(ex)
        assertEquals(415, pd.status)
    }

    @Test
    fun `conflict maps to 409`() {
        val ex = UploadConflictException("bad offset")
        val pd = handler.handleConflict(ex)
        assertEquals(409, pd.status)
    }

    @Test
    fun `forbidden maps to 403`() {
        val ex = ForbiddenTusOperationException("final upload")
        val pd = handler.handleForbidden(ex)
        assertEquals(403, pd.status)
    }

    @Test
    fun `unsupported checksum maps to 400`() {
        val ex = UnsupportedChecksumAlgorithmException("md5")
        val pd = handler.handleUnsupportedChecksum(ex)
        assertEquals(400, pd.status)
    }

    @Test
    fun `checksum mismatch returns 460 custom status`() {
        val res = handler.handleChecksumMismatch(ChecksumMismatchException())
        assertEquals(460, res.statusCode.value())
        assertEquals(460, res.body!!.status)
        assertEquals(TusProblemTypes.CHECKSUM_MISMATCH, res.body!!.type)
    }

    private fun dummy(id: java.util.UUID) { /* no-op */ }

    @Test
    fun `type mismatch returns 400`() {
        val method = this::class.java.getDeclaredMethod("dummy", java.util.UUID::class.java)
        val param = MethodParameter(method, 0)
        val ex = MethodArgumentTypeMismatchException("abc", java.util.UUID::class.java, "id", param, IllegalArgumentException("bad"))
        val pd = handler.handleTypeMismatch(ex)
        assertEquals(400, pd.status)
        assertEquals("Invalid parameter", pd.title)
    }

    @Test
    fun `storage unavailable returns 503`() {
        val ex = StorageUnavailableException("down")
        val pd = handler.handleStorageUnavailable(ex)
        assertEquals(503, pd.status)
        assertEquals("Storage unavailable", pd.title)
    }

    @Test
    fun `file not found maps to 404`() {
        val ex = FileNotFoundException("f")
        val pd = handler.handleFileNotFound(ex)
        assertEquals(404, pd.status)
    }

    @Test
    fun `file not completed maps to 409`() {
        val ex = FileNotCompletedException("f")
        val pd = handler.handleFileNotCompleted(ex)
        assertEquals(409, pd.status)
    }

    @Test
    fun `response status exception is mapped preserving status`() {
        val ex = ResponseStatusException(HttpStatus.I_AM_A_TEAPOT, "no")
        val pd = handler.handleResponseStatus(ex)
        assertEquals(418, pd.status)
    }

    @Test
    fun `illegal argument is 400`() {
        val pd = handler.handleIllegalArgument(IllegalArgumentException("bad req"))
        assertEquals(400, pd.status)
        assertEquals("Bad request", pd.title)
    }

    @Test
    fun `generic exception is 500`() {
        val pd = handler.handleGeneric(RuntimeException("boom"))
        assertEquals(500, pd.status)
        assertEquals("Internal server error", pd.title)
    }

    @Test
    fun `constraint violations aggregated`() {
        val ex = ConstraintViolationException(emptySet())
        val pd = handler.handleConstraintViolation(ex)
        assertEquals(400, pd.status)
        assertEquals("Validation failed", pd.title)
    }

    @Test
    fun `handleMethodArgumentNotValid aggregates field errors`() {
        // Prepare a BindingResult with two field errors
        data class Sample(var name: String? = null)
        val target = Sample()
        val binding = BeanPropertyBindingResult(target, "sample")
        binding.addError(FieldError("sample", "fullName", "must not be blank"))
        binding.addError(FieldError("sample", "email", "must be a well-formed email address"))

        // Need a MethodParameter for the exception constructor
        val method = this::class.java.getDeclaredMethod("dummyBinding", String::class.java)
        val parameter = MethodParameter(method, 0)
        val ex = org.springframework.web.bind.MethodArgumentNotValidException(parameter, binding)

        val exposed = ExposedHandler()
        val res = exposed.callHandleMethodArgumentNotValid(ex, HttpHeaders(), HttpStatus.BAD_REQUEST, ServletWebRequest(MockHttpServletRequest()))
        assertEquals(400, res.statusCode.value())
        val body = res.body as ProblemDetail
        assertEquals("Validation failed", body.title)
        val detail = body.detail ?: ""
        assert(detail.contains("fullName: must not be blank"))
        assert(detail.contains("email: must be a well-formed email address"))
    }

    @Test
    fun `handleConstraintViolation includes property path and message`() {
        val path: jakarta.validation.Path = mock()
        whenever(path.toString()).thenReturn("req.email")
        val violation: jakarta.validation.ConstraintViolation<Any> = mock()
        whenever(violation.propertyPath).thenReturn(path)
        whenever(violation.message).thenReturn("must be an email")
        val ex = ConstraintViolationException(setOf(violation))

        val pd = handler.handleConstraintViolation(ex)
        assertEquals(400, pd.status)
        assertEquals("Validation failed", pd.title)
        assertTrue(pd.detail!!.contains("req.email: must be an email"))
    }
}

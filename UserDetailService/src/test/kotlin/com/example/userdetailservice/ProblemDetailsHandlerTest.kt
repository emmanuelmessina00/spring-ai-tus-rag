package com.example.userdetailservice

import jakarta.validation.ConstraintViolation
import jakarta.validation.ConstraintViolationException
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.validation.BeanPropertyBindingResult
import org.springframework.validation.FieldError
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.context.request.ServletWebRequest
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.server.ResponseStatusException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.mock.web.MockHttpServletRequest

class ProblemDetailsHandlerTest {

    // Expose the protected method for testing
    private class ExposedHandler : ProblemDetailsHandler() {
        fun callHandleMethodArgumentNotValid(
            ex: MethodArgumentNotValidException,
            headers: HttpHeaders,
            status: org.springframework.http.HttpStatusCode,
            request: org.springframework.web.context.request.WebRequest
        ): ResponseEntity<Any> = super.handleMethodArgumentNotValid(ex, headers, status, request)
    }

    private fun dummyBinding(arg: String) { /* no-op */ }

    @Test
    fun `handleMethodArgumentNotValid aggregates field errors`() {
        data class Sample(var name: String? = null)
        val target = Sample()
        val binding = BeanPropertyBindingResult(target, "sample")
        binding.addError(FieldError("sample", "name", "must not be null"))
        val method = this::class.java.getDeclaredMethod("dummyBinding", String::class.java)
        val param = org.springframework.core.MethodParameter(method, 0)
        val ex = MethodArgumentNotValidException(param, binding)

        val handler = ExposedHandler()
        val request: HttpServletRequest = MockHttpServletRequest()
        val webRequest = ServletWebRequest(request)
        val response = handler.callHandleMethodArgumentNotValid(ex, HttpHeaders(), HttpStatus.BAD_REQUEST, webRequest)

        assertEquals(HttpStatus.BAD_REQUEST, response.statusCode)
        val body = response.body as ProblemDetail
        assertEquals("Validation failed", body.title)
        assertTrue((body.detail ?: "").contains("name: must not be null"))
    }

    @Test
    fun `handleConstraintViolation includes property path and message`() {
        @Suppress("UNCHECKED_CAST")
        val v = mock<ConstraintViolation<Any>>()
        val path: jakarta.validation.Path = mock()
        whenever(path.toString()).thenReturn("req.age")
        whenever(v.propertyPath).thenReturn(path)
        whenever(v.message).thenReturn("must be positive")
        val ex = ConstraintViolationException(setOf(v))

        val handler = ProblemDetailsHandler()
        val pd = handler.handleConstraintViolation(ex)
        assertEquals(400, pd.status)
        assertEquals("Validation failed", pd.title)
        assertTrue(pd.detail!!.contains("req.age: must be positive"))
    }

    @Test
    fun `handleTypeMismatch returns BAD_REQUEST with parameter name and value`() {
        val method = this::class.java.getDeclaredMethod("dummyBinding", String::class.java)
        val param = org.springframework.core.MethodParameter(method, 0)
        val ex = MethodArgumentTypeMismatchException(
            "abc", Int::class.java, "age", param, NumberFormatException("NaN")
        )
        val handler = ProblemDetailsHandler()
        val pd = handler.handleTypeMismatch(ex)
        assertEquals(400, pd.status)
        assertEquals("Invalid parameter", pd.title)
        assertTrue(pd.detail!!.contains("age"))
        assertTrue(pd.detail!!.contains("abc"))
    }

    @Test
    fun `handleDataIntegrity maps to 409 with most specific message`() {
        val rootCause = RuntimeException("duplicate key value violates unique constraint")
        val ex = org.springframework.dao.DataIntegrityViolationException("oops", rootCause)
        val handler = ProblemDetailsHandler()
        val pd = handler.handleDataIntegrity(ex)
        assertEquals(409, pd.status)
        assertEquals("Conflict", pd.title)
        assertTrue(pd.detail!!.contains("duplicate key value"))
    }

    @Test
    fun `handleNotFound maps to 404`() {
        val handler = ProblemDetailsHandler()
        val pd = handler.handleNotFound(NoSuchElementException("User not found"))
        assertEquals(404, pd.status)
        assertEquals("Not found", pd.title)
        assertEquals("User not found", pd.detail)
    }

    @Test
    fun `handleResponseStatus preserves status and reason`() {
        val handler = ProblemDetailsHandler()
        val ex = ResponseStatusException(HttpStatus.FORBIDDEN, "nope")
        val pd = handler.handleResponseStatus(ex)
        assertEquals(HttpStatus.FORBIDDEN.value(), pd.status)
        assertEquals(ex.message, pd.title)
        assertEquals("nope", pd.detail)
    }

    @Test
    fun `handleBadRequest returns 400`() {
        val handler = ProblemDetailsHandler()
        val pd = handler.handleBadRequest(IllegalArgumentException("bad"))
        assertEquals(400, pd.status)
        assertEquals("Bad request", pd.title)
        assertEquals("bad", pd.detail)
    }

    @Test
    fun `handleGeneric returns 500`() {
        val handler = ProblemDetailsHandler()
        val pd = handler.handleGeneric(RuntimeException("boom"))
        assertEquals(500, pd.status)
        assertEquals("Internal server error", pd.title)
        assertEquals("boom", pd.detail)
    }
}

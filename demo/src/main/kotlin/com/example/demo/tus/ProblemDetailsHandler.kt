package com.example.demo.tus

import com.example.demo.tus.exceptions.*
import jakarta.validation.ConstraintViolationException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler

@RestControllerAdvice
class ProblemDetailsHandler: ResponseEntityExceptionHandler() {


    @ExceptionHandler(UnsupportedTusVersionException::class)
    fun handleUnsupportedTus(e: UnsupportedTusVersionException): ResponseEntity<ProblemDetail> {
        val body = ProblemDetail.forStatusAndDetail(HttpStatus.PRECONDITION_FAILED, e.message!!).apply {
            type = TusProblemTypes.UNSUPPORTED_VERSION
            title = "Unsupported TUS version"
        }
        val headers = HttpHeaders().apply { add(TusConstants.HEADER_TUS_VERSION, e.supported) }
        return ResponseEntity.status(HttpStatus.PRECONDITION_FAILED).headers(headers).body(body)
    }

    @ExceptionHandler(MissingHeaderException::class)
    fun handleMissingHeader(e: MissingHeaderException): ResponseEntity<ProblemDetail> {
        val isTusResumable = e.header.equals(TusConstants.HEADER_TUS_RESUMABLE, ignoreCase = true)
        val status = if (isTusResumable) HttpStatus.PRECONDITION_FAILED else HttpStatus.BAD_REQUEST
        val body = ProblemDetail.forStatusAndDetail(status, e.message!!).apply {
            type = TusProblemTypes.MISSING_HEADER
            title = if (isTusResumable) "Missing Tus-Resumable" else "Missing required header"
        }
        val headers = HttpHeaders().apply {
            if (isTusResumable) add(TusConstants.HEADER_TUS_VERSION, TusConstants.TUS_RESUMABLE_VERSION)
        }
        return ResponseEntity.status(status).headers(headers).body(body)
    }

    @ExceptionHandler(InvalidHeaderValueException::class)
    fun handleInvalidHeader(e: InvalidHeaderValueException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message!!).apply {
            type = TusProblemTypes.INVALID_HEADER
            title = "Invalid header value"
        }

    @ExceptionHandler(RequestEntityTooLargeException::class)
    fun handleTooLarge(e: RequestEntityTooLargeException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.PAYLOAD_TOO_LARGE, e.message!!).apply {
            type = TusProblemTypes.PAYLOAD_TOO_LARGE
            title = "Payload too large"
        }

    @ExceptionHandler(UploadNotFoundException::class)
    fun handleNotFound(e: UploadNotFoundException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.message!!).apply {
            type = TusProblemTypes.NOT_FOUND
            title = "Upload not found"
        }

    @ExceptionHandler(UnsupportedMediaTypeTusException::class)
    fun handleUnsupportedMedia(e: UnsupportedMediaTypeTusException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.UNSUPPORTED_MEDIA_TYPE, e.message!!).apply {
            type = TusProblemTypes.UNSUPPORTED_MEDIA_TYPE
            title = "Unsupported media type"
        }

    @ExceptionHandler(UploadConflictException::class)
    fun handleConflict(e: UploadConflictException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.message!!).apply {
            type = TusProblemTypes.CONFLICT
            title = "Conflict"
        }

    @ExceptionHandler(ForbiddenTusOperationException::class)
    fun handleForbidden(e: ForbiddenTusOperationException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.message!!).apply {
            type = TusProblemTypes.FORBIDDEN
            title = "Forbidden"
        }

    @ExceptionHandler(UnsupportedChecksumAlgorithmException::class)
    fun handleUnsupportedChecksum(e: UnsupportedChecksumAlgorithmException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message!!).apply {
            type = TusProblemTypes.UNSUPPORTED_CHECKSUM_ALGO
            title = "Unsupported checksum algorithm"
        }

    @ExceptionHandler(ChecksumMismatchException::class)
    fun handleChecksumMismatch(e: ChecksumMismatchException): ResponseEntity<ProblemDetail> {
        val body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message!!).apply {
            // Override to non-standard 460 status code as required by TUS spec wording
            status = 460
            type = TusProblemTypes.CHECKSUM_MISMATCH
            title = "Checksum mismatch"
        }
        return ResponseEntity.status(460).body(body)
    }

    // Bean Validation support for FileController/FileService
    override fun handleMethodArgumentNotValid(
        ex: MethodArgumentNotValidException,
        headers: HttpHeaders,
        status: org.springframework.http.HttpStatusCode,
        request: org.springframework.web.context.request.WebRequest
    ): ResponseEntity<Any> {
        val detail = ex.bindingResult.fieldErrors.joinToString(
            separator = "; ",
            transform = { "${it.field}: ${it.defaultMessage}" }
        )
        val body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail).apply {
            title = "Validation failed"
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body)
    }



    @ExceptionHandler(ConstraintViolationException::class)
    fun handleConstraintViolation(e: ConstraintViolationException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
            e.constraintViolations.joinToString(
                separator = "; ",
                transform = { v -> "${v.propertyPath}: ${v.message}" }
            )
        ).apply {
            title = "Validation failed"
        }

    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    fun handleTypeMismatch(e: MethodArgumentTypeMismatchException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
            "Invalid value '${e.value}' for parameter '${e.name}'"
        ).apply {
            title = "Invalid parameter"
        }

    @ExceptionHandler(StorageUnavailableException::class)
    fun handleStorageUnavailable(e: StorageUnavailableException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
            e.message ?: "Storage unavailable"
        ).apply {
            title = "Storage unavailable"
            type = TusProblemTypes.CONFLICT
        }

    // File Service exception handlers
    @ExceptionHandler(FileNotFoundException::class)
    fun handleFileNotFound(e: FileNotFoundException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.message!!).apply {
            type = TusProblemTypes.NOT_FOUND
            title = "File not found"
        }

    @ExceptionHandler(FileNotCompletedException::class)
    fun handleFileNotCompleted(e: FileNotCompletedException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.message!!).apply {
            type = TusProblemTypes.CONFLICT
            title = "File not completed"
        }


    // Map ResponseStatusException to Problem Details with consistent logging
    @ExceptionHandler(org.springframework.web.server.ResponseStatusException::class)
    fun handleResponseStatus(e: org.springframework.web.server.ResponseStatusException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(e.statusCode, e.reason ?: "").apply {
            title = e.message ?: "Error"
        }

    // Common bad request mapping
    @ExceptionHandler(IllegalArgumentException::class)
    fun handleIllegalArgument(e: IllegalArgumentException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message ?: "Bad request").apply {
            title = "Bad request"
        }

    @ExceptionHandler(FileVisibilityMismatchException::class)
    fun handleVisibilityMismatch(e: FileVisibilityMismatchException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message ?: "Visibility/department mismatch").apply {
            title = "Invalid version visibility"
        }

    // Security mappings
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException::class)
    fun handleAccessDenied(e: org.springframework.security.access.AccessDeniedException): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.message ?: "Forbidden").apply {
            title = "Forbidden"
        }

    // Fallback: unexpected exceptions
    @ExceptionHandler(Exception::class)
    fun handleGeneric(e: Exception): ProblemDetail =
        ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, e.message ?: "Unexpected error").apply {
            title = "Internal server error"
        }
}

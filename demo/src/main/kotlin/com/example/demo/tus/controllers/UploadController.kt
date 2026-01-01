package com.example.demo.tus.controllers

import com.example.demo.tus.TusConstants
import com.example.demo.tus.dto.CreationRequest
import com.example.demo.tus.dto.PatchRequest
import com.example.demo.tus.services.TusUploadService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter


@RestController
@RequestMapping("/api/v1/uploads", "/api/v1/uploads/")
@io.swagger.v3.oas.annotations.tags.Tag(name = "TUS uploads", description = "Upload APIs: TUS-compliant upload endpoints")
@org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('staff','manager','admin')")
class UploadController(
    private val service: TusUploadService
) {
    @RequestMapping(method = [RequestMethod.OPTIONS])
    @io.swagger.v3.oas.annotations.Operation(summary = "TUS capabilities", description = "OPTIONS on /api/v1/uploads to advertise supported TUS features")
    fun optionsUploads(): ResponseEntity<Void> {
        val headers = HttpHeaders().apply {
            // Announce TUS protocol capabilities
            add(TusConstants.HEADER_TUS_VERSION, TusConstants.TUS_RESUMABLE_VERSION)
            add(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
            add(TusConstants.HEADER_TUS_EXTENSION, "creation,creation-with-upload,creation-defer-length,termination,expiration,checksum,concatenation")
            add(TusConstants.HEADER_TUS_MAX_SIZE, "1073741824")
            add(TusConstants.HEADER_TUS_CHECKSUM_ALGORITHM, "sha1")
        }
        return ResponseEntity.status(HttpStatus.NO_CONTENT).headers(headers).build()
    }
    
    @PostMapping
    @io.swagger.v3.oas.annotations.Operation(summary = "Create a TUS upload", description = "Initiate a new upload, optionally with initial bytes (creation-with-upload)")
    fun createUpload(request: HttpServletRequest, @RequestBody(required = false) body: ByteArray?): ResponseEntity<Void> {
        val safeBody = body ?: ByteArray(0)

        val creation = service.createUpload(
            CreationRequest(
                tusResumable = request.getHeader(TusConstants.HEADER_TUS_RESUMABLE),
                uploadLengthHeader = request.getHeader(TusConstants.HEADER_UPLOAD_LENGTH),
                uploadDeferLengthHeader = request.getHeader(TusConstants.HEADER_UPLOAD_DEFER_LENGTH),
                uploadMetadataHeader = request.getHeader(TusConstants.HEADER_UPLOAD_METADATA),
                uploadConcatHeader = request.getHeader(TusConstants.HEADER_UPLOAD_CONCAT),
                contentType = request.contentType,
                body = safeBody
            )
        )

        // Determine base URL: use gateway (localhost:8080) instead of microservice (localhost:8082)
        // This ensures TUS client makes subsequent requests through the gateway, avoiding CORS issues
        val baseUrl = request.getHeader("X-Forwarded-Host")?.let { host ->
            val proto = request.getHeader("X-Forwarded-Proto") ?: "http"
            "$proto://$host"
        } ?: "http://localhost:8080"  // Fallback to gateway URL

        val location = ServletUriComponentsBuilder
            .fromHttpUrl(baseUrl)
            .path("/api/v1/uploads/{id}")
            .buildAndExpand(creation.record.id)
            .toUri()

        val headers = HttpHeaders().apply {
            add(HttpHeaders.LOCATION, location.toString())
            add(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
            add(TusConstants.HEADER_UPLOAD_OFFSET, creation.record.offset.toString())
            if (!creation.record.status.equals("COMPLETED", ignoreCase = true)) {
                val millis = creation.record.expiresAtEpochMillis
                val expiresRfc = DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC).format(java.time.Instant.ofEpochMilli(millis))
                add(TusConstants.HEADER_UPLOAD_EXPIRES, expiresRfc)
            }
            creation.record.uploadConcatHeader?.let { add(TusConstants.HEADER_UPLOAD_CONCAT, it) }
        }
        return ResponseEntity.status(HttpStatus.CREATED).headers(headers).build()
    }


    @RequestMapping(value = ["/{id}"], method = [RequestMethod.HEAD])
    @io.swagger.v3.oas.annotations.Operation(summary = "Inspect upload status", description = "HEAD to get current offset")
    fun headUpload(@PathVariable id: String, request: HttpServletRequest): ResponseEntity<Void> {
        val tusResumable = request.getHeader(TusConstants.HEADER_TUS_RESUMABLE)
        val result = service.headUpload(id, tusResumable)
        val headers = HttpHeaders().apply {
            add(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
            add(TusConstants.HEADER_UPLOAD_OFFSET, result.offset.toString())
            if (result.length != null) {
                add(TusConstants.HEADER_UPLOAD_LENGTH, result.length.toString())
            } else {
                // Per spec: As long as length is not known, include Upload-Defer-Length: 1 in HEAD responses
                add(TusConstants.HEADER_UPLOAD_DEFER_LENGTH, "1")
            }
            result.uploadMetadataHeader?.let { add(TusConstants.HEADER_UPLOAD_METADATA, it) }
            result.uploadConcatHeader?.let { add(TusConstants.HEADER_UPLOAD_CONCAT, it) }
            add(HttpHeaders.CACHE_CONTROL, "no-store")
        }
        return ResponseEntity.status(HttpStatus.OK).headers(headers).build()
    }

    @PatchMapping("/{id}")
    @io.swagger.v3.oas.annotations.Operation(summary = "Append bytes to upload", description = "PATCH with application/offset+octet-stream to append a chunk at the current offset")
    fun patchUpload(@PathVariable id: String, request: HttpServletRequest, @RequestBody(required = false) body: ByteArray?): ResponseEntity<Void> {
        // Allow empty body; service layer enforces semantics (deferred-length, completion, etc.)
        val safeBody = body ?: ByteArray(0)

        val result = service.patchUpload(id, PatchRequest(
            tusResumable = request.getHeader(TusConstants.HEADER_TUS_RESUMABLE),
            uploadOffsetHeader = request.getHeader(TusConstants.HEADER_UPLOAD_OFFSET),
            uploadLengthHeader = request.getHeader(TusConstants.HEADER_UPLOAD_LENGTH),
            uploadChecksumHeader = request.getHeader(TusConstants.HEADER_UPLOAD_CHECKSUM),
            contentType = request.contentType,
            body = safeBody
        ))

        val headers = HttpHeaders().apply {
            add(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
            add(TusConstants.HEADER_UPLOAD_OFFSET, result.newOffset.toString())
            if (!result.completed) {
                val millis = result.expiresAtEpochMillis
                val expiresRfc = DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC).format(java.time.Instant.ofEpochMilli(millis))
                add(TusConstants.HEADER_UPLOAD_EXPIRES, expiresRfc)
            }
        }
        return ResponseEntity.status(HttpStatus.NO_CONTENT).headers(headers).build()
    }

    @DeleteMapping("/{id}")
    @io.swagger.v3.oas.annotations.Operation(summary = "Terminate an incompleted upload", description = "DELETE to cancel and remove an upload")
    fun terminateUpload(@PathVariable id: String, request: HttpServletRequest): ResponseEntity<Void> {
        val tusResumable = request.getHeader(TusConstants.HEADER_TUS_RESUMABLE)
        service.terminateUpload(id, tusResumable)
        val headers = HttpHeaders().apply {
            add(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
        }
        return ResponseEntity.status(HttpStatus.NO_CONTENT).headers(headers).build()
    }
}
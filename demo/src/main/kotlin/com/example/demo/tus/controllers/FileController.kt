package com.example.demo.tus.controllers

import com.example.demo.tus.TusConstants
import com.example.demo.tus.dto.AiMetadataRequest
import com.example.demo.tus.dto.ChatRequest
import com.example.demo.tus.dto.CreationRequest
import com.example.demo.tus.dto.FileResponse
import com.example.demo.tus.dto.FileVersionSummary
import com.example.demo.tus.services.AiProcessingClient
import com.example.demo.tus.services.FileService
import com.example.demo.tus.services.FileSharingService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.core.io.InputStreamResource
import org.springframework.core.io.Resource
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import java.util.UUID

@RestController
@RequestMapping("/api/v1/files")
@Tag(name = "Files", description = "File APIs: details, content download, versioning, and sharing")
@org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('staff','manager','admin')")
class FileController(
    private val fileService: FileService,
    private val sharingService: FileSharingService,
    private val aiClient: AiProcessingClient
) {

    @Operation(summary = "List my files (owner)")
    @GetMapping("/mine")
    fun listMine(
        @RequestParam(required = false) userId: java.util.UUID?,
        @RequestParam(required = false) page: Int?,
        @RequestParam(required = false) size: Int?,
    ): List<FileResponse> = fileService.listOwnedByCurrent(userId, page, size)

    @Operation(summary = "List department files")
    @GetMapping("/department")
    fun listDepartment(
        @RequestParam(name = "name", required = false) departmentName: String?,
        @RequestParam(required = false) page: Int?,
        @RequestParam(required = false) size: Int?,
    ): List<FileResponse> = fileService.listDepartmentVisible(departmentName, page, size)

    @Operation(summary = "List files shared to me")
    @GetMapping("/shared-to-me")
    fun listSharedToMe(
        @RequestParam(required = false) userId: java.util.UUID?,
        @RequestParam(required = false) page: Int?,
        @RequestParam(required = false) size: Int?,
    ): List<FileResponse> = fileService.listSharedToCurrent(userId, page, size)

    private fun downloadContent(fileId: UUID, version: FileVersionSummary): ResponseEntity<Resource> {
        val input = fileService.downloadFileVersion(fileId, version.versionNumber)
        val resource = InputStreamResource(input)
        val headers = HttpHeaders().apply {
            add(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"${version.filename}\"")
            add(HttpHeaders.CONTENT_LENGTH, version.size.toString())
        }
        val ct = version.contentType ?: "application/octet-stream"
        return ResponseEntity.ok().headers(headers).contentType(MediaType.parseMediaType(ct)).body(resource)
    }

    @Operation(summary = "Get a file by id")
    @GetMapping("/{fileId}")
    fun getFile(@PathVariable fileId: UUID): FileResponse = fileService.getFileById(fileId)

    @Operation(summary = "Delete a file")
    @DeleteMapping("/{fileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteFile(@PathVariable fileId: UUID) = fileService.deleteFile(fileId)

    @Operation(summary = "Download current file content")
    @GetMapping("/{fileId}/content")
    fun downloadCurrent(@PathVariable fileId: UUID): ResponseEntity<Resource> {
        val file = fileService.getFileById(fileId)
        val version = file.currentVersion ?: throw com.example.demo.tus.exceptions.FileNotFoundException("No current version")
        return downloadContent(fileId, version)
    }

    @Operation(summary = "Download specific version content")
    @GetMapping("/{fileId}/versions/{versionNumber}/content")
    fun downloadVersion(
        @PathVariable fileId: UUID,
        @PathVariable versionNumber: Int
    ): ResponseEntity<Resource> = downloadContent(fileId, fileService.getFileVersion(fileId, versionNumber))

    @Operation(summary = "Initialize new version upload")
    @PostMapping("/{fileId}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    fun initNewVersionUpload(
        @PathVariable fileId: UUID,
        request: jakarta.servlet.http.HttpServletRequest,
        @RequestBody(required = false) body: ByteArray?
    ): ResponseEntity<Void> {
        val safeBody = body ?: ByteArray(0)
        val creation = CreationRequest(
            tusResumable = request.getHeader(TusConstants.HEADER_TUS_RESUMABLE),
            uploadLengthHeader = request.getHeader(TusConstants.HEADER_UPLOAD_LENGTH),
            uploadDeferLengthHeader = request.getHeader(TusConstants.HEADER_UPLOAD_DEFER_LENGTH),
            uploadMetadataHeader = request.getHeader(TusConstants.HEADER_UPLOAD_METADATA),
            uploadConcatHeader = request.getHeader(TusConstants.HEADER_UPLOAD_CONCAT),
            contentType = request.contentType,
            body = safeBody
        )
        val result = fileService.initNewVersionUpload(fileId, creation)
        val uploadUrl = ServletUriComponentsBuilder.fromCurrentContextPath()
            .path("/api/v1/uploads/{id}")
            .buildAndExpand(result.record.id)
            .toUriString()
        val headers = HttpHeaders().apply {
            add(HttpHeaders.LOCATION, uploadUrl)
            add(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
            add(TusConstants.HEADER_UPLOAD_OFFSET, result.record.offset.toString())
            if (!result.record.status.equals("COMPLETED", ignoreCase = true)) {
                val millis = result.record.expiresAtEpochMillis
                val expiresRfc = java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
                    .withZone(java.time.ZoneOffset.UTC)
                    .format(java.time.Instant.ofEpochMilli(millis))
                add(TusConstants.HEADER_UPLOAD_EXPIRES, expiresRfc)
            }
            result.record.uploadConcatHeader?.let { add(TusConstants.HEADER_UPLOAD_CONCAT, it) }
        }
        return ResponseEntity.status(HttpStatus.CREATED).headers(headers).build()
    }

    // Sharing endpoints
    @Operation(summary = "List shares for a file")
    @GetMapping("/{id}/shares")
    fun listShares(@PathVariable id: UUID): List<com.example.demo.tus.dto.FileShareDto> = sharingService.listShares(id)

    @Operation(summary = "Create a file share")
    @PostMapping("/{id}/shares")
    fun createShare(
        @PathVariable id: UUID,
        @RequestParam("userId") userId: UUID,
        @RequestParam("permission") permission: com.example.demo.tus.entities.Permission
    ): com.example.demo.tus.dto.FileShareDto = sharingService.addShare(id, userId, permission)

    @Operation(summary = "Delete a file share")
    @DeleteMapping("/{id}/shares/{shareId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteShare(@PathVariable id: UUID, @PathVariable shareId: UUID) { sharingService.deleteShare(id, shareId) }

    @Operation(summary = "List files shared with a user")
    @GetMapping("/shared-with/{userId}")
    fun listSharedWith(@PathVariable userId: UUID): List<com.example.demo.tus.dto.FileShareDto> = sharingService.listSharedWith(userId)

    // AI Service endpoints
    @Operation(summary = "Download file version content by version ID (for AI processing)")
    @GetMapping("/versions/{fileVersionId}/content")
    @PreAuthorize("hasRole('ROLE_AI_WORKER')")
    fun downloadFileVersionById(@PathVariable fileVersionId: UUID): ResponseEntity<Resource> {
        val input = fileService.downloadFileVersionContent(fileVersionId)
        val resource = InputStreamResource(input)
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .body(resource)
    }

    @Operation(summary = "Save AI-generated metadata for a file version")
    @PostMapping("/versions/{fileVersionId}/ai-metadata")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ROLE_AI_WORKER')")
    fun saveAiMetadata(
        @PathVariable fileVersionId: UUID,
        @RequestBody metadata: AiMetadataRequest
    ) {
        fileService.saveAiMetadata(fileVersionId, metadata)
    }

    @Operation(summary = "Chat with your documents (RAG)")
    @PostMapping("/query")
    fun chatWithDocuments(@RequestBody request: ChatRequest): ResponseEntity<Map<String, String>> {
        val userId = currentUserId() ?: throw org.springframework.security.access.AccessDeniedException("Auth required")

        val answer = aiClient.askQuestion(
            question = request.question,
            userId = userId.toString(),
            fileIds = request.fileIds
        )

        return ResponseEntity.ok(mapOf("answer" to answer))
    }

    //helper with the aim to extract the user id
    private fun currentUserId(): UUID? {
        val authentication = org.springframework.security.core.context.SecurityContextHolder.getContext().authentication
        val principal = authentication?.principal

        if (principal is org.springframework.security.oauth2.jwt.Jwt) {
            val subject = principal.subject
            return try {
                UUID.fromString(subject)
            } catch (_: Exception) {
                null
            }
        }
        return null
    }
}

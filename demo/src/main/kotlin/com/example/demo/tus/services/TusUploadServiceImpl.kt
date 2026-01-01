package com.example.demo.tus.services

import com.example.demo.tus.entities.UploadEntity
import com.example.demo.tus.repositories.UploadRepository
import com.example.demo.tus.TusConstants
import com.example.demo.tus.dto.CreationRequest
import com.example.demo.tus.dto.CreationResult
import com.example.demo.tus.dto.HeadResult
import com.example.demo.tus.dto.PatchRequest
import com.example.demo.tus.dto.PatchResult
import com.example.demo.tus.exceptions.InvalidHeaderValueException
import com.example.demo.tus.exceptions.MissingHeaderException
import com.example.demo.tus.exceptions.RequestEntityTooLargeException
import com.example.demo.tus.exceptions.UnsupportedMediaTypeTusException
import com.example.demo.tus.exceptions.UnsupportedTusVersionException
import com.example.demo.tus.exceptions.UploadConflictException
import com.example.demo.tus.exceptions.UploadNotFoundException
import com.example.demo.tus.exceptions.UnsupportedChecksumAlgorithmException
import com.example.demo.tus.exceptions.ChecksumMismatchException
import com.example.demo.tus.exceptions.ForbiddenTusOperationException
import com.example.demo.tus.exceptions.StorageUnavailableException
import com.example.demo.tus.ConcatType
import com.example.demo.tus.entities.FileEntity
import com.example.demo.tus.entities.FileVersionEntity
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.Base64
import java.util.UUID
import org.springframework.kafka.core.KafkaTemplate
import com.example.demo.tus.events.FileUploadedEvent

//new addition:
//a function to handle sending event to kafka: private fun sendUploadEvent(file: FileEntity, version: FileVersionEntity)
//we call this function every time when upload is completed in the functions: createFinalFromPartsInternal,appendAtOffsetInternal, updateLengthIfDeferredInternal and after we catch the info like file entity and file version usable to create the event
@Service
@Transactional
class TusUploadServiceImpl(
    private val jpaRepo: UploadRepository,
    private val storage: StorageService,
    private val versioning: VersioningService,
    private val fileRepo: com.example.demo.tus.repositories.FileRepository,
    @param:Value("\${storage.minio.bucket:lab02}") private val bucket: String,
    private val userClient: com.example.demo.user.client.UserDetailClient,
    private val kafkaTemplate: KafkaTemplate<String, Any>,
    @Value("\${application.kafka.topic.file-uploaded}") private val topic: String
) : TusUploadService {

    /**
     * Robust check for TUS binary content type. Some proxies/gateways may normalize or strip the
     * "+offset" suffix or append parameters (e.g., charset). Accept both the official
     * "application/offset+octet-stream" and the relaxed "application/octet-stream" and ignore parameters.
     */
    private fun isTusBinaryContentType(contentType: String?): Boolean {
        if (contentType.isNullOrBlank()) return false
        val normalized = contentType.substringBefore(';').trim().lowercase()
        return normalized == "application/offset+octet-stream" || normalized == "application/octet-stream"
    }

    private fun currentUserIdOrNull(): java.util.UUID? {
        val auth = org.springframework.security.core.context.SecurityContextHolder.getContext().authentication
        val principal = auth?.principal
        val sub = if (principal is org.springframework.security.oauth2.jwt.Jwt) principal.subject else null
        return try { if (sub != null) java.util.UUID.fromString(sub) else null } catch (_: Exception) { null }
    }

    private fun isAdmin(): Boolean =
        org.springframework.security.core.context.SecurityContextHolder.getContext().authentication
            ?.authorities?.any { it.authority == "ROLE_admin" } == true

    private fun isManager(): Boolean =
        org.springframework.security.core.context.SecurityContextHolder.getContext().authentication
            ?.authorities?.any { it.authority == "ROLE_manager" } == true

    private fun myDept(): String? {
        val me = currentUserIdOrNull() ?: return null
        return try { userClient.departmentOf(me) } catch (_: Exception) { null }
    }

    private fun requireCanAccess(entity: UploadEntity) {
        val me = currentUserIdOrNull()
        if (me == null || entity.uploaderId != me) {
            throw org.springframework.security.access.AccessDeniedException("Forbidden")
        }
    }

    private fun normalizeScope(raw: String?): com.example.demo.tus.entities.FileVisibility? {
        val v = raw?.lowercase()?.trim()
        return when (v) {
            "department" -> com.example.demo.tus.entities.FileVisibility.DEPARTMENT
            "personal" -> com.example.demo.tus.entities.FileVisibility.PERSONAL
            else -> null
        }
    }

    override fun createVersionUpload(fileId: UUID, req: CreationRequest): CreationResult {
        // Validate TUS version
        validateTusVersion(req.tusResumable)
        // Ensure file exists
        val file = fileRepo.findById(fileId).orElseThrow { UploadNotFoundException("file:$fileId") }
        // Enforce write permission to create a new version
        val auth = org.springframework.security.core.context.SecurityContextHolder.getContext().authentication
        val me = (auth?.principal as? org.springframework.security.oauth2.jwt.Jwt)?.subject?.let {
            try { java.util.UUID.fromString(it) } catch (_: Exception) { null }
        }
        val isAdmin = auth?.authorities?.any { it.authority == "ROLE_admin" } == true
        val hasWriteShare = me != null && file.shares.any { it.userId == me && it.permission == com.example.demo.tus.entities.Permission.WRITE }
        val isOwner = me != null && file.ownerUserId == me
        val managerSameDept = isManager() && file.visibility == com.example.demo.tus.entities.FileVisibility.DEPARTMENT && !file.department.isNullOrBlank() && myDept() == file.department
        if (!(isAdmin || isOwner || hasWriteShare || managerSameDept)) {
            throw org.springframework.security.access.AccessDeniedException("Forbidden")
        }
        // Parse client-provided metadata and enforce same visibility/department as the target file
        val rawMetadata = parseMetadata(req.uploadMetadataHeader)
        val providedScope = normalizeScope(rawMetadata["scope"])
        val providedDept = rawMetadata["department"]?.ifBlank { null }
        // Visibility must match the existing file if explicitly provided
        if (providedScope != null && providedScope != file.visibility) {
            throw com.example.demo.tus.exceptions.FileVisibilityMismatchException("New version must keep visibility ${file.visibility}")
        }
        // Department must match on department-scoped files if explicitly provided
        if (file.visibility == com.example.demo.tus.entities.FileVisibility.DEPARTMENT && providedScope==com.example.demo.tus.entities.FileVisibility.DEPARTMENT) {
            val fileDept = file.department
            if (providedDept != null && fileDept != null && providedDept != fileDept) {
                throw com.example.demo.tus.exceptions.FileVisibilityMismatchException("New version must use department '$fileDept'")
            }
        }
        val metadata = rawMetadata
        val length = parseLength(req.uploadLengthHeader, req.uploadDeferLengthHeader)
        if (length != null && length > maxSizeBytes) throw RequestEntityTooLargeException(maxSizeBytes)
        val expiresAt = Instant.now().toEpochMilli() + expirationMillis
        var entity = createUploadEntity(
            length = length,
            metadata = metadata,
            expiresAtEpochMillis = expiresAt,
            rawMetadataHeader = req.uploadMetadataHeader,
            targetFileId = file.id
        )
        if (req.body.isNotEmpty()) {
            if (!isTusBinaryContentType(req.contentType)) {
                throw UnsupportedMediaTypeTusException(req.contentType)
            }
            if (length != null && req.body.size.toLong() > length) {
                throw UploadConflictException("Initial chunk would exceed declared Upload-Length $length")
            }
            entity = appendAtOffsetInternal(entity.id, 0L, req.body) ?: throw UploadNotFoundException(entity.id.toString())
        }
        log.info("event=create_version_upload uploadId={} fileId={}", entity.id, fileId)
        return CreationResult(entity)
    }

    private val log = org.slf4j.LoggerFactory.getLogger(TusUploadServiceImpl::class.java)

    // Maximum allowed upload size: 1 GiB (per requirement)
    private val maxSizeBytes: Long = 1_073_741_824L

    // Simple expiration policy: 24 hours from creation
    private val expirationMillis: Long = 24L * 60 * 60 * 1000


    private fun partsPrefix(id: UUID) = "uploads/$id/parts"
    private fun partObject(id: UUID, index: Int) = "${partsPrefix(id)}/$index"
    private fun finalObjectKey(id: UUID, filename: String?): String {
        val safe = (filename ?: "file").replace(Regex("[^A-Za-z0-9._-]"), "_")
        val now = java.time.LocalDate.now()
        return "uploads/${now.year}/${String.format("%02d", now.monthValue)}/$id/$safe"
    }

    override fun createUpload(req: CreationRequest): CreationResult {
        // Validate TUS version unified with domain exceptions
        validateTusVersion(req.tusResumable)
        val metadata = parseMetadata(req.uploadMetadataHeader)

        val uploadConcat = req.uploadConcatHeader?.trim()
        if (!uploadConcat.isNullOrBlank()) {
            // Concatenation extension handling
            if (uploadConcat.equals("partial", ignoreCase = true)) {
                // Partial upload must have known length (no deferred)
                if (!req.uploadDeferLengthHeader.isNullOrBlank()) {
                    throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_DEFER_LENGTH, "not allowed for partial uploads")
                }
                val length = req.uploadLengthHeader?.toLongOrNull()
                    ?: throw MissingHeaderException(TusConstants.HEADER_UPLOAD_LENGTH)
                if (length < 0) throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_LENGTH, "must be >= 0")
                if (length > maxSizeBytes) throw RequestEntityTooLargeException(maxSizeBytes)

                // Create partial upload (with expiration)
                var entity = createUploadEntity(
                    length = length,
                    metadata = metadata,
                    expiresAtEpochMillis = Instant.now().toEpochMilli() + expirationMillis,
                    rawMetadataHeader = req.uploadMetadataHeader,
                    concatType = ConcatType.PARTIAL,
                    uploadConcatHeader = "partial"
                )
                // Allow creation-with-upload for partials
                if (req.body.isNotEmpty()) {
                    if (!isTusBinaryContentType(req.contentType)) {
                        throw UnsupportedMediaTypeTusException(req.contentType)
                    }
                    if (req.body.size.toLong() > length) {
                        throw UploadConflictException("Initial chunk would exceed declared Upload-Length $length")
                    }
                    entity = appendAtOffsetInternal(entity.id, 0L, req.body) ?: throw UploadNotFoundException(entity.id.toString())
                }
                return CreationResult(entity)
            } else if (uploadConcat.lowercase().startsWith("final;")) {
                // Final upload: no body, no Upload-Length/Defer-Length allowed
                if (req.body.isNotEmpty()) {
                    throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_CONCAT, "final upload must not include a request body")
                }
                if (!req.uploadLengthHeader.isNullOrBlank()) {
                    throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_LENGTH, "must not be present for final uploads")
                }
                if (!req.uploadDeferLengthHeader.isNullOrBlank()) {
                    throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_DEFER_LENGTH, "must not be present for final uploads")
                }
                // Parse part URLs list after 'final;'
                val partsSpec = uploadConcat.substringAfter("final;").trim()
                if (partsSpec.isBlank()) throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_CONCAT, "final must include list of part URLs")
                val urls = partsSpec.split(' ').filter { it.isNotBlank() }
                val partIdsRaw = urls.map { url ->
                    val path = try { java.net.URI(url).path } catch (_: Exception) { url }
                    path.substringAfterLast('/')
                }
                if (partIdsRaw.isEmpty()) throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_CONCAT, "no part ids parsed")
                val partIds = try {
                    partIdsRaw.map { UUID.fromString(it) }
                } catch (_: IllegalArgumentException) {
                    throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_CONCAT, "invalid UUID in parts list")
                }

                // Validate parts: must exist, be PARTIAL and complete
                var total: Long = 0
                val me = currentUserIdOrNull() ?: throw org.springframework.security.authentication.AuthenticationCredentialsNotFoundException("Authentication required")
                val admin = isAdmin()
                partIds.forEach { pid ->
                    val rec = readUploadEntity(pid) ?: throw UploadNotFoundException(pid.toString())
                    if (ConcatType.valueOf(rec.concatType) != ConcatType.PARTIAL) {
                        throw UploadConflictException("Referenced upload $pid is not a partial upload")
                    }
                    val len = rec.length ?: throw UploadConflictException("Partial $pid has unknown length")
                    if (rec.offset != len) {
                        throw UploadConflictException("Referenced partial $pid is not complete (offset=${rec.offset}, length=$len)")
                    }
                    // RBAC/ACL: Allow if admin, or same uploader, or (manager of same department for department-scoped uploads)
                    if (!admin) {
                        val sameOwner = rec.uploaderId == me
                        val dept = myDept()
                        val managerSameDept = isManager() && rec.desiredVisibility == com.example.demo.tus.entities.FileVisibility.DEPARTMENT && !rec.desiredDepartment.isNullOrBlank() && rec.desiredDepartment == dept
                        if (!(sameOwner || managerSameDept)) {
                            throw org.springframework.security.access.AccessDeniedException("Forbidden")
                        }
                    }
                    total += len
                }
                if (total > maxSizeBytes) throw RequestEntityTooLargeException(maxSizeBytes)

                // Create final by concatenating parts; no expiration for completed final
                val finalEntity = createFinalFromPartsInternal(
                    partIds = partIds,
                    metadata = metadata,
                    rawMetadataHeader = req.uploadMetadataHeader,
                    rawConcatHeader = uploadConcat
                ) ?: throw UploadNotFoundException("<final>")

                return CreationResult(finalEntity)
            } else {
                throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_CONCAT, "unsupported value '$uploadConcat'")
            }
        }

        // Normal creation (no concatenation)
        val length = parseLength(req.uploadLengthHeader, req.uploadDeferLengthHeader)
        if (length != null && length > maxSizeBytes) throw RequestEntityTooLargeException(maxSizeBytes)
        val expiresAt = Instant.now().toEpochMilli() + expirationMillis
        var entity = createUploadEntity(
            length = length,
            metadata = metadata,
            expiresAtEpochMillis = expiresAt,
            rawMetadataHeader = req.uploadMetadataHeader
        )
        if (req.body.isNotEmpty()) {
            if (!isTusBinaryContentType(req.contentType)) {
                throw UnsupportedMediaTypeTusException(req.contentType)
            }
            if (length != null && req.body.size.toLong() > length) {
                throw UploadConflictException("Initial chunk would exceed declared Upload-Length $length")
            }
            entity = appendAtOffsetInternal(entity.id, 0L, req.body) ?: throw UploadNotFoundException(entity.id.toString())
        }
        return CreationResult(entity)
    }

    override fun terminateUpload(id: String, tusResumable: String?) {
        validateTusVersion(tusResumable)
        val uuid = try {
            UUID.fromString(id)
        } catch (_: IllegalArgumentException) {
            throw UploadNotFoundException(id)
        }
        // Load current state to decide if termination is allowed
        val entity = readUploadEntity(uuid) ?: throw UploadNotFoundException(id)
        // RBAC/ACL: Only admin or the uploader can terminate
        requireCanAccess(entity)
        if (entity.status.equals("COMPLETED", ignoreCase = true)) {
            // Do not delete completed uploads
            throw UploadConflictException("Upload is already completed and cannot be terminated via TUS DELETE")
        }
        val deleted = deleteUploadInternal(uuid)
        if (!deleted) throw UploadNotFoundException(id)
    }

    @Transactional(readOnly = true)
    override fun headUpload(id: String, tusResumable: String?): HeadResult {
        validateTusVersion(tusResumable)
        val uuid = try {
            UUID.fromString(id)
        } catch (_: IllegalArgumentException) {
            throw UploadNotFoundException(id)
        }
        val entity = readUploadEntity(uuid) ?: throw UploadNotFoundException(id)
        // RBAC/ACL: Only admin or the uploader can inspect upload state
        requireCanAccess(entity)
        log.info(
            "event=head uploadId={} offset={} length={} status={} concatType= {}",
            uuid, entity.offset, entity.length, entity.status, entity.concatType
        )
        return HeadResult(
            offset = entity.offset,
            length = entity.length,
            uploadMetadataHeader = entity.rawMetadataHeader,
            uploadConcatHeader = entity.uploadConcatHeader
        )
    }

    override fun patchUpload(id: String, req: PatchRequest): PatchResult {
        validateTusVersion(req.tusResumable)
        // Validate content type
        if (!isTusBinaryContentType(req.contentType)) {
            throw UnsupportedMediaTypeTusException(req.contentType)
        }

        val uuid = try {
            UUID.fromString(id)
        } catch (_: IllegalArgumentException) {
            throw UploadNotFoundException(id)
        }
        log.info(
            "event=patch_start uploadId={} bodyBytes={} hasChecksum={} providedUploadLength={} providedOffset={}",
            uuid, req.body.size, !req.uploadChecksumHeader.isNullOrBlank(), req.uploadLengthHeader, req.uploadOffsetHeader
        )
        // Load current record or 404; lazy expiration already applied in readUpload
        var entity = readUploadEntity(uuid) ?: throw UploadNotFoundException(id)
        // RBAC/ACL: Only admin or the uploader can modify an upload
        requireCanAccess(entity)
        // Concatenation: final uploads are read-only per spec
        if (ConcatType.valueOf(entity.concatType) == ConcatType.FINAL) {
            throw ForbiddenTusOperationException("PATCH is not allowed on a final upload")
        }
        // If the upload is already COMPLETED: accept only empty body; otherwise, reject
        if (entity.status == "COMPLETED") {
            if (req.body.isNotEmpty()) {
                throw UploadConflictException("Upload is already completed; PATCH body must be empty")
            }
            return PatchResult(newOffset = entity.offset, expiresAtEpochMillis = entity.expiresAtEpochMillis, completed = true)
        }

        // If length was deferred and client now provides Upload-Length, set it (only once)
        if (entity.length == null && !req.uploadLengthHeader.isNullOrBlank()) {
            val newLength = req.uploadLengthHeader.toLongOrNull()
                ?: throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_LENGTH, "must be a non-negative integer")
            if (newLength < 0) throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_LENGTH, "must be >= 0")
            if (newLength > maxSizeBytes) throw RequestEntityTooLargeException(maxSizeBytes)
            if (newLength < entity.offset) throw UploadConflictException("Provided Upload-Length $newLength is less than current offset ${entity.offset}")
            entity = updateLengthIfDeferredInternal(uuid, newLength) ?: throw UploadNotFoundException(id)
            // Short-circuit: if setting the deferred length completed the upload, and body is empty,
            // return immediately without attempting to append
            if (entity.status == "COMPLETED" && req.body.isEmpty()) {
                val expectedOffsetAfter = when (val hdr = req.uploadOffsetHeader) {
                    null -> throw MissingHeaderException(TusConstants.HEADER_UPLOAD_OFFSET)
                    else -> hdr.toLongOrNull() ?: throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_OFFSET, "must be a non-negative integer")
                }
                if (expectedOffsetAfter != entity.offset) {
                    throw UploadConflictException("Upload-Offset does not match current offset ${entity.offset}")
                }
                return PatchResult(newOffset = entity.offset, expiresAtEpochMillis = entity.expiresAtEpochMillis, completed = true)
            }
        } else if (entity.length != null && !req.uploadLengthHeader.isNullOrBlank()) {
            // length already known, cannot change
            val providedRaw = req.uploadLengthHeader
            val provided = providedRaw.toLongOrNull()
            if (provided == null || provided != entity.length) {
                // Per our tests and desired behavior, changing or providing a different/invalid value is a 409 Conflict
                throw UploadConflictException("Upload-Length cannot be changed once set")
            }
        }

        val expectedOffset = when (val hdr = req.uploadOffsetHeader) {
            null -> throw MissingHeaderException(TusConstants.HEADER_UPLOAD_OFFSET)
            else -> hdr.toLongOrNull() ?: throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_OFFSET, "must be a non-negative integer")
        }

        // Offset must match current offset
        if (expectedOffset != entity.offset) {
            throw UploadConflictException("Upload-Offset does not match current offset ${entity.offset}")
        }

        // If length is known, ensure we don't exceed it
        val incoming = req.body.size.toLong()
        val declaredLength = entity.length
        if (declaredLength != null && entity.offset + incoming > declaredLength) {
            throw UploadConflictException("Chunk would exceed declared Upload-Length $declaredLength")
        }

        // Checksum extension: if Upload-Checksum header present, verify body against provided checksum.
        if (!req.uploadChecksumHeader.isNullOrBlank()) {
            // Expected format: "sha1 <base64>"; we only support sha1
            val parts = req.uploadChecksumHeader.trim().split(' ', limit = 2)
            if (parts.size != 2) {
                throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_CHECKSUM, "must be '<algo> <base64>'")
            }
            val algo = parts[0]
            val providedB64 = parts[1]
            if (algo.lowercase() != "sha1") {
                throw UnsupportedChecksumAlgorithmException(algo)
            }
            val providedBytes = try {
                Base64.getDecoder().decode(providedB64)
            } catch (_: IllegalArgumentException) {
                throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_CHECKSUM, "checksum value is not valid Base64")
            }
            val digest = java.security.MessageDigest.getInstance("SHA-1").digest(req.body)
            val matches = digest.contentEquals(providedBytes)
            if (!matches) {
                // Per spec: on mismatch, discard chunk and do not update offset
                throw ChecksumMismatchException()
            }
        }

        // Append and update offset
        val updated = appendAtOffsetInternal(uuid, expectedOffset, req.body)
            ?: throw UploadNotFoundException(id)

        return PatchResult(newOffset = updated.offset, expiresAtEpochMillis = updated.expiresAtEpochMillis, completed = updated.status == "COMPLETED")
    }

    private fun validateTusVersion(header: String?) {
        if (header == null) {
            throw MissingHeaderException(TusConstants.HEADER_TUS_RESUMABLE)
        }
        if (header != TusConstants.TUS_RESUMABLE_VERSION) {
            throw UnsupportedTusVersionException(TusConstants.TUS_RESUMABLE_VERSION)
        }
    }


    private fun parseLength(lengthHeader: String?, deferHeader: String?): Long? {
        if (deferHeader != null) {
            if (deferHeader != "1") {
                throw InvalidHeaderValueException(
                    TusConstants.HEADER_UPLOAD_DEFER_LENGTH,
                    "must be exactly '1' if present"
                )
            }
            if (!lengthHeader.isNullOrBlank()) {
                // Spec says request MUST include one of the headers, not both
                throw InvalidHeaderValueException(
                    TusConstants.HEADER_UPLOAD_DEFER_LENGTH,
                    "cannot be used together with ${TusConstants.HEADER_UPLOAD_LENGTH}"
                )
            }
            // Length is deferred: return null to indicate unknown length for now
            return null
        }
        if (lengthHeader == null) throw MissingHeaderException(TusConstants.HEADER_UPLOAD_LENGTH)
        val value = lengthHeader.toLongOrNull()
            ?: throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_LENGTH, "must be a non-negative integer")
        if (value < 0) throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_LENGTH, "must be >= 0")
        return value
    }

    // Kotlin
    private fun parseMetadata(metadataHeader: String?): Map<String, String> {
        if (metadataHeader.isNullOrBlank()) return emptyMap()

        if (metadataHeader.startsWith(',') || metadataHeader.endsWith(',')) {
            throw InvalidHeaderValueException(
                TusConstants.HEADER_UPLOAD_METADATA,
                "trailing or leading comma not allowed"
            )
        }

        val result = LinkedHashMap<String, String>()
        val decoder = Base64.getDecoder()
        val validKeyPattern = Regex("^[A-Za-z0-9._-]+$")

        metadataHeader
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { item ->
                val firstSpace = item.indexOf(' ')
                val key: String
                val value: String

                if (firstSpace < 0) {
                    key = item
                    value = ""
                } else {
                    key = item.substring(0, firstSpace)
                    val afterKey = item.substring(firstSpace)

                    // Reject multiple consecutive spaces (more than one space after key)
                    if (afterKey.length > 1 && afterKey[0] == ' ' && afterKey[1] == ' ') {
                        throw InvalidHeaderValueException(
                            TusConstants.HEADER_UPLOAD_METADATA,
                            "multiple spaces between key and value not allowed"
                        )
                    }

                    val b64Raw = afterKey.trimStart()
                    value = try {
                        String(decoder.decode(b64Raw))
                    } catch (_: IllegalArgumentException) {
                        throw InvalidHeaderValueException(
                            TusConstants.HEADER_UPLOAD_METADATA,
                            "value for key '$key' is not valid Base64"
                        )
                    }
                }

                if (!validKeyPattern.matches(key)) {
                    throw InvalidHeaderValueException(
                        TusConstants.HEADER_UPLOAD_METADATA,
                        "invalid key '$key' (must be ASCII alphanumeric with .-_ only)"
                    )
                }

                if (result.containsKey(key)) {
                    throw InvalidHeaderValueException(
                        TusConstants.HEADER_UPLOAD_METADATA,
                        "duplicate key '$key' is not allowed"
                    )
                }
                result[key] = value
            }

        return result
    }

    //-----------------------------

    private fun computeFinalChecksum(bucket: String, objectKey: String): String {
        // Compute SHA-1 of the final stored object and return as Base64
        val md = java.security.MessageDigest.getInstance("SHA-1")
        storage.getObject(bucket, objectKey).use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        val digest = md.digest()
        return Base64.getEncoder().encodeToString(digest)
    }


    private fun createUploadEntity(
        length: Long?,
        metadata: Map<String, String>,
        expiresAtEpochMillis: Long,
        rawMetadataHeader: String?,
        concatType: ConcatType = ConcatType.NONE,
        uploadConcatHeader: String? = null,
        targetFileId: UUID? = null
    ): UploadEntity {
        val visFromScope = normalizeScope(metadata["scope"]) ?: com.example.demo.tus.entities.FileVisibility.PERSONAL
        val desiredDeptLocal = if (visFromScope == com.example.demo.tus.entities.FileVisibility.PERSONAL) null else metadata["department"]?.ifBlank { null }
        if (visFromScope == com.example.demo.tus.entities.FileVisibility.DEPARTMENT) {
            if (desiredDeptLocal == null) {
                throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_METADATA, "department is required when scope=department")
            }
            // Department must exist in UDS
            val knownDepts = try { userClient.departments() } catch (_: Exception) { emptyList() }
            if (knownDepts.isEmpty() || !knownDepts.contains(desiredDeptLocal)) {
                throw IllegalArgumentException("Unknown department: '$desiredDeptLocal'")
            }
            // Non-admin users can only set their own department
            if (!isAdmin()) {
                val dept = myDept()
                if (dept == null || dept != desiredDeptLocal) {
                    throw org.springframework.security.access.AccessDeniedException("Forbidden: department mismatch")
                }
            }
        }
        val uploader = currentUserIdOrNull() ?: throw org.springframework.security.authentication.AuthenticationCredentialsNotFoundException("Authentication required")
        val entity = UploadEntity(
            filename = metadata["filename"],
            contentType = metadata["contentType"],
            length = length,
            offset = 0,
            rawMetadataHeader = rawMetadataHeader,
            status = "PENDING",
            bucket = bucket,
            objectKey = null,
            chunkCount = 0,
            checksum = null,
            concatType = concatType.name,
            uploadConcatHeader = uploadConcatHeader,
            expiresAtEpochMillis = expiresAtEpochMillis,
            createdAt = Instant.now(),
            completedAt = null,
            uploaderId = uploader,
            desiredVisibility = visFromScope,
            desiredDepartment = desiredDeptLocal,
            targetFileId = targetFileId
        )
        storage.ensureBucket(bucket)
        val saved = jpaRepo.save(entity)
        log.info("event=create uploadId={} status={} length={} concatType={} expiresAt={} bucket={}", saved.id, saved.status, saved.length, saved.concatType, saved.expiresAtEpochMillis, saved.bucket)
        return saved
    }

    private fun createFinalFromPartsInternal(
        partIds: List<UUID>,
        metadata: Map<String, String>,
        rawMetadataHeader: String?,
        rawConcatHeader: String
    ): UploadEntity? {
        // Look up parts and compute total
        var total = 0L
        partIds.forEach { pid ->
            val part = jpaRepo.findById(pid).orElse(null) ?: return null
            val len = part.length ?: return null
            if (part.offset != len) return null
            total += len
        }
        log.info("event=compose_final_start partsCount={} totalSize={} mergeMode=CLIENT_SIDE", partIds.size, total)
        val id = UUID.randomUUID()
        val filename = metadata["filename"]
        val finalKey = finalObjectKey(id, filename)
        // Pre-create the final UploadEntity so we can mark FAILED on errors
        val visFromScope2 = normalizeScope(metadata["scope"]) ?: com.example.demo.tus.entities.FileVisibility.PERSONAL
        val desiredDept2 = if (visFromScope2 == com.example.demo.tus.entities.FileVisibility.PERSONAL) null else metadata["department"]?.ifBlank { null }
        if (visFromScope2 == com.example.demo.tus.entities.FileVisibility.DEPARTMENT) {
            if (desiredDept2 == null) {
                throw InvalidHeaderValueException(TusConstants.HEADER_UPLOAD_METADATA, "department is required when scope=department")
            }
            if (!isAdmin()) {
                val dept = myDept()
                if (dept == null || dept != desiredDept2) {
                    throw org.springframework.security.access.AccessDeniedException("Forbidden: department mismatch")
                }
            }
        }
        val uploader2 = currentUserIdOrNull() ?: throw org.springframework.security.authentication.AuthenticationCredentialsNotFoundException("Authentication required")
        var entity = UploadEntity(
            id = id,
            filename = filename,
            contentType = metadata["contentType"],
            length = total,
            offset = 0,
            rawMetadataHeader = rawMetadataHeader,
            status = "PENDING",
            bucket = bucket,
            objectKey = null,
            chunkCount = 0,
            checksum = null,
            concatType = ConcatType.FINAL.name,
            uploadConcatHeader = rawConcatHeader,
            mergeMode = "CLIENT_SIDE",
            expiresAtEpochMillis = Instant.now().toEpochMilli() + expirationMillis,
            createdAt = Instant.now(),
            completedAt = null,
            uploaderId = uploader2,
            desiredVisibility = visFromScope2,
            desiredDepartment = desiredDept2
        )
        entity = jpaRepo.save(entity)

        // Fallback streaming compose: stream all partials' FINAL OBJECTS into a temp file, then upload in one go
        val tmp = java.nio.file.Files.createTempFile("tus-final-", ".tmp")
        var totalParts = 0
        try {
            java.nio.file.Files.newOutputStream(tmp, java.nio.file.StandardOpenOption.WRITE).use { out ->
                partIds.forEach { pid ->
                    val p = jpaRepo.findById(pid).orElse(null) ?: return null
                    val key = p.objectKey ?: return null
                    storage.getObject(bucket, key).use { input ->
                        input.copyTo(out)
                    }
                    totalParts += 1
                }
            }
            // Upload the composed temp file as the final object
            java.io.FileInputStream(tmp.toFile()).use { fis ->
                storage.putObjectStream(bucket, finalKey, fis, total)
            }
            // Compute final checksum by reading the final object
            val finalChecksumB64 = computeFinalChecksum(bucket, finalKey)
            // Update entity to COMPLETED
            entity.objectKey = finalKey
            entity.offset = total
            entity.status = "COMPLETED"
            entity.completedAt = Instant.now()
            entity.chunkCount = totalParts
            entity.checksum = finalChecksumB64
            entity.mergeMode = "CLIENT_SIDE"
            entity = jpaRepo.save(entity)
            // materialize File + first FileVersion for composed final uploads as well
            try {
                val (realFile, realVersion) = versioning.materializeFromCompletedUpload(entity)
                sendUploadEvent(realFile,realVersion)
            } catch (ex: Exception) {
                log.error("event=version_materialization_error uploadId={} message={}", entity.id, ex.message, ex)
            }

            return entity
        } catch (_: Exception) {
            // Mark FAILED and propagate as 503
            entity.status = "FAILED"
            jpaRepo.save(entity)
            throw StorageUnavailableException("Storage error while composing final upload from parts")
        } finally {
            try { java.nio.file.Files.deleteIfExists(tmp) } catch (_: Exception) {}
        }
    }

    private fun readUploadEntity(id: UUID): UploadEntity? {
        val u = jpaRepo.findById(id).orElse(null) ?: return null
        // Lazy expiration: if expired and not complete, perform cleanup and delete, then return null.
        // Note: expiresAtEpochMillis is now non-null; we skip expiration for COMPLETED records
        val now = System.currentTimeMillis()
        if (now > u.expiresAtEpochMillis && u.status != "COMPLETED") {
            // Best-effort cleanup of MinIO parts and final object, plus local temp buffer
            val parts = u.chunkCount
            for (i in 0 until parts) {
                storage.deleteObject(u.bucket, partObject(id, i))
            }
            var finalDeleted = false
            u.objectKey?.let { storage.deleteObject(u.bucket, it); finalDeleted = true }
            try {
                u.tempFilePath?.let { java.nio.file.Files.deleteIfExists(java.nio.file.Path.of(it)) }
            } catch (_: Exception) {}
            jpaRepo.deleteById(id)
            log.info("event=expired_cleanup uploadId={} partsDeleted={} finalDeleted={} bucket={}", id, parts, finalDeleted, u.bucket)
            return null
        }
        return u
    }

    private val FIVE_MB: Long = 5L * 1024L * 1024L

    private fun ensureTempFile(u: UploadEntity): java.nio.file.Path {
        val existing = u.tempFilePath
        if (!existing.isNullOrBlank()) return java.nio.file.Path.of(existing)
        val tmp = java.nio.file.Files.createTempFile("tus-", "-buf")
        u.tempFilePath = tmp.toString()
        return tmp
    }

    private fun flushFullPartsToMinio(u: UploadEntity) {
        // If buffer has reached at least 5MiB, upload the WHOLE buffered content as a single part.
        // This preserves larger client chunks instead of slicing them into fixed 5MiB pieces.
        val path = ensureTempFile(u)
        val buffered = u.bufferedSize
        if (buffered < FIVE_MB) return
        val bytes = java.nio.file.Files.readAllBytes(path)
        val partIdx = u.chunkCount
        storage.putObject(bucket, partObject(u.id, partIdx), bytes)
        u.chunkCount = partIdx + 1
        // Clear temp file and reset buffer
        java.nio.file.Files.write(path, ByteArray(0))
        u.bufferedSize = 0
    }

    private fun appendAtOffsetInternal(id: UUID, expectedOffset: Long, data: ByteArray): UploadEntity? {
        val opStart = System.nanoTime()
        val u = jpaRepo.findById(id).orElse(null) ?: return null
        if (u.offset != expectedOffset) {
            // Return current view; caller will raise conflict
            return readUploadEntity(id)
        }
        try {
            // On first successful write, transition PENDING -> UPLOADING (applies to all kinds except final)
            if (u.status == "PENDING" && data.isNotEmpty()) {
                u.status = "UPLOADING"
            }
            // Fast-path: if no buffered data and incoming chunk >= 5MiB, upload directly as a part to MinIO
            if (u.bufferedSize == 0L && data.size.toLong() >= FIVE_MB) {
                val partIdx = u.chunkCount
                storage.putObject(bucket, partObject(id, partIdx), data)
                u.chunkCount = partIdx + 1
                u.offset = u.offset + data.size
                log.info("event=chunk_accepted uploadId={} chunkBytes={} newOffset={} chunkCount={} bufferedBytes={} bucket={}", id, data.size, u.offset, u.chunkCount, u.bufferedSize, bucket)
            } else {
                // Append data to temp buffer file
                val path = ensureTempFile(u)
                java.nio.file.Files.write(path, data, java.nio.file.StandardOpenOption.APPEND)
                u.bufferedSize += data.size
                u.offset = u.offset + data.size
                log.info(
                    "event=chunk_accepted uploadId={} chunkBytes={} newOffset={} chunkCount={} bufferedBytes={} bucket={}",
                    id, data.size, u.offset, u.chunkCount, u.bufferedSize, bucket
                )
                // Flush full 5MiB parts
                flushFullPartsToMinio(u)
            }

            // Complete?
            if (u.length != null && u.offset == u.length) {
                // Flush remainder as last part (can be < 5MiB)
                if (u.bufferedSize > 0) {
                    val path = ensureTempFile(u)
                    val bytes = java.nio.file.Files.readAllBytes(path)
                    val partIdx = u.chunkCount
                    storage.putObject(bucket, partObject(id, partIdx), bytes)
                    u.chunkCount = partIdx + 1
                    u.bufferedSize = 0
                    // clear file content
                    java.nio.file.Files.write(path, ByteArray(0))
                }
                val finalKey = finalObjectKey(id, u.filename)
                val sources = (0 until u.chunkCount).map { idx -> partObject(id, idx) }
                if (sources.isNotEmpty()) {
                    storage.composeObjects(bucket, sources, finalKey)
                    // Cleanup part objects for this upload after successful compose
                    sources.forEach { src ->
                        storage.deleteObject(bucket, src)
                    }
                }
                u.objectKey = finalKey
                u.status = "COMPLETED"
                u.completedAt = Instant.now()
                u.mergeMode = "SERVER_SIDE"
                // compute and store final checksum
                u.checksum = computeFinalChecksum(bucket, finalKey)
                // delete temp file if any was used
                try {
                    u.tempFilePath?.let { java.nio.file.Files.deleteIfExists(java.nio.file.Path.of(it)) }
                } catch (_: Exception) {}
                u.tempFilePath = null
                val tookMs = (System.nanoTime() - opStart) / 1_000_000
                log.info("event=complete uploadId={} objectKey={} totalSize={} checksum={} mergeMode={} tookMs={}", id, finalKey, u.offset, u.checksum, u.mergeMode, tookMs)
            }
            val saved = jpaRepo.save(u)
            // materialize File + first FileVersion when an upload completes
            if (saved.status == "COMPLETED") {
                try {
                    val (realFile, realVersion) = versioning.materializeFromCompletedUpload(saved)
                    sendUploadEvent(realFile,realVersion)
                } catch (ex: Exception) {
                    // Do not fail the TUS flow; just log the error. E2E will catch on later services.
                    log.error("event=version_materialization_error uploadId={} message={}", id, ex.message, ex)
                }
            }
            return readUploadEntity(id)
        } catch (ex: Exception) {
            // Non-recoverable storage error: mark as FAILED and propagate
            log.error("event=storage_error stage=append uploadId={} message={}", id, ex.message, ex)
            u.status = "FAILED"
            jpaRepo.save(u)
            throw StorageUnavailableException("Storage error while writing/uploading parts", ex)
        }
    }

    private fun updateLengthIfDeferredInternal(id: UUID, newLength: Long): UploadEntity? {
        val u = jpaRepo.findById(id).orElse(null) ?: return null
        if (u.length == null) {
            u.length = newLength
            // if offset already equals new length, mark complete now
            if (u.offset == newLength) {
                try {
                    // Flush any remaining buffered bytes as last part
                    val path = u.tempFilePath?.let { java.nio.file.Path.of(it) }
                    if (u.bufferedSize > 0 && path != null) {
                        val bytes = java.nio.file.Files.readAllBytes(path)
                        val partIdx = u.chunkCount
                        storage.putObject(bucket, partObject(id, partIdx), bytes)
                        u.chunkCount = partIdx + 1
                        u.bufferedSize = 0
                        try { java.nio.file.Files.write(path, ByteArray(0)) } catch (_: Exception) {}
                    }
                    val finalKey = finalObjectKey(id, u.filename)
                    val sources = (0 until u.chunkCount).map { idx -> partObject(id, idx) }
                    if (sources.isNotEmpty()) {
                        storage.composeObjects(bucket, sources, finalKey)
                        // Cleanup part objects for this upload after successful compose
                        sources.forEach { src ->
                            storage.deleteObject(bucket, src)
                        }
                    }
                    u.objectKey = finalKey
                    u.status = "COMPLETED"
                    u.completedAt = Instant.now()
                    u.mergeMode = "SERVER_SIDE"
                    // compute and store final checksum
                    u.checksum = computeFinalChecksum(bucket, finalKey)
                    // delete temp file
                    try { if (path != null) java.nio.file.Files.deleteIfExists(path) } catch (_: Exception) {}
                    u.tempFilePath = null
                    val tookMs = 0 // not tracking separate timer here
                    log.info("event=complete uploadId={} objectKey={} totalSize={} checksum={} mergeMode={} tookMs={}", id, finalKey, u.offset, u.checksum, u.mergeMode, tookMs)
                } catch (ex: Exception) {
                    log.error("event=storage_error stage=complete_deferred uploadId={} message={}", id, ex.message, ex)
                    u.status = "FAILED"
                    jpaRepo.save(u)
                    throw StorageUnavailableException("Storage error while completing deferred-length upload", ex)
                }
            }
            val saved = jpaRepo.save(u)
            // Also trigger materialization here when completion happens via deferred-length path
            if (saved.status == "COMPLETED") {
                try {
                    //After we catch the realFile and the version, we use them to handle the event to send
                    val (realFile, realVersion) = versioning.materializeFromCompletedUpload(saved)
                    sendUploadEvent(realFile, realVersion)
                } catch (ex: Exception) {
                    log.error("event=version_materialization_error uploadId={} message={}", id, ex.message, ex)
                }
            }
        }
        return readUploadEntity(id)
    }

    private fun deleteUploadInternal(id: UUID): Boolean {
        val u = jpaRepo.findById(id).orElse(null) ?: return false
        // delete parts and final object
        val parts = u.chunkCount
        for (i in 0 until parts) storage.deleteObject(bucket, partObject(id, i))
        var finalDeleted = false
        u.objectKey?.let { storage.deleteObject(bucket, it); finalDeleted = true }
        // delete temp buffer file if exists
        u.tempFilePath?.let {
            try { java.nio.file.Files.deleteIfExists(java.nio.file.Path.of(it)) } catch (_: Exception) {}
        }
        jpaRepo.deleteById(id)
        log.info("event=terminate uploadId={} partsDeleted={} finalDeleted={} bucket={}", id, parts, finalDeleted, bucket)
        return true
    }
//Function to handle sending event with kafka
private fun sendUploadEvent(file: FileEntity, version: FileVersionEntity) {
    try {
        val event = FileUploadedEvent(
            fileVersionId = version.id.toString(),
            fileId = file.id.toString(),
            ownerUserId = file.ownerUserId.toString(),
            filename = version.filename ?: "unknown",
            contentType = version.contentType ?: "application/octet-stream"
        )

        log.info("Sending Kafka event for fileId={} versionId={}", file.id, version.id)

        kafkaTemplate.send(topic, file.id.toString(), event)
    } catch (ex: Exception) {
        log.error("Failed to send Kafka event for fileId={}: {}", file.id, ex.message)
    }
}
}

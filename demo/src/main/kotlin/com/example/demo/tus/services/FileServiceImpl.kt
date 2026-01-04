package com.example.demo.tus.services

import com.example.demo.tus.dto.CreationRequest
import com.example.demo.tus.dto.CreationResult
import com.example.demo.tus.dto.FileResponse
import com.example.demo.tus.dto.FileVersionSummary
import com.example.demo.tus.entities.FileEntity
import com.example.demo.tus.entities.FileVersionEntity
import com.example.demo.tus.exceptions.FileNotFoundException
import com.example.demo.tus.repositories.FileRepository
import com.example.demo.tus.repositories.FileVersionRepository
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.io.InputStream
import java.util.UUID

@Service
class FileServiceImpl(
    private val fileRepo: FileRepository,
    private val versionRepo: FileVersionRepository,
    private val storage: StorageService,
    private val tusService: TusUploadService,
    @param:Value("\${storage.minio.bucket:lab02}") private val bucket: String,
    private val userClient: com.example.demo.user.client.UserDetailClient,
    private val shareRepo: com.example.demo.tus.repositories.FileShareRepository,
) : FileService {

    private val log = org.slf4j.LoggerFactory.getLogger(FileServiceImpl::class.java)

    private fun authOrNull() = org.springframework.security.core.context.SecurityContextHolder.getContext().authentication
    private fun hasRole(role: String): Boolean = authOrNull()?.authorities?.any { it.authority == "ROLE_" + role } == true
    private fun currentUserId(): java.util.UUID? {
        val p = authOrNull()?.principal
        val sub = if (p is org.springframework.security.oauth2.jwt.Jwt) p.subject else null
        return try { if (sub != null) java.util.UUID.fromString(sub) else null } catch (_: Exception) { null }
    }

    private fun myDept(): String? {
        val me = currentUserId() ?: return null
        return try { userClient.departmentOf(me) } catch (_: Exception) { null }
    }

    private fun canRead(file: FileEntity): Boolean {
        if (hasRole("admin")) return true
        val me = currentUserId()
        if (me != null && file.ownerUserId == me) return true
        // Shares
        if (me != null && file.shares.any { it.userId == me && (it.permission == com.example.demo.tus.entities.Permission.READ || it.permission == com.example.demo.tus.entities.Permission.WRITE) }) return true
        // Department visibility for Staff/Manager on department files
        val dept = myDept()
        if (file.visibility == com.example.demo.tus.entities.FileVisibility.DEPARTMENT && !file.department.isNullOrBlank() && dept != null && file.department == dept) {
            // any authenticated staff/manager can read department files of their dept
            if (hasRole("staff") || hasRole("manager")) return true
        }
        return false
    }

    private fun canWrite(file: FileEntity): Boolean {
        if (hasRole("admin")) return true
        val me = currentUserId()
        if (me != null && file.ownerUserId == me) return true
        if (me != null && file.shares.any { it.userId == me && it.permission == com.example.demo.tus.entities.Permission.WRITE }) return true
        // Manager can write files of their department
        val dept = myDept()
        if (hasRole("manager") && file.visibility == com.example.demo.tus.entities.FileVisibility.DEPARTMENT && !file.department.isNullOrBlank() && dept != null && file.department == dept) return true
        return false
    }

    private fun toSummary(v: FileVersionEntity): FileVersionSummary = FileVersionSummary(
        versionNumber = v.versionNumber,
        filename = v.filename,
        contentType = v.contentType,
        size = v.size,
        checksum = v.checksum,
        uploadedAt = v.uploadDate,
        summary = v.summary,
        keywords = v.keywords.toList(),
        sensitivity = v.sensitivity,
        aiProcessingStatus = v.aiProcessingStatus
    )

    private fun toResponse(f: FileEntity): FileResponse = FileResponse(
        id = f.id,
        ownerUserId = f.ownerUserId,
        visibility = f.visibility,
        department = f.department,
        currentVersion = f.currentVersion?.let { toSummary(it) },
        totalVersions = f.versions.size,
        createdAt = f.createdAt,
        updatedAt = f.updatedAt
    )

    private fun pageable(page: Int?, size: Int?): org.springframework.data.domain.Pageable? {
        if (page == null || size == null) return null
        val p = page.coerceAtLeast(0)
        val s = size.coerceIn(1, 200)
        return org.springframework.data.domain.PageRequest.of(p, s)
    }

    @Transactional(readOnly = true)
    override fun listOwnedByCurrent(userId: UUID?, page: Int?, size: Int?): List<FileResponse> {
        val me = currentUserId() ?: throw org.springframework.security.authentication.AuthenticationCredentialsNotFoundException("Authentication required")
        val target = if (userId != null) {
            // Only admin can override arbitrary user; manager can override only within own department
            if (hasRole("admin")) userId
            else if (hasRole("manager")) {
                val myDept = myDept()
                val targetDept = try { userClient.departmentOf(userId) } catch (_: Exception) { null }
                if (myDept != null && targetDept != null && myDept == targetDept) userId else throw org.springframework.security.access.AccessDeniedException("Forbidden")
            } else {
                throw org.springframework.security.access.AccessDeniedException("Forbidden")
            }
        } else me
        val pg = pageable(page, size)
        val list = if (pg == null) fileRepo.findByOwnerUserId(target) else fileRepo.findByOwnerUserId(target, pg).content
        return list.map { toResponse(it) }
    }

    @Transactional(readOnly = true)
    override fun listDepartmentVisible(departmentOverride: String?, page: Int?, size: Int?): List<FileResponse> {
        // Admin can see all department files, even without a department assigned
        if (hasRole("admin") && departmentOverride.isNullOrBlank()) {
            val pg = pageable(page, size)
            val list = if (pg == null) fileRepo.findByVisibility(com.example.demo.tus.entities.FileVisibility.DEPARTMENT)
                       else fileRepo.findByVisibility(com.example.demo.tus.entities.FileVisibility.DEPARTMENT, pg).content
            return list.map { toResponse(it) }
        }

        val dept = if (departmentOverride.isNullOrBlank()) {
            myDept() ?: throw org.springframework.security.access.AccessDeniedException("Department unknown")
        } else {
            if (hasRole("admin")) departmentOverride
            else if (hasRole("manager")) {
                val myDept = myDept()
                if (myDept != null && myDept == departmentOverride) departmentOverride else throw org.springframework.security.access.AccessDeniedException("Forbidden")
            } else {
                throw org.springframework.security.access.AccessDeniedException("Forbidden")
            }
        }
        val pg = pageable(page, size)
        val list = if (pg == null) fileRepo.findByVisibilityAndDepartment(com.example.demo.tus.entities.FileVisibility.DEPARTMENT, dept)
                   else fileRepo.findByVisibilityAndDepartment(com.example.demo.tus.entities.FileVisibility.DEPARTMENT, dept, pg).content
        return list.map { toResponse(it) }
    }

    @Transactional(readOnly = true)
    override fun listSharedToCurrent(userId: UUID?, page: Int?, size: Int?): List<FileResponse> {
        val me = currentUserId() ?: throw org.springframework.security.authentication.AuthenticationCredentialsNotFoundException("Authentication required")
        val target = if (userId != null) {
            if (hasRole("admin")) userId
            else if (hasRole("manager")) {
                val myDept = myDept()
                val targetDept = try { userClient.departmentOf(userId) } catch (_: Exception) { null }
                if (myDept != null && targetDept != null && myDept == targetDept) userId else throw org.springframework.security.access.AccessDeniedException("Forbidden")
            } else throw org.springframework.security.access.AccessDeniedException("Forbidden")
        } else me
        val shares = shareRepo.findByUserId(target)
        val files = shares.map { it.file }.distinct()
        // Optional pagination applied after fetch; for large datasets consider repository-level paging
        val sliced = if (page != null && size != null) {
            val p = page.coerceAtLeast(0)
            val s = size.coerceIn(1, 200)
            val from = (p * s).coerceAtMost(files.size)
            val to = (from + s).coerceAtMost(files.size)
            files.subList(from, to)
        } else files
        return sliced.map { toResponse(it) }
    }

    private fun getFileOr404(fileId: UUID): FileEntity =
        fileRepo.findById(fileId).orElseThrow { FileNotFoundException(fileId.toString()) }

    @Transactional(readOnly = true)
    override fun getFileById(fileId: UUID): FileResponse {
        val f = getFileOr404(fileId)
        if (!canRead(f)) throw org.springframework.security.access.AccessDeniedException("Forbidden")
        return toResponse(f)
    }

    @Transactional(readOnly = true)
    override fun getFileVersion(fileId: UUID, versionNumber: Int): FileVersionSummary {
        val file = getFileOr404(fileId)
        if (!canRead(file)) throw org.springframework.security.access.AccessDeniedException("Forbidden")
        val version = file.versions.firstOrNull { it.versionNumber == versionNumber }
            ?: throw FileNotFoundException("File version not found: $fileId v$versionNumber")
        return toSummary(version)
    }

    @Transactional
    override fun deleteFile(fileId: UUID) {
        val file = getFileOr404(fileId)
        if (!canWrite(file)) throw org.springframework.security.access.AccessDeniedException("Forbidden")
        var deleted = 0
        file.versions.forEach { v ->
            // Delete canonical object
            try {
                storage.deleteObject(bucket, v.objectKey)
                deleted++
            } catch (_: Exception) {
                // best-effort
            }
            // Delete original TUS final object
            val orig = v.originalObjectKey
            if (!orig.isNullOrBlank() && orig != v.objectKey) { //should always be true
                try {
                    storage.deleteObject(bucket, orig)
                    deleted++
                } catch (_: Exception) {
                    // best-effort
                }
            }
        }
        fileRepo.delete(file)
        log.info("event=file_delete fileId={} versions={} objectsDeleted={} bucket={}", fileId, file.versions.size, deleted, bucket)
    }

    @Transactional
    override fun initNewVersionUpload(fileId: UUID, request: CreationRequest): CreationResult {
        val file = getFileOr404(fileId)
        if (!canWrite(file)) throw org.springframework.security.access.AccessDeniedException("Forbidden")
        val res = tusService.createVersionUpload(fileId, request)
        log.info("event=version_init fileId={} uploadId={} offset={}", fileId, res.record.id, res.record.offset)
        return res
    }

    @Transactional(readOnly = true)
    override fun downloadFileVersion(fileId: UUID, versionNumber: Int?): InputStream {
        val file = getFileOr404(fileId)
        if (!canRead(file)) throw org.springframework.security.access.AccessDeniedException("Forbidden")
        val version = if (versionNumber == null) {
            file.currentVersion ?: throw FileNotFoundException("No current version for file $fileId")
        } else {
            file.versions.firstOrNull { it.versionNumber == versionNumber }
                ?: throw FileNotFoundException("File version not found: $fileId v$versionNumber")
        }
        return storage.getObject(bucket, version.objectKey)
    }
    @Transactional(readOnly = true)
    override fun downloadFileVersionContent(fileVersionId: UUID): InputStream {
        // Usa 'versionRepo' (come definito nel costruttore), non 'fileVersionRepository'
        val version = versionRepo.findById(fileVersionId)
            .orElseThrow { com.example.demo.tus.exceptions.FileNotFoundException("File version not found: $fileVersionId") }

        // Usa 'storage' (come definito nel costruttore) e 'getObject'
        return storage.getObject(bucket, version.objectKey)
    }

    // NUOVO METODO: Salva i metadati AI
    @Transactional
    override fun saveAiMetadata(fileVersionId: UUID, metadata: com.example.demo.tus.dto.AiMetadataRequest) {
        // Usa 'versionRepo'
        val version = versionRepo.findById(fileVersionId)
            .orElseThrow { com.example.demo.tus.exceptions.FileNotFoundException("File version not found: $fileVersionId") }

        // Aggiorna i campi
        version.summary = metadata.summary
        if (metadata.keywords != null) {
            version.keywords = metadata.keywords.toMutableList()
        }
        version.sensitivity = metadata.sensitivity
        version.aiProcessingStatus = metadata.aiProcessingStatus ?: "COMPLETED"

        // Salva
        versionRepo.save(version)
    }
}


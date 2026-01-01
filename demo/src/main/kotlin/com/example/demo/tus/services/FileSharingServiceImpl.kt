package com.example.demo.tus.services

import com.example.demo.tus.dto.FileShareDto
import com.example.demo.tus.dto.toDto
import com.example.demo.tus.entities.FileShareEntity
import com.example.demo.tus.entities.Permission
import com.example.demo.tus.exceptions.FileNotFoundException
import com.example.demo.tus.repositories.FileRepository
import com.example.demo.tus.repositories.FileShareRepository
import com.example.demo.user.client.UserDetailClient
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.*

@Service
class FileSharingServiceImpl(
    private val fileRepo: FileRepository,
    private val shareRepo: FileShareRepository,
    private val userClient: UserDetailClient,
): FileSharingService {

    private val log = LoggerFactory.getLogger(FileSharingServiceImpl::class.java)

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
    private fun canManageShares(file: com.example.demo.tus.entities.FileEntity): Boolean {
        if (hasRole("admin")) return true
        val me = currentUserId()
        if (me != null && file.ownerUserId == me) return true
        // Manager of same department can manage shares of department files
        if (hasRole("manager")
            && file.visibility == com.example.demo.tus.entities.FileVisibility.DEPARTMENT
            && !file.department.isNullOrBlank()
        ) {
            val dept = myDept()
            if (dept != null && file.department == dept) return true
        }
        return false
    }

    @Transactional(readOnly = true)
    override fun listShares(fileId: UUID): List<FileShareDto> {
        val file = fileRepo.findById(fileId).orElseThrow { FileNotFoundException(fileId.toString()) }
        // Anyone who can read the file can see its shares? keep conservative: only managers/admin/owner for now
        if (!(hasRole("admin") || canManageShares(file))) throw org.springframework.security.access.AccessDeniedException("Forbidden")
        return shareRepo.findByFile_Id(fileId).map { it.toDto() }
    }

    @Transactional
    override fun addShare(fileId: UUID, userId: UUID, permission: Permission): FileShareDto {
        val file = fileRepo.findById(fileId).orElseThrow { FileNotFoundException(fileId.toString()) }
        if (!canManageShares(file)) throw org.springframework.security.access.AccessDeniedException("Forbidden")
        // validate user exists via UserDetailService REST client per spec
        if (!userClient.exists(userId)) {
            throw IllegalArgumentException("Target user not found: $userId")
        }
        // Additional rule: for DEPARTMENT files, shares can be created only for users in the same department
        if (file.visibility == com.example.demo.tus.entities.FileVisibility.DEPARTMENT) {
            val fileDept = file.department
            // should not happen, but double check
            if (fileDept.isNullOrBlank()) {
                throw IllegalStateException("Department-scoped file without department set")
            }
            val targetDept = try { userClient.departmentOf(userId) } catch (_: Exception) { null }
            if (targetDept == null || targetDept != fileDept) {
                throw IllegalArgumentException("Cannot share a department file outside its department; required='$fileDept'")
            }
        }
        // prevent duplicates
        if (shareRepo.existsByFile_IdAndUserId(fileId, userId)) {
            // If already exists, update permission
            val existing = shareRepo.findByFile_Id(fileId).first { it.userId == userId }
            existing.permission = permission
            val saved = shareRepo.save(existing)
            log.info("event=share_update fileId={} shareId={} userId={} permission={}", fileId, saved.id, userId, permission)
            return saved.toDto()
        }
        val share = FileShareEntity(
            file = file,
            userId = userId,
            permission = permission
        )
        val saved = shareRepo.save(share)
        log.info("event=share_create fileId={} shareId={} userId={} permission={}", fileId, saved.id, userId, permission)
        return saved.toDto()
    }

    @Transactional
    override fun deleteShare(fileId: UUID, shareId: UUID) {
        // Ensure the share belongs to the file
        val share = shareRepo.findByIdAndFile_Id(shareId, fileId)
            ?: throw IllegalArgumentException("Share not found: $shareId for file $fileId")
        if (!canManageShares(share.file)) throw org.springframework.security.access.AccessDeniedException("Forbidden")
        shareRepo.deleteById(share.id)
        log.info("event=share_delete fileId={} shareId={} userId={} permission={}", fileId, shareId, share.userId, share.permission)
    }

    @Transactional(readOnly = true)
    override fun listSharedWith(userId: UUID): List<FileShareDto> {
        // allow only the authenticated user to see their own shares, or admins.
        val me = currentUserId()
        val isAdmin = hasRole("admin")
        if (!isAdmin && (me == null || me != userId)) {
            throw org.springframework.security.access.AccessDeniedException("Forbidden")
        }
        return shareRepo.findByUserId(userId).map { it.toDto() }
    }
}

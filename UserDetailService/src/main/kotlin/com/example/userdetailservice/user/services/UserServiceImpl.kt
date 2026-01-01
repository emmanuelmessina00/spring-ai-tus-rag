package com.example.userdetailservice.user.services

import com.example.userdetailservice.user.dto.PageResponse
import com.example.userdetailservice.user.dto.UserRequest
import com.example.userdetailservice.user.dto.UserResponse
import com.example.userdetailservice.user.dto.UserUpdateRequest
import com.example.userdetailservice.user.entities.UserEntity
import com.example.userdetailservice.user.repositories.UserRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import org.springframework.http.HttpStatus
import java.util.*

@Service
@Transactional
class UserServiceImpl(
    private val userRepository: UserRepository
): UserService {

    private val log = LoggerFactory.getLogger(UserServiceImpl::class.java)

    override fun list(page: Int, size: Int): PageResponse<UserResponse> {
        val pageable = PageRequest.of(page.coerceAtLeast(0), size.coerceIn(1, 200))
        val pageObj = userRepository.findAll(pageable)
        log.info("event=user_list page={} size={} totalElements={}", pageObj.number, pageObj.size, pageObj.totalElements)
        return PageResponse(
            content = pageObj.content.map { it.toResponse() },
            page = pageObj.number,
            size = pageObj.size,
            totalElements = pageObj.totalElements,
            totalPages = pageObj.totalPages
        )
    }

    override fun get(id: UUID): UserResponse =
        userRepository.findById(id).orElseThrow { 
            log.warn("event=user_get_not_found id={}", id)
            ResponseStatusException(HttpStatus.NOT_FOUND, "User not found") 
        }
            .also { log.info("event=user_get id={} email={}", it.id, it.email) }
            .toResponse()

    override fun create(req: UserRequest): UserResponse {
        // Optional: prevent duplicate emails
        if (userRepository.existsByEmail(req.email)) {
            log.warn("event=user_create_conflict email={}", req.email)
            throw ResponseStatusException(HttpStatus.CONFLICT, "Email already exists")
        }
        val entity = UserEntity(
            fullName = req.fullName,
            email = req.email,
            organization = req.organization,
            role = req.role,
            department = req.department,
            storageQuota = req.storageQuota,
            notes = req.notes
        )
        val saved = userRepository.save(entity)
        log.info("event=user_create id={} email={}", saved.id, saved.email)
        return saved.toResponse()
    }

    override fun update(id: UUID, req: UserUpdateRequest): UserResponse {
        val entity = userRepository.findById(id).orElseThrow { ResponseStatusException(HttpStatus.NOT_FOUND, "User not found") }
        // Only allow updating non-IAM fields via API
        entity.apply {
            organization = req.organization
            storageQuota = req.storageQuota
            notes = req.notes
        }
        val saved = userRepository.save(entity)
        log.info("event=user_update_non_iam id={} org={} quota={} notesPresent={}", id, saved.organization, saved.storageQuota, !saved.notes.isNullOrBlank())
        return saved.toResponse()
    }

    override fun delete(id: UUID) {
        if (!userRepository.existsById(id)) {
            log.warn("event=user_delete_not_found id={}", id)
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "User not found")
        }
        userRepository.deleteById(id)
        log.info("event=user_delete id={}", id)
    }

    private fun UserEntity.toResponse() = UserResponse(
        id = this.id,
        fullName = this.fullName,
        email = this.email,
        organization = this.organization,
        role = this.role,
        department = this.department,
        storageQuota = this.storageQuota,
        notes = this.notes,
        createdAt = this.createdAt,
        updatedAt = this.updatedAt,
    )
}

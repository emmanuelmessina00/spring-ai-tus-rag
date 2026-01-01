package com.example.userdetailservice.user.dto

import com.example.userdetailservice.user.entities.Role
import java.time.Instant
import java.util.*
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

// Request payload for create
data class UserRequest(
    @field:NotBlank
    val fullName: String,
    @field:NotBlank @field:Email
    val email: String,
    @field:NotBlank
    val organization: String,
    val role: Role,
    val department: String? = null,
    val storageQuota: Long? = null,
    @field:Size(max = 2000)
    val notes: String? = null,
)

// Request payload for partial update (only non-IAM-managed fields)
data class UserUpdateRequest(
    @field:NotBlank
    val organization: String,
    val storageQuota: Long? = null,
    @field:Size(max = 2000)
    val notes: String? = null,
)

// Response DTO
data class UserResponse(
    val id: UUID,
    val fullName: String,
    val email: String,
    val organization: String,
    val role: Role,
    val department: String?,
    val storageQuota: Long?,
    val notes: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

// Simple page wrapper to keep API stable without leaking Spring types
data class PageResponse<T>(
    val content: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
)

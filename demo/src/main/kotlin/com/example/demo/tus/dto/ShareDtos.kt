package com.example.demo.tus.dto

import com.example.demo.tus.entities.FileShareEntity
import com.example.demo.tus.entities.Permission
import java.time.Instant
import java.util.*

// DTOs for file sharing endpoints

data class FileShareDto(
    val id: UUID,
    val fileId: UUID,
    val userId: UUID,
    val permission: Permission,
    val createdAt: Instant,
    val updatedAt: Instant,
)


fun FileShareEntity.toDto() = FileShareDto(
    id = this.id,
    fileId = this.file.id,
    userId = this.userId,
    permission = this.permission,
    createdAt = this.createdAt,
    updatedAt = this.updatedAt
)

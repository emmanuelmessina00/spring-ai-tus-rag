package com.example.demo.tus.services

import com.example.demo.tus.dto.FileShareDto
import com.example.demo.tus.entities.Permission
import java.util.*

interface FileSharingService {
    fun listShares(fileId: UUID): List<FileShareDto>
    fun addShare(fileId: UUID, userId: UUID, permission: Permission): FileShareDto
    fun deleteShare(fileId: UUID, shareId: UUID)
    fun listSharedWith(userId: UUID): List<FileShareDto>
}

package com.example.demo.tus.repositories

import com.example.demo.tus.entities.FileShareEntity
import org.springframework.data.jpa.repository.JpaRepository
import java.util.*

interface FileShareRepository: JpaRepository<FileShareEntity, UUID> {
    fun findByFile_Id(fileId: UUID): List<FileShareEntity>
    fun findByUserId(userId: UUID): List<FileShareEntity>
    fun existsByFile_IdAndUserId(fileId: UUID, userId: UUID): Boolean
    fun findByIdAndFile_Id(shareId: UUID, fileId: UUID): FileShareEntity?
}

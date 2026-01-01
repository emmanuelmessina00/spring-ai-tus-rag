package com.example.aiservice.repositories

import com.example.aiservice.entities.FileEnrichmentEntity
import org.springframework.data.jpa.repository.JpaRepository
import java.util.Optional

interface FileEnrichmentRepository: JpaRepository<FileEnrichmentEntity,Long> {
    fun findByFileId(fileId: String): Optional<FileEnrichmentEntity>
    fun findByFileVersionId(fileVersionId: String): Optional<FileEnrichmentEntity>
}
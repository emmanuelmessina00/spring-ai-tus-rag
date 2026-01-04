package com.example.demo.tus.dto

import com.example.demo.tus.entities.FileVisibility
import java.time.Instant

// File-centric DTOs

data class FileResponse(
    val id: java.util.UUID,
    val ownerUserId: java.util.UUID?,
    val visibility: FileVisibility,
    val department: String?,
    val currentVersion: FileVersionSummary?,
    val totalVersions: Int,
    val createdAt: Instant,
    val updatedAt: Instant
)

data class FileVersionSummary(
    val versionNumber: Int,
    val filename: String?,
    val contentType: String?,
    val size: Long,
    val checksum: String?,
    val uploadedAt: Instant,
    val summary: String? = null,
    val keywords: List<String>? = null,
    val sensitivity: String? = null,
    val aiProcessingStatus: String? = null
)

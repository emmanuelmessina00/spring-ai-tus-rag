package com.example.demo.tus.services

import com.example.demo.tus.dto.AiMetadataRequest
import com.example.demo.tus.dto.CreationRequest
import com.example.demo.tus.dto.CreationResult
import com.example.demo.tus.dto.FileResponse
import com.example.demo.tus.dto.FileVersionSummary
import java.io.InputStream
import java.util.UUID

interface FileService {
    fun getFileById(fileId: UUID): FileResponse
    fun getFileVersion(fileId: UUID, versionNumber: Int): FileVersionSummary
    fun deleteFile(fileId: UUID)
    fun initNewVersionUpload(fileId: UUID, request: CreationRequest): CreationResult
    fun downloadFileVersion(fileId: UUID, versionNumber: Int? = null): InputStream

    // Listing for frontend
    fun listOwnedByCurrent(userId: UUID? = null, page: Int? = null, size: Int? = null): List<FileResponse>
    fun listDepartmentVisible(departmentOverride: String? = null, page: Int? = null, size: Int? = null): List<FileResponse>
    fun listSharedToCurrent(userId: UUID? = null, page: Int? = null, size: Int? = null): List<FileResponse>
    fun downloadFileVersionContent(fileVersionId: UUID): InputStream
    fun saveAiMetadata(fileVersionId: UUID, metadata: AiMetadataRequest)
}

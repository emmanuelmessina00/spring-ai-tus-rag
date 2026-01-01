package com.example.demo.tus.services

import com.example.demo.tus.dto.CreationRequest
import com.example.demo.tus.dto.CreationResult
import com.example.demo.tus.dto.HeadResult
import com.example.demo.tus.dto.PatchRequest
import com.example.demo.tus.dto.PatchResult

interface TusUploadService {
    fun createUpload(req: CreationRequest): CreationResult
    fun createVersionUpload(fileId: java.util.UUID, req: CreationRequest): CreationResult
    fun terminateUpload(id: String, tusResumable: String?)
    fun headUpload(id: String, tusResumable: String?): HeadResult
    fun patchUpload(id: String, req: PatchRequest): PatchResult
}
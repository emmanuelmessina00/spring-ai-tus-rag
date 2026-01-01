package com.example.demo.tus.dto

import com.example.demo.tus.entities.UploadEntity

/**
 * DTOs exchanged between controller and service for TUS upload creation.
 */

 data class CreationRequest(
    val tusResumable: String?,
    val uploadLengthHeader: String?,
    val uploadDeferLengthHeader: String?,
    val uploadMetadataHeader: String?,
    val uploadConcatHeader: String?,
    val contentType: String?,
    val body: ByteArray
)

 data class CreationResult(val record: UploadEntity)

/**
 * DTO returned by service to controller for HEAD responses.
 */
 data class HeadResult(
    val offset: Long,
    val length: Long?,
    val uploadMetadataHeader: String?,
    val uploadConcatHeader: String?
)

/**
 * DTOs for PATCH operation
 */
 data class PatchRequest(
    val tusResumable: String?,
    val uploadOffsetHeader: String?,
    val uploadLengthHeader: String?,
    val uploadChecksumHeader: String?,
    val contentType: String?,
    val body: ByteArray
)

 data class PatchResult(
    val newOffset: Long,
    val expiresAtEpochMillis: Long,
    val completed: Boolean
)

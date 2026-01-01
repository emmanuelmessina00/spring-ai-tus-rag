package com.example.demo.tus.services

import com.example.demo.tus.TusConstants
import com.example.demo.tus.dto.CreationRequest
import com.example.demo.tus.dto.PatchRequest
import com.example.demo.tus.entities.UploadEntity
import com.example.demo.tus.exceptions.InvalidHeaderValueException
import com.example.demo.tus.exceptions.MissingHeaderException
import com.example.demo.tus.exceptions.RequestEntityTooLargeException
import com.example.demo.tus.exceptions.UnsupportedMediaTypeTusException
import com.example.demo.tus.exceptions.UnsupportedTusVersionException
import com.example.demo.tus.exceptions.UploadConflictException
import com.example.demo.tus.exceptions.UploadNotFoundException
import com.example.demo.tus.repositories.FileRepository
import com.example.demo.tus.repositories.UploadRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayInputStream
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.doNothing
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.mockito.kotlin.times
import java.util.*

class TusUploadServiceImplUnitTest {
 
    private val TEST_USER_ID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
 
    private fun setAuth(roles: List<String> = listOf("staff")) {
        val jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("sub", TEST_USER_ID.toString())
            .claim("realm_access", mapOf("roles" to roles))
            .build()
        val authorities = roles.map { org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_${it}") }
        val auth = org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt, authorities)
        org.springframework.security.core.context.SecurityContextHolder.getContext().authentication = auth
    }

    @org.junit.jupiter.api.AfterEach
    fun clearAuth() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext()
    }

    private val uploadRepo: UploadRepository = mock()
    private val storage: StorageService = mock()
    private val versioning: VersioningService = mock()
    private val fileRepo: FileRepository = mock()
    private val userClient: com.example.demo.user.client.UserDetailClient = mock()

    private fun service(bucket: String = "unit-bucket") : TusUploadServiceImpl {
        setAuth()
        return TusUploadServiceImpl(
            jpaRepo = uploadRepo,
            storage = storage,
            versioning = versioning,
            fileRepo = fileRepo,
            bucket = bucket,
            userClient = userClient
        )
    }

    private fun creationReq(
        tus: String? = TusConstants.TUS_RESUMABLE_VERSION,
        length: String? = "10",
        defer: String? = null,
        metadata: String? = "filename Zm9vLnR4dA==,contentType dGV4dC9wbGFpbg==",
        concat: String? = null,
        contentType: String? = null,
        body: ByteArray = ByteArray(0)
    ) = CreationRequest(
        tusResumable = tus,
        uploadLengthHeader = length,
        uploadDeferLengthHeader = defer,
        uploadMetadataHeader = metadata,
        uploadConcatHeader = concat,
        contentType = contentType,
        body = body
    )

    @Test
    fun `createUpload throws when Tus-Resumable missing`() {
        val svc = service()
        val ex = assertThrows<MissingHeaderException> {
            svc.createUpload(creationReq(tus = null))
        }
        assertEquals(TusConstants.HEADER_TUS_RESUMABLE, ex.header)
    }

    @Test
    fun `createUpload throws when Tus-Resumable unsupported`() {
        val svc = service()
        assertThrows<UnsupportedTusVersionException> {
            svc.createUpload(creationReq(tus = "0.0.0"))
        }
    }

    @Test
    fun `createUpload throws when both Upload-Length and Upload-Defer-Length present`() {
        val svc = service()
        assertThrows<com.example.demo.tus.exceptions.InvalidHeaderValueException> {
            svc.createUpload(creationReq(length = "10", defer = "1"))
        }
    }

    @Test
    fun `createUpload throws when Upload-Length missing and no defer`() {
        val svc = service()
        assertThrows<MissingHeaderException> {
            svc.createUpload(creationReq(length = null, defer = null))
        }
    }

    @Test
    fun `createUpload persists entity and ensures bucket`() {
        val svc = service("test-bucket")
        // Return the same entity passed to save
        whenever(uploadRepo.save(any())).thenAnswer { it.arguments[0] }

        val result = svc.createUpload(creationReq(length = "5"))

        assertNotNull(result.record)
        assertEquals("test-bucket", result.record.bucket)
        // ensureBucket must be called by createUploadEntity
        verify(storage).ensureBucket("test-bucket")
    }

    @Test
    fun `patchUpload rejects wrong content type before hitting repository`() {
        val svc = service()
        val id = UUID.randomUUID().toString()
        val req = PatchRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadOffsetHeader = "0",
            uploadLengthHeader = null,
            uploadChecksumHeader = null,
            contentType = "application/json", // wrong
            body = ByteArray(0)
        )
        assertThrows<UnsupportedMediaTypeTusException> {
            svc.patchUpload(id, req)
        }
    }

    // Helper to build a minimal UploadEntity when needed in future tests
    private fun uploadEntity(id: UUID = UUID.randomUUID()): UploadEntity = UploadEntity(
        id = id,
        filename = "foo.txt",
        contentType = "text/plain",
        length = 10,
        offset = 0,
        rawMetadataHeader = null,
        status = "PENDING",
        bucket = "unit-bucket",
        objectKey = null,
        chunkCount = 0,
        checksum = null,
        concatType = "NONE",
        uploadConcatHeader = null,
        expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
        createdAt = java.time.Instant.now(),
        completedAt = null,
        uploaderId = TEST_USER_ID,
        targetFileId = null,
        tempFilePath = null,
        bufferedSize = 0,
    )


    @Test
    fun `concat final flow composes parts and completes (copied)`() {
        val svc = service()
        // Prepare two completed partials
        fun partial(id: UUID, key: String, len: Long) = UploadEntity(
            id = id,
            filename = "part.bin",
            contentType = "application/octet-stream",
            length = len,
            offset = len,
            rawMetadataHeader = null,
            status = "PENDING",
            bucket = "unit-bucket",
            objectKey = key,
            chunkCount = 1,
            checksum = null,
            concatType = com.example.demo.tus.ConcatType.PARTIAL.name,
            uploadConcatHeader = "partial",
            mergeMode = "SERVER_SIDE",
            expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
            createdAt = java.time.Instant.now().minusSeconds(60),
            completedAt = null,
            uploaderId = null,
            targetFileId = null,
            tempFilePath = null,
            bufferedSize = 0,
        )
        val p1 = partial(UUID.randomUUID(), "parts/p1", 2).apply { uploaderId = TEST_USER_ID }
        val p2 = partial(UUID.randomUUID(), "parts/p2", 3).apply { uploaderId = TEST_USER_ID }
        whenever(uploadRepo.findById(p1.id)).thenReturn(java.util.Optional.of(p1))
        whenever(uploadRepo.findById(p2.id)).thenReturn(java.util.Optional.of(p2))
        whenever(uploadRepo.findById(org.mockito.kotlin.argThat<UUID> { candidate -> candidate == p1.id || candidate == p2.id }))
            .thenAnswer { inv ->
                val id = inv.getArgument<UUID>(0)
                java.util.Optional.of(if (id == p1.id) p1 else p2)
            }
        whenever(storage.getObject(org.mockito.kotlin.eq("unit-bucket"), org.mockito.kotlin.eq("parts/p1")))
            .thenReturn(java.io.ByteArrayInputStream("AA".toByteArray()))
        whenever(storage.getObject(org.mockito.kotlin.eq("unit-bucket"), org.mockito.kotlin.eq("parts/p2")))
            .thenReturn(java.io.ByteArrayInputStream("BBB".toByteArray()))
        whenever(storage.putObjectStream(org.mockito.kotlin.eq("unit-bucket"), org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any()))
            .thenAnswer { null }
        whenever(storage.getObject(org.mockito.kotlin.eq("unit-bucket"), org.mockito.kotlin.argThat<String> { s -> s.startsWith("uploads/") }))
            .thenReturn(java.io.ByteArrayInputStream("AABBB".toByteArray()))
        val md = mapOf(
            "filename" to java.util.Base64.getEncoder().encodeToString("final.bin".toByteArray()),
            "contentType" to java.util.Base64.getEncoder().encodeToString("application/octet-stream".toByteArray())
        )
        val partsSpec = "final; http://localhost/uploads/${p1.id} http://localhost/uploads/${p2.id}"
        val req = CreationRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadLengthHeader = null,
            uploadDeferLengthHeader = null,
            uploadMetadataHeader = md.entries.joinToString(",") { (k, v) -> "$k $v" },
            uploadConcatHeader = partsSpec,
            contentType = null,
            body = ByteArray(0)
        )
        whenever(uploadRepo.save(org.mockito.kotlin.any())).thenAnswer { it.arguments[0] }
        val res = svc.createUpload(req)
        val entity = res.record
        org.junit.jupiter.api.Assertions.assertEquals("COMPLETED", entity.status)
        org.junit.jupiter.api.Assertions.assertEquals(5, entity.length)
        org.junit.jupiter.api.Assertions.assertEquals(5, entity.offset)
        org.junit.jupiter.api.Assertions.assertNotNull(entity.objectKey)
        org.junit.jupiter.api.Assertions.assertTrue(entity.objectKey!!.contains("uploads/"))
        org.junit.jupiter.api.Assertions.assertNotNull(entity.checksum)
        org.mockito.kotlin.verify(versioning, org.mockito.kotlin.times(1)).materializeFromCompletedUpload(entity)
    }

    @Test
    fun `deferred length immediate completion on empty body (copied)`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = UploadEntity(
            id = id,
            filename = "x.txt",
            contentType = "text/plain",
            length = null,
            offset = 0,
            rawMetadataHeader = null,
            status = "PENDING",
            bucket = "unit-bucket",
            objectKey = null,
            chunkCount = 0,
            checksum = null,
            concatType = "NONE",
            uploadConcatHeader = null,
            mergeMode = "SERVER_SIDE",
            expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
            createdAt = java.time.Instant.now().minusSeconds(10),
            completedAt = null,
            uploaderId = TEST_USER_ID,
            targetFileId = null,
            tempFilePath = null,
            bufferedSize = 0,
        )
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        whenever(uploadRepo.save(org.mockito.kotlin.any())).thenAnswer { inv ->
            val e = inv.arguments[0] as UploadEntity
            if (e.length == null) e.length = 0
            e.objectKey = "uploads/${java.time.LocalDate.now().year}/${String.format("%02d", java.time.LocalDate.now().monthValue)}/${e.id}/x.txt"
            e.status = "COMPLETED"
            e.completedAt = java.time.Instant.now()
            e
        }
        whenever(storage.getObject(org.mockito.kotlin.eq("unit-bucket"), org.mockito.kotlin.argThat<String> { s -> s.startsWith("uploads/") }))
            .thenReturn(java.io.ByteArrayInputStream(ByteArray(0)))
        val res = svc.patchUpload(id.toString(), PatchRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadOffsetHeader = "0",
            uploadLengthHeader = "0",
            uploadChecksumHeader = null,
            contentType = "application/offset+octet-stream",
            body = ByteArray(0)
        ))
        org.junit.jupiter.api.Assertions.assertTrue(res.completed)
        org.junit.jupiter.api.Assertions.assertEquals(0, res.newOffset)
        org.mockito.kotlin.verify(storage, org.mockito.kotlin.never()).putObject(org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any())
        org.mockito.kotlin.verify(storage, org.mockito.kotlin.never()).putObjectStream(org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any())
    }

    @Test
    fun `createVersionUpload sets targetFileId (copied)`() {
        val svc = service()
        val fileId = UUID.randomUUID()
        whenever(fileRepo.findById(fileId)).thenReturn(java.util.Optional.of(com.example.demo.tus.entities.FileEntity(id = fileId, ownerUserId = TEST_USER_ID)))
        whenever(uploadRepo.save(org.mockito.kotlin.any())).thenAnswer { it.arguments[0] }
        val result = svc.createVersionUpload(fileId, CreationRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadLengthHeader = "3",
            uploadDeferLengthHeader = null,
            uploadMetadataHeader = "filename YjMudHh0,contentType dGV4dC9wbGFpbg==",
            uploadConcatHeader = null,
            contentType = null,
            body = ByteArray(0)
        ))
        org.junit.jupiter.api.Assertions.assertEquals(fileId, result.record.targetFileId)
        org.junit.jupiter.api.Assertions.assertEquals("PENDING", result.record.status)
    }

    @Test
    fun `createVersionUpload throws when file missing (copied)`() {
        val svc = service()
        val fileId = UUID.randomUUID()
        // findById returns empty to trigger UploadNotFoundException inside service
        whenever(fileRepo.findById(fileId)).thenReturn(java.util.Optional.empty())
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.UploadNotFoundException> {
            svc.createVersionUpload(fileId, CreationRequest(
                tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
                uploadLengthHeader = "1",
                uploadDeferLengthHeader = null,
                uploadMetadataHeader = null,
                uploadConcatHeader = null,
                contentType = null,
                body = ByteArray(0)
            ))
        }
    }

    @Test
    fun `createUpload body exceeding length triggers conflict`() {
        val svc = service()
        whenever(uploadRepo.save(org.mockito.kotlin.any())).thenAnswer { it.arguments[0] }
        val ex = org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.UploadConflictException> {
            svc.createUpload(creationReq(length = "1", defer = null, contentType = "application/offset+octet-stream", body = byteArrayOf(1,2)))
        }
        org.junit.jupiter.api.Assertions.assertTrue(ex.message!!.contains("exceed"))
    }

    @Test
    fun `invalid Upload-Defer-Length value is rejected`() {
        val svc = service()
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.InvalidHeaderValueException> {
            svc.createUpload(creationReq(length = null, defer = "2"))
        }
    }

    @Test
    fun `patch on COMPLETED upload with non-empty body is conflict`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = UploadEntity(
            id = id,
            filename = "f.txt",
            contentType = "text/plain",
            length = 1,
            offset = 1,
            rawMetadataHeader = null,
            status = "COMPLETED",
            bucket = "unit-bucket",
            objectKey = "uploads/${java.time.LocalDate.now().year}/${String.format("%02d", java.time.LocalDate.now().monthValue)}/$id/f.txt",
            chunkCount = 0,
            checksum = null,
            concatType = "NONE",
            uploadConcatHeader = null,
            mergeMode = "SERVER_SIDE",
            expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
            createdAt = java.time.Instant.now().minusSeconds(10),
            completedAt = java.time.Instant.now(),
            uploaderId = TEST_USER_ID,
            targetFileId = null,
            tempFilePath = null,
            bufferedSize = 0,
        )
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.UploadConflictException> {
            svc.patchUpload(id.toString(), PatchRequest(
                tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
                uploadOffsetHeader = "1",
                uploadLengthHeader = null,
                uploadChecksumHeader = null,
                contentType = "application/offset+octet-stream",
                body = byteArrayOf(1)
            ))
        }
    }

    @Test
    fun `patch with mismatched Upload-Length when length already set is conflict`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = UploadEntity(
            id = id,
            filename = "f.txt",
            contentType = "text/plain",
            length = 5,
            offset = 0,
            rawMetadataHeader = null,
            status = "PENDING",
            bucket = "unit-bucket",
            objectKey = null,
            chunkCount = 0,
            checksum = null,
            concatType = "NONE",
            uploadConcatHeader = null,
            mergeMode = "SERVER_SIDE",
            expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
            createdAt = java.time.Instant.now(),
            completedAt = null,
            uploaderId = TEST_USER_ID,
            targetFileId = null,
            tempFilePath = null,
            bufferedSize = 0,
        )
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.UploadConflictException> {
            svc.patchUpload(id.toString(), PatchRequest(
                tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
                uploadOffsetHeader = "0",
                uploadLengthHeader = "10",
                uploadChecksumHeader = null,
                contentType = "application/offset+octet-stream",
                body = ByteArray(0)
            ))
        }
    }

    @Test
    fun `headUpload on expired upload triggers cleanup and 404`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = UploadEntity(
            id = id,
            filename = "f.txt",
            contentType = "text/plain",
            length = 10,
            offset = 5,
            rawMetadataHeader = null,
            status = "PENDING",
            bucket = "unit-bucket",
            objectKey = "final/key",
            chunkCount = 2,
            checksum = null,
            concatType = "NONE",
            uploadConcatHeader = null,
            mergeMode = "SERVER_SIDE",
            expiresAtEpochMillis = System.currentTimeMillis() - 1000, // expired
            createdAt = java.time.Instant.now().minusSeconds(3600),
            completedAt = null,
            uploaderId = TEST_USER_ID,
            targetFileId = null,
            tempFilePath = null,
            bufferedSize = 0,
        )
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        // Expect UploadNotFoundException due to expiration cleanup
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.UploadNotFoundException> {
            svc.headUpload(id.toString(), TusConstants.TUS_RESUMABLE_VERSION)
        }
        // Verify cleanup of parts and final object
        org.mockito.kotlin.verify(storage).deleteObject("unit-bucket", "uploads/$id/parts/0")
        org.mockito.kotlin.verify(storage).deleteObject("unit-bucket", "uploads/$id/parts/1")
        org.mockito.kotlin.verify(storage).deleteObject("unit-bucket", "final/key")
        org.mockito.kotlin.verify(uploadRepo).deleteById(id)
    }
}


class TusUploadServiceImplMoreUnitTest {

    // Ensure default uploader for helper-created entities in this class
    // so ACL checks pass with the current authenticated user.
    // Override the helper to set uploaderId by default.
    private fun defaultUploaderEntity(id: UUID = UUID.randomUUID()): UploadEntity = UploadEntity(
        id = id,
        filename = "foo.txt",
        contentType = "text/plain",
        length = 10,
        offset = 0,
        rawMetadataHeader = null,
        status = "PENDING",
        bucket = "unit-bucket",
        objectKey = null,
        chunkCount = 0,
        checksum = null,
        concatType = "NONE",
        uploadConcatHeader = null,
        expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
        createdAt = java.time.Instant.now(),
        completedAt = null,
        uploaderId = TEST_USER_ID,
        targetFileId = null,
        tempFilePath = null,
        bufferedSize = 0,
    )

    private val TEST_USER_ID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    private fun setAuth(roles: List<String> = listOf("staff")) {
        val jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("sub", TEST_USER_ID.toString())
            .claim("realm_access", mapOf("roles" to roles))
            .build()
        val authorities = roles.map { org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_${it}") }
        val auth = org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt, authorities)
        org.springframework.security.core.context.SecurityContextHolder.getContext().authentication = auth
    }

    @org.junit.jupiter.api.AfterEach
    fun clearAuth() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext()
    }

    private val uploadRepo: UploadRepository = mock()
    private val storage: StorageService = mock()
    private val versioning: VersioningService = mock()
    private val fileRepo: FileRepository = mock()
    private val userClient: com.example.demo.user.client.UserDetailClient = mock()

    private fun service(bucket: String = "unit-bucket"): TusUploadServiceImpl {
        setAuth()
        return TusUploadServiceImpl(
            jpaRepo = uploadRepo,
            storage = storage,
            versioning = versioning,
            fileRepo = fileRepo,
            bucket = bucket,
            userClient = userClient
        )
    }

    private fun creationReq(
        tus: String? = TusConstants.TUS_RESUMABLE_VERSION,
        length: String? = "10",
        defer: String? = null,
        metadata: String? = "filename Zm9vLnR4dA==,contentType dGV4dC9wbGFpbg==",
        concat: String? = null,
        contentType: String? = null,
        body: ByteArray = ByteArray(0)
    ) = CreationRequest(
        tusResumable = tus,
        uploadLengthHeader = length,
        uploadDeferLengthHeader = defer,
        uploadMetadataHeader = metadata,
        uploadConcatHeader = concat,
        contentType = contentType,
        body = body
    )

    private fun uploadEntity(id: UUID = UUID.randomUUID()): UploadEntity = UploadEntity(
        id = id,
        filename = "foo.txt",
        contentType = "text/plain",
        length = 10,
        offset = 0,
        rawMetadataHeader = null,
        status = "PENDING",
        bucket = "unit-bucket",
        objectKey = null,
        chunkCount = 0,
        checksum = null,
        concatType = "NONE",
        uploadConcatHeader = null,
        expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
        createdAt = java.time.Instant.now(),
        completedAt = null,
        uploaderId = TEST_USER_ID,
        targetFileId = null,
        tempFilePath = null,
        bufferedSize = 0,
    )

    @Test
    fun `createUpload partial with initial body appends and advances offset`() {
        val svc = service()
        var saved: UploadEntity? = null
        whenever(uploadRepo.save(any())).thenAnswer { inv ->
            (inv.arguments[0] as UploadEntity).also { saved = it }
        }
        // When appendAtOffsetInternal reads the entity back by id, return the same one we just saved
        whenever(uploadRepo.findById(any())).thenAnswer { java.util.Optional.of(saved!!) }
        val req = creationReq(
            length = "4",
            defer = null,
            concat = "partial",
            contentType = "application/offset+octet-stream",
            body = byteArrayOf(1,2)
        )
        val res = svc.createUpload(req)
        assertNotNull(res.record)
        verify(storage).ensureBucket("unit-bucket")
    }

    @Test
    fun `createUpload final without parts list is invalid`() {
        val svc = service()
        assertThrows<com.example.demo.tus.exceptions.InvalidHeaderValueException> {
            svc.createUpload(creationReq(length = null, defer = null, concat = "final;", contentType = null))
        }
    }

    @Test
    fun `patch completed upload with empty body returns completed result`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = UploadEntity(
            id = id,
            filename = "done.txt",
            contentType = "text/plain",
            length = 2,
            offset = 2,
            rawMetadataHeader = null,
            status = "COMPLETED",
            bucket = "unit-bucket",
            objectKey = "uploads/${java.time.LocalDate.now().year}/${String.format("%02d", java.time.LocalDate.now().monthValue)}/$id/done.txt",
            chunkCount = 1,
            checksum = null,
            concatType = "NONE",
            uploadConcatHeader = null,
            mergeMode = "SERVER_SIDE",
            expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
            createdAt = java.time.Instant.now().minusSeconds(10),
            completedAt = java.time.Instant.now(),
            uploaderId = TEST_USER_ID,
            targetFileId = null,
            tempFilePath = null,
            bufferedSize = 0,
        )
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))

        val res = svc.patchUpload(id.toString(), PatchRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadOffsetHeader = "2",
            uploadLengthHeader = null,
            uploadChecksumHeader = null,
            contentType = "application/offset+octet-stream",
            body = ByteArray(0)
        ))
        assertEquals(2, res.newOffset)
        assert(res.completed)
    }

    @Test
    fun `patch missing Upload-Offset header yields 400`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = uploadEntity(id)
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        assertThrows<com.example.demo.tus.exceptions.MissingHeaderException> {
            svc.patchUpload(id.toString(), PatchRequest(
                tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
                uploadOffsetHeader = null, // missing
                uploadLengthHeader = null,
                uploadChecksumHeader = null,
                contentType = "application/offset+octet-stream",
                body = ByteArray(0)
            ))
        }
    }

    @Test
    fun `patch with unsupported checksum algorithm is rejected`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = uploadEntity(id)
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        assertThrows<com.example.demo.tus.exceptions.UnsupportedChecksumAlgorithmException> {
            svc.patchUpload(id.toString(), PatchRequest(
                tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
                uploadOffsetHeader = "0",
                uploadLengthHeader = null,
                uploadChecksumHeader = "md5 AAAA",
                contentType = "application/offset+octet-stream",
                body = byteArrayOf(1,2,3)
            ))
        }
    }

    @Test
    fun `patch with checksum mismatch throws ChecksumMismatchException`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = uploadEntity(id)
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        assertThrows<com.example.demo.tus.exceptions.ChecksumMismatchException> {
            svc.patchUpload(id.toString(), PatchRequest(
                tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
                uploadOffsetHeader = "0",
                uploadLengthHeader = null,
                uploadChecksumHeader = "sha1 AAAA",
                contentType = "application/offset+octet-stream",
                body = "HELLO".toByteArray()
            ))
        }
    }

    @Test
    fun `patch large chunk uses direct part upload path`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = uploadEntity(id).apply { length = null } // allow large chunk without exceeding length
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        whenever(uploadRepo.save(any())).thenAnswer { it.arguments[0] }
        val fiveMb = 5 * 1024 * 1024
        val data = ByteArray(fiveMb) { 1 }
        val res = svc.patchUpload(id.toString(), PatchRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadOffsetHeader = "0",
            uploadLengthHeader = null,
            uploadChecksumHeader = null,
            contentType = "application/offset+octet-stream",
            body = data
        ))
        assertEquals(fiveMb.toLong(), res.newOffset)
        verify(storage, times(1)).putObject(any(), any(), any())
    }

    @Test
    fun `deferred length set but not completed continues with append`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = uploadEntity(id).apply { length = null; offset = 2; bufferedSize = 0 }
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        whenever(uploadRepo.save(any())).thenAnswer { it.arguments[0] }
        val res = svc.patchUpload(id.toString(), PatchRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadOffsetHeader = "2",
            uploadLengthHeader = "10",
            uploadChecksumHeader = null,
            contentType = "application/offset+octet-stream",
            body = byteArrayOf(9,9,9)
        ))
        assertEquals(5, res.newOffset)
        assert(!res.completed)
    }

    @Test
    fun `createUpload with leading comma in metadata is 400 (extra)`() {
        val svc = service()
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.InvalidHeaderValueException> {
            svc.createUpload(creationReq(metadata = ",filename Zm9vLnR4dA=="))
        }
    }

    @Test
    fun `createUpload with non-integer Upload-Length is 400 (extra)`() {
        val svc = service()
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.InvalidHeaderValueException> {
            svc.createUpload(creationReq(length = "abc", defer = null))
        }
    }

    @Test
    fun `terminateUpload with invalid UUID yields 404 (extra)`() {
        val svc = service()
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.UploadNotFoundException> {
            svc.terminateUpload("not-a-uuid", TusConstants.TUS_RESUMABLE_VERSION)
        }
    }

    @Test
    fun `terminateUpload on completed upload is conflict (extra)`() {
        val svc = service()
        val id = java.util.UUID.randomUUID()
        val entity = uploadEntity(id = id).apply {
            length = 1; offset = 1; status = "COMPLETED";
            objectKey = "uploads/${java.time.LocalDate.now().year}/${String.format("%02d", java.time.LocalDate.now().monthValue)}/$id/f.txt"
        }
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.UploadConflictException> {
            svc.terminateUpload(id.toString(), TusConstants.TUS_RESUMABLE_VERSION)
        }
    }

    @Test
    fun `terminateUpload on pending deletes parts and final (extra)`() {
        val svc = service()
        val id = java.util.UUID.randomUUID()
        val entity = uploadEntity(id = id).apply {
            length = 10; offset = 5; status = "PENDING"; chunkCount = 2; objectKey = "final/key"
        }
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        org.mockito.kotlin.doNothing().whenever(uploadRepo).deleteById(id)

        svc.terminateUpload(id.toString(), TusConstants.TUS_RESUMABLE_VERSION)

        org.mockito.kotlin.verify(storage).deleteObject("unit-bucket", "uploads/$id/parts/0")
        org.mockito.kotlin.verify(storage).deleteObject("unit-bucket", "uploads/$id/parts/1")
        org.mockito.kotlin.verify(storage).deleteObject("unit-bucket", "final/key")
        org.mockito.kotlin.verify(uploadRepo).deleteById(id)
    }

    @Test
    fun `headUpload invalid UUID yields 404 (extra)`() {
        val svc = service()
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.UploadNotFoundException> {
            svc.headUpload("bad-uuid", TusConstants.TUS_RESUMABLE_VERSION)
        }
    }

    @Test
    fun `headUpload not found yields 404 (extra)`() {
        val svc = service()
        val id = java.util.UUID.randomUUID()
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.empty())
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.UploadNotFoundException> {
            svc.headUpload(id.toString(), TusConstants.TUS_RESUMABLE_VERSION)
        }
    }

    @Test
    fun `patch two small chunks flush buffer at 5MiB boundary (extra)`() {
        val svc = service()
        val id = java.util.UUID.randomUUID()
        val entity = uploadEntity(id = id).apply { length = 6L * 1024 * 1024; offset = 0; status = "PENDING" }
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        whenever(uploadRepo.save(org.mockito.kotlin.any())).thenAnswer { it.arguments[0] }
        org.mockito.kotlin.doNothing().whenever(storage).putObject(org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any())

        val threeMb = 3 * 1024 * 1024
        var res = svc.patchUpload(id.toString(), com.example.demo.tus.dto.PatchRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadOffsetHeader = "0",
            uploadLengthHeader = null,
            uploadChecksumHeader = null,
            contentType = "application/offset+octet-stream",
            body = ByteArray(threeMb) { 1 }
        ))
        org.junit.jupiter.api.Assertions.assertEquals(threeMb.toLong(), res.newOffset)
        org.mockito.kotlin.verify(storage, org.mockito.kotlin.never()).putObject(org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any())

        val twoMb = 2 * 1024 * 1024
        res = svc.patchUpload(id.toString(), com.example.demo.tus.dto.PatchRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadOffsetHeader = threeMb.toString(),
            uploadLengthHeader = null,
            uploadChecksumHeader = null,
            contentType = "application/offset+octet-stream",
            body = ByteArray(twoMb) { 2 }
        ))
        org.junit.jupiter.api.Assertions.assertEquals((threeMb + twoMb).toLong(), res.newOffset)
        org.mockito.kotlin.verify(storage, org.mockito.kotlin.times(1)).putObject(org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any())
    }

    @Test
    fun `deferred-length completion compose error maps to 503 (extra)`() {
        val svc = service()
        val id = java.util.UUID.randomUUID()
        val entity = uploadEntity(id = id).apply { length = null; offset = 5; status = "PENDING"; chunkCount = 1 }
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        whenever(uploadRepo.save(org.mockito.kotlin.any())).thenAnswer { it.arguments[0] }
        org.mockito.kotlin.doThrow(RuntimeException("compose failed")).whenever(storage).composeObjects(org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any())

        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.StorageUnavailableException> {
            svc.patchUpload(id.toString(), com.example.demo.tus.dto.PatchRequest(
                tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
                uploadOffsetHeader = entity.offset.toString(),
                uploadLengthHeader = entity.offset.toString(),
                uploadChecksumHeader = null,
                contentType = "application/offset+octet-stream",
                body = ByteArray(0)
            ))
        }
    }

    @Test
    fun `final concatenation putObjectStream error maps to 503 (extra)`() {
        val svc = service()
        // Ensure save(...) returns a non-null entity for the pre-created final UploadEntity
        whenever(uploadRepo.save(org.mockito.kotlin.any())).thenAnswer { it.arguments[0] }
        fun partial(id: java.util.UUID, key: String, len: Long) = UploadEntity(
            id = id,
            filename = "part.bin",
            contentType = "application/octet-stream",
            length = len,
            offset = len,
            rawMetadataHeader = null,
            status = "PENDING",
            bucket = "unit-bucket",
            objectKey = key,
            chunkCount = 1,
            checksum = null,
            concatType = com.example.demo.tus.ConcatType.PARTIAL.name,
            uploadConcatHeader = "partial",
            mergeMode = "SERVER_SIDE",
            expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
            createdAt = java.time.Instant.now().minusSeconds(60),
            completedAt = null,
            uploaderId = null,
            targetFileId = null,
            tempFilePath = null,
            bufferedSize = 0,
        )
        val p1 = partial(java.util.UUID.randomUUID(), "parts/p1", 2).apply { uploaderId = TEST_USER_ID }
        val p2 = partial(java.util.UUID.randomUUID(), "parts/p2", 3).apply { uploaderId = TEST_USER_ID }
        whenever(uploadRepo.findById(p1.id)).thenReturn(java.util.Optional.of(p1))
        whenever(uploadRepo.findById(p2.id)).thenReturn(java.util.Optional.of(p2))
        whenever(uploadRepo.findById(org.mockito.kotlin.argThat<java.util.UUID> { pid -> pid == p1.id || pid == p2.id }))
            .thenAnswer { inv ->
                val pid = inv.getArgument<java.util.UUID>(0)
                java.util.Optional.of(if (pid == p1.id) p1 else p2)
            }
        whenever(storage.getObject(org.mockito.kotlin.eq("unit-bucket"), org.mockito.kotlin.eq("parts/p1"))).thenReturn(java.io.ByteArrayInputStream("AA".toByteArray()))
        whenever(storage.getObject(org.mockito.kotlin.eq("unit-bucket"), org.mockito.kotlin.eq("parts/p2"))).thenReturn(java.io.ByteArrayInputStream("BBB".toByteArray()))
        org.mockito.kotlin.doThrow(RuntimeException("minio down")).whenever(storage).putObjectStream(org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any(), org.mockito.kotlin.any())

        val partsSpec = "final; http://localhost/uploads/${p1.id} http://localhost/uploads/${p2.id}"
        val req = CreationRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadLengthHeader = null,
            uploadDeferLengthHeader = null,
            uploadMetadataHeader = "filename ${java.util.Base64.getEncoder().encodeToString("final.bin".toByteArray())},contentType ${java.util.Base64.getEncoder().encodeToString("application/octet-stream".toByteArray())}",
            uploadConcatHeader = partsSpec,
            contentType = null,
            body = ByteArray(0)
        )

        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.StorageUnavailableException> {
            svc.createUpload(req)
        }
    }

    @Test
    fun `headUpload returns state for existing upload (extra)`() {
        val svc = service()
        val id = java.util.UUID.randomUUID()
        val entity = uploadEntity(id = id).apply { length = null; offset = 7; status = "PENDING"; rawMetadataHeader = "filename Zm9vLnR4dA==" }
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        val res = svc.headUpload(id.toString(), TusConstants.TUS_RESUMABLE_VERSION)
        org.junit.jupiter.api.Assertions.assertEquals(7, res.offset)
        org.junit.jupiter.api.Assertions.assertEquals(null, res.length)
        org.junit.jupiter.api.Assertions.assertNotNull(res.uploadMetadataHeader)
    }
}


class TusUploadServiceImplEvenMoreUnitTest {

    private val TEST_USER_ID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    private fun setAuth(roles: List<String> = listOf("staff")) {
        val jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("sub", TEST_USER_ID.toString())
            .claim("realm_access", mapOf("roles" to roles))
            .build()
        val authorities = roles.map { org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_${it}") }
        val auth = org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt, authorities)
        org.springframework.security.core.context.SecurityContextHolder.getContext().authentication = auth
    }

    @org.junit.jupiter.api.AfterEach
    fun clearAuth() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext()
    }

    private val uploadRepo: UploadRepository = mock()
    private val storage: StorageService = mock()
    private val versioning: VersioningService = mock()
    private val fileRepo: FileRepository = mock()
    private val userClient: com.example.demo.user.client.UserDetailClient = mock()

    private fun service(bucket: String = "unit-bucket"): TusUploadServiceImpl {
        setAuth()
        return TusUploadServiceImpl(
            jpaRepo = uploadRepo,
            storage = storage,
            versioning = versioning,
            fileRepo = fileRepo,
            bucket = bucket,
            userClient = userClient
        )
    }

    private fun creationReq(
        tus: String? = TusConstants.TUS_RESUMABLE_VERSION,
        length: String? = "10",
        defer: String? = null,
        metadata: String? = "filename Zm9vLnR4dA==,contentType dGV4dC9wbGFpbg==",
        concat: String? = null,
        contentType: String? = null,
        body: ByteArray = ByteArray(0)
    ) = CreationRequest(
        tusResumable = tus,
        uploadLengthHeader = length,
        uploadDeferLengthHeader = defer,
        uploadMetadataHeader = metadata,
        uploadConcatHeader = concat,
        contentType = contentType,
        body = body
    )

    private fun uploadEntity(
        id: UUID = UUID.randomUUID(),
        length: Long? = 10,
        offset: Long = 0,
        status: String = "PENDING"
    ): UploadEntity = UploadEntity(
        id = id,
        filename = "foo.txt",
        contentType = "text/plain",
        length = length,
        offset = offset,
        rawMetadataHeader = null,
        status = status,
        bucket = "unit-bucket",
        objectKey = null,
        chunkCount = 0,
        checksum = null,
        concatType = "NONE",
        uploadConcatHeader = null,
        mergeMode = "SERVER_SIDE",
        expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
        createdAt = java.time.Instant.now(),
        completedAt = null,
        uploaderId = TEST_USER_ID,
        targetFileId = null,
        tempFilePath = null,
        bufferedSize = 0,
    )

    @Test
    fun `createUpload with leading comma in metadata is 400`() {
        val svc = service()
        assertThrows<InvalidHeaderValueException> {
            svc.createUpload(creationReq(metadata = ",filename Zm9vLnR4dA=="))
        }
    }

    @Test
    fun `createUpload with non-integer Upload-Length is 400`() {
        val svc = service()
        assertThrows<InvalidHeaderValueException> {
            svc.createUpload(creationReq(length = "abc", defer = null))
        }
    }

    @Test
    fun `terminateUpload with invalid UUID yields 404`() {
        val svc = service()
        assertThrows<UploadNotFoundException> {
            svc.terminateUpload("not-a-uuid", TusConstants.TUS_RESUMABLE_VERSION)
        }
    }

    @Test
    fun `terminateUpload on completed upload is conflict`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = uploadEntity(id = id, length = 1, offset = 1, status = "COMPLETED").apply {
            objectKey = "uploads/${java.time.LocalDate.now().year}/${String.format("%02d", java.time.LocalDate.now().monthValue)}/$id/f.txt"
        }
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        assertThrows<UploadConflictException> {
            svc.terminateUpload(id.toString(), TusConstants.TUS_RESUMABLE_VERSION)
        }
    }

    @Test
    fun `terminateUpload on pending deletes parts and final`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = uploadEntity(id = id, length = 10, offset = 5, status = "PENDING").apply {
            chunkCount = 2
            objectKey = "final/key"
        }
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        doNothing().whenever(uploadRepo).deleteById(id)

        svc.terminateUpload(id.toString(), TusConstants.TUS_RESUMABLE_VERSION)

        verify(storage).deleteObject("unit-bucket", "uploads/$id/parts/0")
        verify(storage).deleteObject("unit-bucket", "uploads/$id/parts/1")
        verify(storage).deleteObject("unit-bucket", "final/key")
        verify(uploadRepo).deleteById(id)
    }

    @Test
    fun `headUpload invalid UUID yields 404`() {
        val svc = service()
        assertThrows<UploadNotFoundException> {
            svc.headUpload("bad-uuid", TusConstants.TUS_RESUMABLE_VERSION)
        }
    }

    @Test
    fun `headUpload not found yields 404`() {
        val svc = service()
        val id = UUID.randomUUID()
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.empty())
        assertThrows<UploadNotFoundException> {
            svc.headUpload(id.toString(), TusConstants.TUS_RESUMABLE_VERSION)
        }
    }

    @Test
    fun `patch two small chunks flush buffer at 5MiB boundary`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = uploadEntity(id = id, length = 6L * 1024 * 1024, offset = 0, status = "PENDING")
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        whenever(uploadRepo.save(any())).thenAnswer { it.arguments[0] }
        doNothing().whenever(storage).putObject(any(), any(), any())

        // First patch: 3MiB -> buffered only, no putObject yet
        val threeMb = 3 * 1024 * 1024
        var res = svc.patchUpload(id.toString(), PatchRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadOffsetHeader = "0",
            uploadLengthHeader = null,
            uploadChecksumHeader = null,
            contentType = "application/offset+octet-stream",
            body = ByteArray(threeMb) { 1 }
        ))
        assertEquals(threeMb.toLong(), res.newOffset)
        verify(storage, never()).putObject(any(), any(), any())

        // Second patch: +2MiB -> flush to MinIO once
        val twoMb = 2 * 1024 * 1024
        res = svc.patchUpload(id.toString(), PatchRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadOffsetHeader = threeMb.toString(),
            uploadLengthHeader = null,
            uploadChecksumHeader = null,
            contentType = "application/offset+octet-stream",
            body = ByteArray(twoMb) { 2 }
        ))
        assertEquals((threeMb + twoMb).toLong(), res.newOffset)
        verify(storage, times(1)).putObject(any(), any(), any())
    }

    @Test
    fun `deferred-length completion compose error maps to 503`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = uploadEntity(id = id, length = null, offset = 5, status = "PENDING").apply {
            // Simulate existing one part to force compose path
            chunkCount = 1
        }
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        whenever(uploadRepo.save(any())).thenAnswer { it.arguments[0] }
        // Force compose to fail -> StorageUnavailableException will be thrown
        doThrow(RuntimeException("compose failed")).whenever(storage).composeObjects(any(), any(), any())

        assertThrows<com.example.demo.tus.exceptions.StorageUnavailableException> {
            svc.patchUpload(id.toString(), PatchRequest(
                tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
                uploadOffsetHeader = entity.offset.toString(),
                uploadLengthHeader = entity.offset.toString(), // setting Upload-Length equal to offset triggers completion
                uploadChecksumHeader = null,
                contentType = "application/offset+octet-stream",
                body = ByteArray(0)
            ))
        }
    }

    @Test
    fun `final concatenation putObjectStream error maps to 503`() {
        val svc = service()
        // Ensure save(...) returns a non-null entity for the pre-created final UploadEntity
        whenever(uploadRepo.save(any())).thenAnswer { it.arguments[0] }
        // Prepare two completed partials
        fun partial(id: UUID, key: String, len: Long) = UploadEntity(
            id = id,
            filename = "part.bin",
            contentType = "application/octet-stream",
            length = len,
            offset = len,
            rawMetadataHeader = null,
            status = "PENDING",
            bucket = "unit-bucket",
            objectKey = key,
            chunkCount = 1,
            checksum = null,
            concatType = com.example.demo.tus.ConcatType.PARTIAL.name,
            uploadConcatHeader = "partial",
            mergeMode = "SERVER_SIDE",
            expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
            createdAt = java.time.Instant.now().minusSeconds(60),
            completedAt = null,
            uploaderId = null,
            targetFileId = null,
            tempFilePath = null,
            bufferedSize = 0,
        )
        val p1 = partial(UUID.randomUUID(), "parts/p1", 2).apply { uploaderId = TEST_USER_ID }
        val p2 = partial(UUID.randomUUID(), "parts/p2", 3).apply { uploaderId = TEST_USER_ID }
        whenever(uploadRepo.findById(p1.id)).thenReturn(java.util.Optional.of(p1))
        whenever(uploadRepo.findById(p2.id)).thenReturn(java.util.Optional.of(p2))
        whenever(uploadRepo.findById(argThat { this == p1.id || this == p2.id }))
            .thenAnswer { inv ->
                val pid = inv.getArgument<UUID>(0)
                java.util.Optional.of(if (pid == p1.id) p1 else p2)
            }
        whenever(storage.getObject(eq("unit-bucket"), eq("parts/p1"))).thenReturn(ByteArrayInputStream("AA".toByteArray()))
        whenever(storage.getObject(eq("unit-bucket"), eq("parts/p2"))).thenReturn(ByteArrayInputStream("BBB".toByteArray()))
        // Fail putObjectStream for final composed upload
        doThrow(RuntimeException("minio down")).whenever(storage).putObjectStream(any(), any(), any(), any())

        val partsSpec = "final; http://localhost/uploads/${p1.id} http://localhost/uploads/${p2.id}"
        val req = CreationRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadLengthHeader = null,
            uploadDeferLengthHeader = null,
            uploadMetadataHeader = "filename ${java.util.Base64.getEncoder().encodeToString("final.bin".toByteArray())},contentType ${java.util.Base64.getEncoder().encodeToString("application/octet-stream".toByteArray())}",
            uploadConcatHeader = partsSpec,
            contentType = null,
            body = ByteArray(0)
        )

        assertThrows<com.example.demo.tus.exceptions.StorageUnavailableException> {
            svc.createUpload(req)
        }
    }

    @Test
    fun `headUpload returns state for existing upload`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = uploadEntity(id = id, length = null, offset = 7, status = "PENDING").apply {
            rawMetadataHeader = "filename Zm9vLnR4dA=="
        }
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        val res = svc.headUpload(id.toString(), TusConstants.TUS_RESUMABLE_VERSION)
        assertEquals(7, res.offset)
        // length is null (deferred)
        assertEquals(null, res.length)
        assertNotNull(res.uploadMetadataHeader)
    }
}



class TusUploadServiceImplEvenMoreUnitTest2 {

    private val TEST_USER_ID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    private fun setAuth(roles: List<String> = listOf("staff")) {
        val jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("sub", TEST_USER_ID.toString())
            .claim("realm_access", mapOf("roles" to roles))
            .build()
        val authorities = roles.map { org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_${it}") }
        val auth = org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt, authorities)
        org.springframework.security.core.context.SecurityContextHolder.getContext().authentication = auth
    }

    @org.junit.jupiter.api.AfterEach
    fun clearAuth() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext()
    }

    private val uploadRepo: UploadRepository = mock()
    private val storage: StorageService = mock()
    private val versioning: VersioningService = mock()
    private val fileRepo: FileRepository = mock()
    private val userClient: com.example.demo.user.client.UserDetailClient = mock()

    private fun service(bucket: String = "unit-bucket"): TusUploadServiceImpl {
        setAuth()
        return TusUploadServiceImpl(
            jpaRepo = uploadRepo,
            storage = storage,
            versioning = versioning,
            fileRepo = fileRepo,
            bucket = bucket,
            userClient = userClient
        )
    }

    private fun creationReq(
        tus: String? = TusConstants.TUS_RESUMABLE_VERSION,
        length: String? = "10",
        defer: String? = null,
        metadata: String? = "filename Zm9vLnR4dA==,contentType dGV4dC9wbGFpbg==",
        concat: String? = null,
        contentType: String? = null,
        body: ByteArray = ByteArray(0)
    ) = CreationRequest(
        tusResumable = tus,
        uploadLengthHeader = length,
        uploadDeferLengthHeader = defer,
        uploadMetadataHeader = metadata,
        uploadConcatHeader = concat,
        contentType = contentType,
        body = body
    )

    private fun uploadEntity(id: UUID = UUID.randomUUID()): UploadEntity = UploadEntity(
        id = id,
        filename = "foo.txt",
        contentType = "text/plain",
        length = 10,
        offset = 0,
        rawMetadataHeader = null,
        status = "PENDING",
        bucket = "unit-bucket",
        objectKey = null,
        chunkCount = 0,
        checksum = null,
        concatType = "NONE",
        uploadConcatHeader = null,
        expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
        createdAt = java.time.Instant.now(),
        completedAt = null,
        uploaderId = TEST_USER_ID,
        targetFileId = null,
        tempFilePath = null,
        bufferedSize = 0,
    )

    @Test
    fun `createUpload with unsupported uploadConcat value is 400`() {
        val svc = service()
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.InvalidHeaderValueException> {
            svc.createUpload(creationReq(concat = "weird;stuff"))
        }
    }

    @Test
    fun `createUpload final with invalid UUID in parts list is 400`() {
        val svc = service()
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.InvalidHeaderValueException> {
            svc.createUpload(creationReq(length = null, defer = null, concat = "final; http://localhost/uploads/not-a-uuid"))
        }
    }

    @Test
    fun `patch with mismatched Upload-Offset triggers conflict`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = uploadEntity(id).apply { length = 10; offset = 5 }
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.UploadConflictException> {
            svc.patchUpload(id.toString(), PatchRequest(
                tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
                uploadOffsetHeader = "4", // wrong offset
                uploadLengthHeader = null,
                uploadChecksumHeader = null,
                contentType = "application/offset+octet-stream",
                body = ByteArray(0)
            ))
        }
    }

    @Test
    fun `patch with same Upload-Length proceeds without conflict`() {
        val svc = service()
        val id = UUID.randomUUID()
        val entity = uploadEntity(id).apply { length = 10; offset = 0 }
        whenever(uploadRepo.findById(id)).thenReturn(java.util.Optional.of(entity))
        whenever(uploadRepo.save(any())).thenAnswer { it.arguments[0] }
        val res = svc.patchUpload(id.toString(), PatchRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadOffsetHeader = "0",
            uploadLengthHeader = "10", // equals existing
            uploadChecksumHeader = null,
            contentType = "application/offset+octet-stream",
            body = ByteArray(0)
        ))
        assertEquals(0, res.newOffset)
        assert(!res.completed)
    }

    @Test
    fun `creation-with-upload advances offset and sets uploading`() {
        val svc = service()
        var saved: UploadEntity? = null
        whenever(uploadRepo.save(any())).thenAnswer { inv ->
            (inv.arguments[0] as UploadEntity).also { saved = it }
        }
        // Ensure subsequent findById returns the same entity for append path
        whenever(uploadRepo.findById(any())).thenAnswer { java.util.Optional.of(saved!!) }

        val body = byteArrayOf(1, 2)
        val res = svc.createUpload(
            creationReq(
                length = "4",
                defer = null,
                metadata = "filename Zm9vLnR4dA==,contentType dGV4dC9wbGFpbg==",
                concat = null,
                contentType = "application/offset+octet-stream",
                body = body
            )
        )
        assertNotNull(res.record)
        // Offset should be advanced by 2
        assertEquals(2, res.record.offset)
    }
}

class TusUploadServiceImplCreateVersionUnitTest {

    private val TEST_USER_ID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    private fun setAuth(roles: List<String> = listOf("admin")) {
        val jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("sub", TEST_USER_ID.toString())
            .claim("realm_access", mapOf("roles" to roles))
            .build()
        val authorities = roles.map { org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_${it}") }
        val auth = org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt, authorities)
        org.springframework.security.core.context.SecurityContextHolder.getContext().authentication = auth
    }

    @org.junit.jupiter.api.AfterEach
    fun clearAuth() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext()
    }

    private val uploadRepo: UploadRepository = mock()
    private val storage: StorageService = mock()
    private val versioning: VersioningService = mock()
    private val fileRepo: FileRepository = mock()

    private fun service(bucket: String = "unit-bucket"): TusUploadServiceImpl {
        setAuth() // admin bypasses ACL for version creation
        // storage.ensureBucket is called by createUploadEntity
        doNothing().whenever(storage).ensureBucket(eq(bucket))
        // jpa save returns the same entity
        whenever(uploadRepo.save(any())).thenAnswer { it.arguments[0] as UploadEntity }
        return TusUploadServiceImpl(uploadRepo, storage, versioning, fileRepo, bucket, object : com.example.demo.user.client.UserDetailClient {
            override fun exists(userId: java.util.UUID): Boolean = false
            override fun departmentOf(userId: java.util.UUID): String? = null
            override fun departments(): List<String> = emptyList()
        })
    }

    private fun creationReq(
        tus: String? = TusConstants.TUS_RESUMABLE_VERSION,
        length: String? = "10",
        defer: String? = null,
        metadata: String = listOf(
            "filename" to java.util.Base64.getEncoder().encodeToString("v1.txt".toByteArray()),
            "contentType" to java.util.Base64.getEncoder().encodeToString("text/plain".toByteArray())
        ).joinToString(",") { (k, v) -> "$k $v" },
        contentType: String? = null,
        body: ByteArray = ByteArray(0)
    ) = CreationRequest(
        tusResumable = tus,
        uploadLengthHeader = length,
        uploadDeferLengthHeader = defer,
        uploadMetadataHeader = metadata,
        uploadConcatHeader = null,
        contentType = contentType,
        body = body
    )

    @Test
    fun `createVersionUpload sets targetFileId when file exists and defer length`() {
        val fileId = UUID.randomUUID()
        val fileEntity = com.example.demo.tus.entities.FileEntity(id = fileId)
        whenever(fileRepo.findById(fileId)).thenReturn(Optional.of(fileEntity))
        val svc = service()

        val req = creationReq(length = null, defer = "1")
        val res = svc.createVersionUpload(fileId, req)

        val saved = res.record
        assertNotNull(saved.id)
        assertEquals(fileId, saved.targetFileId)
        assertEquals("unit-bucket", saved.bucket)
    }

    @Test
    fun `createVersionUpload with body and wrong content type is 415`() {
        val fileId = UUID.randomUUID()
        whenever(fileRepo.findById(fileId)).thenReturn(Optional.of(mock()))
        val svc = service()

        val body = ByteArray(3) { 0x1 }
        val req = creationReq(length = "5", defer = null, contentType = "application/json", body = body)

        assertThrows<UnsupportedMediaTypeTusException> {
            svc.createVersionUpload(fileId, req)
        }
    }

    @Test
    fun `createVersionUpload rejects oversized Upload-Length`() {
        val fileId = UUID.randomUUID()
        whenever(fileRepo.findById(fileId)).thenReturn(Optional.of(mock()))
        val svc = service()
        // max is 1073741824, use 1073741825
        val tooBig = (1_073_741_824L + 1).toString()
        val req = creationReq(length = tooBig, defer = null)
        assertThrows<RequestEntityTooLargeException> {
            svc.createVersionUpload(fileId, req)
        }
    }

    @Test
    fun `createVersionUpload rejects initial body larger than declared length`() {
        val fileId = UUID.randomUUID()
        whenever(fileRepo.findById(fileId)).thenReturn(Optional.of(mock()))
        val svc = service()

        val body = ByteArray(3) { 0x1 }
        val req = creationReq(length = "2", defer = null, contentType = "application/offset+octet-stream", body = body)
        assertThrows<UploadConflictException> {
            svc.createVersionUpload(fileId, req)
        }
    }
}


class TusUploadServiceImplMetadataEdgeCasesTest {
    private val TEST_USER_ID: java.util.UUID = java.util.UUID.fromString("00000000-0000-0000-0000-000000000001")

    private fun setAuth(roles: List<String> = listOf("staff")) {
        val jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("sub", TEST_USER_ID.toString())
            .claim("realm_access", mapOf("roles" to roles))
            .build()
        val authorities = roles.map { org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_${it}") }
        val auth = org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt, authorities)
        org.springframework.security.core.context.SecurityContextHolder.getContext().authentication = auth
    }

    @org.junit.jupiter.api.AfterEach
    fun clearAuth() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext()
    }
    private val uploadRepo: UploadRepository = mock()
    private val storage: StorageService = mock()
    private val versioning: VersioningService = mock()
    private val fileRepo: FileRepository = mock()
    private val userClient: com.example.demo.user.client.UserDetailClient = mock()

    private fun service(bucket: String = "unit-bucket") : TusUploadServiceImpl {
        setAuth()
        return TusUploadServiceImpl(
            jpaRepo = uploadRepo,
            storage = storage,
            versioning = versioning,
            fileRepo = fileRepo,
            bucket = bucket,
            userClient = userClient
        )
    }

    private fun req(metadata: String?, length: String? = "0", defer: String? = "1") = CreationRequest(
        tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
        uploadLengthHeader = length,
        uploadDeferLengthHeader = defer,
        uploadMetadataHeader = metadata,
        uploadConcatHeader = null,
        contentType = null,
        body = ByteArray(0)
    )

    @Test
    fun `empty metadata yields empty map and no crash`() {
        val svc = service()
        whenever(uploadRepo.save(any())).thenAnswer { it.arguments[0] }
        val result = svc.createUpload(req(metadata = null, length = "0", defer = null))
        assertNotNull(result.record)
        // filename/contentType remain null when no metadata provided
        assertEquals(null, result.record.filename)
        assertEquals(null, result.record.contentType)
    }

    @Test
    fun `metadata with key only (no value) is accepted and does not crash`() {
        val svc = service()
        whenever(uploadRepo.save(any())).thenAnswer { it.arguments[0] }
        val result = svc.createUpload(req(metadata = "uploaderId", defer = null))
        // Metadata with key-only is accepted; uploaderId now comes from auth
        org.junit.jupiter.api.Assertions.assertNotNull(result.record.uploaderId)
        org.junit.jupiter.api.Assertions.assertEquals("uploaderId", result.record.rawMetadataHeader)
    }

    @Test
    fun `metadata with invalid base64 value is rejected`() {
        val svc = service()
        assertThrows<InvalidHeaderValueException> {
            svc.createUpload(req(metadata = "filename ####"))
        }
    }

    @Test
    fun `metadata with invalid key characters is rejected`() {
        val svc = service()
        assertThrows<InvalidHeaderValueException> {
            svc.createUpload(req(metadata = "file name Zm9v"))
        }
    }

    @Test
    fun `metadata with duplicate keys is rejected`() {
        val svc = service()
        assertThrows<InvalidHeaderValueException> {
            val v = Base64.getEncoder().encodeToString("a.txt".toByteArray())
            svc.createUpload(req(metadata = "filename ${'$'}v,filename ${'$'}v"))
        }
    }

    @Test
    fun `metadata with trailing comma is rejected`() {
        val svc = service()
        assertThrows<InvalidHeaderValueException> {
            svc.createUpload(req(metadata = "filename Zm9vLnR4dA==,"))
        }
    }

    @Test
    fun `metadata with multiple spaces after key is rejected`() {
        val svc = service()
        assertThrows<InvalidHeaderValueException> {
            svc.createUpload(req(metadata = "filename   Zm9vLnR4dA=="))
        }
    }

    @Test
    fun `final concatenation sanitizes filename when building object key`() {
        val svc = service()
        // Prepare two completed partials
        fun partial(id: UUID, key: String, len: Long) = UploadEntity(
            id = id,
            filename = "part.bin",
            contentType = "application/octet-stream",
            length = len,
            offset = len,
            rawMetadataHeader = null,
            status = "PENDING",
            bucket = "unit-bucket",
            objectKey = key,
            chunkCount = 1,
            checksum = null,
            concatType = com.example.demo.tus.ConcatType.PARTIAL.name,
            uploadConcatHeader = "partial",
            mergeMode = "SERVER_SIDE",
            expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
            createdAt = java.time.Instant.now().minusSeconds(60),
            completedAt = null,
            uploaderId = null,
            targetFileId = null,
            tempFilePath = null,
            bufferedSize = 0,
        )
        val p1 = partial(UUID.randomUUID(), "parts/p1", 1).apply { uploaderId = TEST_USER_ID }
        val p2 = partial(UUID.randomUUID(), "parts/p2", 1).apply { uploaderId = TEST_USER_ID }
        whenever(uploadRepo.findById(p1.id)).thenReturn(java.util.Optional.of(p1))
        whenever(uploadRepo.findById(p2.id)).thenReturn(java.util.Optional.of(p2))
        whenever(uploadRepo.findById(any())).thenAnswer { inv ->
            val id = inv.getArgument<UUID>(0)
            java.util.Optional.of(if (id == p1.id) p1 else p2)
        }
        whenever(storage.getObject(eq("unit-bucket"), eq("parts/p1")))
            .thenReturn(ByteArrayInputStream("A".toByteArray()))
        whenever(storage.getObject(eq("unit-bucket"), eq("parts/p2")))
            .thenReturn(ByteArrayInputStream("B".toByteArray()))
        // Accept put of final object and then allow checksum computation
        whenever(storage.putObjectStream(eq("unit-bucket"), any(), any(), any())).thenAnswer { null }
        whenever(storage.getObject(eq("unit-bucket"), argThat<String> { s -> s.startsWith("uploads/") }))
            .thenReturn(ByteArrayInputStream("AB".toByteArray()))

        // filename contains illegal chars that must be replaced with '_'
        val badName = "inv<>al?*.txt"
        val md = mapOf(
            "filename" to Base64.getEncoder().encodeToString(badName.toByteArray()),
            "contentType" to Base64.getEncoder().encodeToString("application/octet-stream".toByteArray())
        )
        val partsSpec = "final; http://localhost/uploads/${p1.id} http://localhost/uploads/${p2.id}"
        val req = CreationRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadLengthHeader = null,
            uploadDeferLengthHeader = null,
            uploadMetadataHeader = md.entries.joinToString(",") { (k, v) -> "$k $v" },
            uploadConcatHeader = partsSpec,
            contentType = null,
            body = ByteArray(0)
        )
        whenever(uploadRepo.save(any())).thenAnswer { it.arguments[0] }
        val res = svc.createUpload(req)
        val entity = res.record
        assertEquals("COMPLETED", entity.status)
        val key = entity.objectKey!!
        // Sanitized form: characters not in [A-Za-z0-9._-] replaced with '_'
        org.junit.jupiter.api.Assertions.assertTrue(key.endsWith("inv__al__.txt"), "objectKey should contain sanitized filename, was: ${'$'}key")
    }
}

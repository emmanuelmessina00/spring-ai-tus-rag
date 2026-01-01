package com.example.demo.tus.services

import com.example.demo.support.IntegrationTestBase
import com.example.demo.tus.TusConstants
import com.example.demo.tus.dto.CreationRequest
import com.example.demo.tus.repositories.UploadRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles

@SpringBootTest
@ActiveProfiles("test")
class TusUploadServiceIntegrationTest : IntegrationTestBase() {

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

    @org.junit.jupiter.api.BeforeEach
    fun beforeEach() { setAuth() }

    @org.junit.jupiter.api.AfterEach
    fun clearAuth() { org.springframework.security.core.context.SecurityContextHolder.clearContext() }

    @Autowired
    lateinit var uploadService: TusUploadService

    @Autowired
    lateinit var uploadRepo: UploadRepository

    @Autowired
    lateinit var fileRepo: com.example.demo.tus.repositories.FileRepository

    @Test
    fun `createUpload persists record and ensures bucket`() {
        // Arrange
        // No need to stub versioning; createUpload should not invoke it

        val req = CreationRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadLengthHeader = "5",
            uploadDeferLengthHeader = null,
            uploadMetadataHeader = "filename Zm9vLnR4dA==,contentType dGV4dC9wbGFpbg==",
            uploadConcatHeader = null,
            contentType = null,
            body = ByteArray(0)
        )

        // Act
        val result = uploadService.createUpload(req)

        // Assert
        assertNotNull(result.record.id)
        val fromDb = uploadRepo.findById(result.record.id).orElse(null)
        assertNotNull(fromDb)
        assertEquals(result.record.id, fromDb.id)
    }

    @Test
    fun `createUpload with deferred length`() {
        val req = CreationRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadLengthHeader = null,
            uploadDeferLengthHeader = "1",
            uploadMetadataHeader = null,
            uploadConcatHeader = null,
            contentType = null,
            body = ByteArray(0)
        )
        val res = uploadService.createUpload(req)
        assertNotNull(res.record.id)
        // length is unknown yet
        assertEquals(null, res.record.length)
    }

    @Test
    fun `partial upload creation and immediate body accepted`() {
        val body = "ABC".toByteArray()
        val req = CreationRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadLengthHeader = body.size.toString(),
            uploadDeferLengthHeader = null,
            uploadMetadataHeader = "filename cGFydC5iaW4=,contentType YXBwbGljYXRpb24vb2N0ZXQtc3RyZWFt",
            uploadConcatHeader = "partial",
            contentType = "application/offset+octet-stream",
            body = body
        )
        val res = uploadService.createUpload(req)
        assertEquals(body.size.toLong(), res.record.offset)
        assertEquals(body.size.toLong(), res.record.length)
    }

    @Test
    fun `head and patch flow progresses offset`() {
        // create
        val req = CreationRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadLengthHeader = "5",
            uploadDeferLengthHeader = null,
            uploadMetadataHeader = "filename ZmlsZS50eHQ=,contentType dGV4dC9wbGFpbg==",
            uploadConcatHeader = null,
            contentType = null,
            body = ByteArray(0)
        )
        val created = uploadService.createUpload(req)
        val id = created.record.id.toString()
        // head
        val h1 = uploadService.headUpload(id, TusConstants.TUS_RESUMABLE_VERSION)
        assertEquals(0, h1.offset)
        // patch 3 bytes
        val p1 = uploadService.patchUpload(id, com.example.demo.tus.dto.PatchRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadOffsetHeader = "0",
            uploadLengthHeader = null,
            uploadChecksumHeader = null,
            contentType = "application/offset+octet-stream",
            body = byteArrayOf(1,2,3)
        ))
        assertEquals(3, p1.newOffset)
        // patch 2 bytes
        val p2 = uploadService.patchUpload(id, com.example.demo.tus.dto.PatchRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadOffsetHeader = "3",
            uploadLengthHeader = null,
            uploadChecksumHeader = null,
            contentType = "application/offset+octet-stream",
            body = byteArrayOf(4,5)
        ))
        assertEquals(5, p2.newOffset)
    }

    @Test
    fun `final concatenation of two partials completes`() {
        // partial 1
        val p1 = uploadService.createUpload(
            CreationRequest(
                tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
                uploadLengthHeader = "2",
                uploadDeferLengthHeader = null,
                uploadMetadataHeader = null,
                uploadConcatHeader = "partial",
                contentType = "application/offset+octet-stream",
                body = "AA".toByteArray()
            )
        ).record
        // partial 2
        val p2 = uploadService.createUpload(
            CreationRequest(
                tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
                uploadLengthHeader = "3",
                uploadDeferLengthHeader = null,
                uploadMetadataHeader = null,
                uploadConcatHeader = "partial",
                contentType = "application/offset+octet-stream",
                body = "BBB".toByteArray()
            )
        ).record

        val partsSpec = "final; http://localhost/uploads/${p1.id} http://localhost/uploads/${p2.id}"
        val req = CreationRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadLengthHeader = null,
            uploadDeferLengthHeader = null,
            uploadMetadataHeader = "filename ZmluYWwuYmlu,contentType YXBwbGljYXRpb24vb2N0ZXQtc3RyZWFt",
            uploadConcatHeader = partsSpec,
            contentType = null,
            body = ByteArray(0)
        )
        val res = uploadService.createUpload(req)
        assertEquals("COMPLETED", res.record.status)
        assertEquals(5, res.record.length)
        assertEquals(5, res.record.offset)
    }

    @Test
    fun `createVersionUpload for existing file`() {
        val file = fileRepo.save(com.example.demo.tus.entities.FileEntity(ownerUserId = TEST_USER_ID))
        val req = CreationRequest(
            tusResumable = TusConstants.TUS_RESUMABLE_VERSION,
            uploadLengthHeader = "0",
            uploadDeferLengthHeader = null,
            uploadMetadataHeader = "filename dmVyc2lvbi50eHQ=,contentType dGV4dC9wbGFpbg==",
            uploadConcatHeader = null,
            contentType = null,
            body = ByteArray(0)
        )
        val res = uploadService.createVersionUpload(file.id, req)
        assertEquals(file.id, res.record.targetFileId)
    }
}

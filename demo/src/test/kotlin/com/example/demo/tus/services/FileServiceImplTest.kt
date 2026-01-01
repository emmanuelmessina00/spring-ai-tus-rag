package com.example.demo.tus.services

import com.example.demo.tus.dto.CreationRequest
import com.example.demo.tus.dto.CreationResult
import com.example.demo.tus.entities.FileEntity
import com.example.demo.tus.entities.FileVersionEntity
import com.example.demo.tus.exceptions.FileNotFoundException
import com.example.demo.tus.repositories.FileRepository
import com.example.demo.tus.repositories.FileVersionRepository
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.*
import java.io.ByteArrayInputStream
import java.util.*

class FileServiceImplTest {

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

    @org.junit.jupiter.api.BeforeEach
    fun beforeEach() { setAuth() }

    @org.junit.jupiter.api.AfterEach
    fun clearAuth() { org.springframework.security.core.context.SecurityContextHolder.clearContext() }

    private val fileRepo: FileRepository = mock()
    private val versionRepo: FileVersionRepository = mock()
    private val storage: StorageService = mock()
    private val tusService: TusUploadService = mock()
    private val userClient: com.example.demo.user.client.UserDetailClient = mock()
    private val shareRepo: com.example.demo.tus.repositories.FileShareRepository = mock()

    private val service: FileService = FileServiceImpl(fileRepo, versionRepo, storage, tusService, "test-bucket", userClient, shareRepo)

    private fun version(file: FileEntity, vn: Int, key: String = "obj$vn", size: Long = 10L): FileVersionEntity =
        FileVersionEntity(
            id = UUID.randomUUID(),
            file = file,
            versionNumber = vn,
            size = size,
            checksum = "abc$vn",
            contentType = "text/plain",
            filename = "f$vn.txt",
            objectKey = key,
            originalObjectKey = key,
            uploadDate = java.time.Instant.now()
        )

    @Test
    fun `getFileById maps entity to dto`() {
        val f = FileEntity(id = UUID.randomUUID(), ownerUserId = TEST_USER_ID)
        val v1 = version(f, 1)
        f.currentVersion = v1
        f.versions.addAll(listOf(v1))
        whenever(fileRepo.findById(f.id)).thenReturn(Optional.of(f))

        val resp = service.getFileById(f.id)

        assertEquals(f.id, resp.id)
        assertEquals(1, resp.totalVersions)
        assertNotNull(resp.currentVersion)
        assertEquals(v1.filename, resp.currentVersion!!.filename)
    }

    @Test
    fun `getFileVersion throws when not found`() {
        val id = UUID.randomUUID()
        val f = FileEntity(id = id, ownerUserId = TEST_USER_ID)
        whenever(fileRepo.findById(id)).thenReturn(Optional.of(f))

        assertThrows<FileNotFoundException> { service.getFileVersion(id, 99) }
    }

    @Test
    fun `deleteFile removes objects and deletes entity`() {
        val id = UUID.randomUUID()
        val f = FileEntity(id = id, ownerUserId = TEST_USER_ID)
        val v1 = version(f, 1, key = "k1", size = 5)
        val v2 = version(f, 2, key = "k2", size = 7)
        v2.originalObjectKey = "orig2" // trigger deletion of both keys
        f.versions.addAll(listOf(v1, v2))
        whenever(fileRepo.findById(id)).thenReturn(Optional.of(f))

        service.deleteFile(id)

        verify(storage).deleteObject("test-bucket", "k1")
        verify(storage).deleteObject("test-bucket", "k2")
        verify(storage).deleteObject("test-bucket", "orig2")
        verify(fileRepo).delete(f)
    }

    @Test
    fun `initNewVersionUpload delegates to tus service`() {
        val id = UUID.randomUUID()
        // ensure file exists and is writable by current user
        whenever(fileRepo.findById(id)).thenReturn(Optional.of(FileEntity(id = id, ownerUserId = TEST_USER_ID)))
        val req = CreationRequest(
            tusResumable = null,
            uploadLengthHeader = null,
            uploadDeferLengthHeader = null,
            uploadMetadataHeader = null,
            uploadConcatHeader = null,
            contentType = null,
            body = ByteArray(0)
        )
        val creation = CreationResult(
            record = com.example.demo.tus.entities.UploadEntity(
                id = id,
                bucket = "test-bucket",
                expiresAtEpochMillis = System.currentTimeMillis() + 1000,
                createdAt = java.time.Instant.now()
            )
        )
        whenever(tusService.createVersionUpload(eq(id), any())).thenReturn(creation)

        val res = service.initNewVersionUpload(id, req)

        assertEquals(id, res.record.id)
        verify(tusService).createVersionUpload(eq(id), any())
    }

    @Test
    fun `downloadFileVersion uses current when version null`() {
        val id = UUID.randomUUID()
        val f = FileEntity(id = id, ownerUserId = TEST_USER_ID)
        val v = version(f, 1, key = "keyC")
        f.currentVersion = v
        f.versions.add(v)
        whenever(fileRepo.findById(id)).thenReturn(Optional.of(f))
        whenever(storage.getObject("test-bucket", "keyC"))
            .thenReturn(ByteArrayInputStream(byteArrayOf(1,2,3)))

        val stream = service.downloadFileVersion(id, null)

        assertEquals(3, stream.readAllBytes().size)
    }
}

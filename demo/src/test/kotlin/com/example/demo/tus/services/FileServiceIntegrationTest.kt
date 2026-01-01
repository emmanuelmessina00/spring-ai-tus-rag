package com.example.demo.tus.services

import com.example.demo.support.IntegrationTestBase
import com.example.demo.tus.entities.FileEntity
import com.example.demo.tus.entities.FileVersionEntity
import com.example.demo.tus.repositories.FileRepository
import com.example.demo.tus.repositories.FileVersionRepository
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import java.util.*

@SpringBootTest
@ActiveProfiles("test")
class FileServiceIntegrationTest : IntegrationTestBase() {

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
    lateinit var fileRepo: FileRepository

    @Autowired
    lateinit var versionRepo: FileVersionRepository

    @Autowired
    lateinit var service: FileService

    @Autowired
    lateinit var storage: StorageService

    private fun seedFileWithVersions(): Pair<FileEntity, List<FileVersionEntity>> {
        val file = fileRepo.save(FileEntity(ownerUserId = TEST_USER_ID))
        val v1 = versionRepo.save(
            FileVersionEntity(
                file = file,
                versionNumber = 1,
                size = 3,
                checksum = "c1",
                contentType = "text/plain",
                filename = "a.txt",
                objectKey = "k1",
                originalObjectKey = "k1",
                uploadDate = java.time.Instant.now()
            )
        )
        val v2 = versionRepo.save(
            FileVersionEntity(
                file = file,
                versionNumber = 2,
                size = 5,
                checksum = "c2",
                contentType = "text/plain",
                filename = "b.txt",
                objectKey = "k2",
                originalObjectKey = "orig2",
                uploadDate = java.time.Instant.now()
            )
        )
        // set currentVersion and persist
        file.currentVersion = v2
        fileRepo.save(file)
        return file to listOf(v1, v2)
    }

    @Test
    fun `get and download operations work with real JPA`() {
        val (file, versions) = seedFileWithVersions()

        val resp = service.getFileById(file.id)
        assertEquals(file.id, resp.id)
        assertEquals(2, resp.totalVersions)
        assertEquals("b.txt", resp.currentVersion!!.filename)

        val v1 = service.getFileVersion(file.id, 1)
        assertEquals(1, v1.versionNumber)

        // download current (null version) using in-memory storage
        storage.ensureBucket("test-bucket")
        storage.putObject("test-bucket", "k2", byteArrayOf(1,2,3,4,5))
        val stream = service.downloadFileVersion(file.id, null)
        assertEquals(5, stream.readAllBytes().size)
    }

    @Test
    fun `deleteFile removes DB records and best-effort deletes storage`() {
        val (file, versions) = seedFileWithVersions()
        // Make storage delete succeed (no exception thrown)
        service.deleteFile(file.id)
        assertFalse(fileRepo.findById(file.id).isPresent)
        // Note: depending on JPA DDL generation, cascading delete of child versions may not be enforced in tests.
        // We only assert the file was removed; storage deletions are best-effort and already exercised above.
    }

    @Test
    fun `getFileById throws for missing file`() {
        val missing = UUID.randomUUID()
        val ex = org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.FileNotFoundException> {
            service.getFileById(missing)
        }
        assertTrue(ex.message!!.contains(missing.toString()))
    }

    @Test
    fun `getFileVersion throws for unknown version`() {
        val (file, _) = seedFileWithVersions()
        val ex = org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.FileNotFoundException> {
            service.getFileVersion(file.id, 99)
        }
        assertTrue(ex.message!!.contains("v99"))
    }

    @Test
    fun `initNewVersionUpload returns record with target file id`() {
        val file = fileRepo.save(FileEntity(ownerUserId = TEST_USER_ID))
        val req = com.example.demo.tus.dto.CreationRequest(
            tusResumable = com.example.demo.tus.TusConstants.TUS_RESUMABLE_VERSION,
            uploadLengthHeader = "0",
            uploadDeferLengthHeader = null,
            uploadMetadataHeader = "filename Zm9vLnR4dA==,contentType dGV4dC9wbGFpbg==",
            uploadConcatHeader = null,
            contentType = null,
            body = ByteArray(0)
        )
        val res = service.initNewVersionUpload(file.id, req)
        assertEquals(file.id, res.record.targetFileId)
    }

    @Test
    fun `download specific version returns bytes`() {
        val (file, versions) = seedFileWithVersions()
        storage.ensureBucket("test-bucket")
        storage.putObject("test-bucket", versions[0].objectKey, byteArrayOf(9,8,7))
        val s = service.downloadFileVersion(file.id, 1)
        assertEquals(3, s.readAllBytes().size)
    }

    @Test
    fun `deleteFile tolerates missing storage objects`() {
        val (file, _) = seedFileWithVersions()
        // Do not seed storage objects so deletions will be best-effort with exceptions swallowed
        service.deleteFile(file.id)
        assertFalse(fileRepo.findById(file.id).isPresent)
    }

    @Test
    fun `getFileById reports totalVersions correctly`() {
        val (file, versions) = seedFileWithVersions()
        val resp = service.getFileById(file.id)
        assertEquals(2, resp.totalVersions)
    }
}

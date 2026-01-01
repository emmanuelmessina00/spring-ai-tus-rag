package com.example.demo.tus.services

import com.example.demo.support.IntegrationTestBase
import com.example.demo.tus.entities.FileEntity
import com.example.demo.tus.entities.UploadEntity
import com.example.demo.tus.repositories.FileRepository
import com.example.demo.tus.repositories.FileVersionRepository
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import java.time.Instant
import java.util.*

@SpringBootTest
@ActiveProfiles("test")
class VersioningServiceIntegrationTest : IntegrationTestBase() {

    @Autowired
    lateinit var versioningService: VersioningService

    @Autowired
    lateinit var fileRepo: FileRepository

    @Autowired
    lateinit var versionRepo: FileVersionRepository

    @Autowired
    lateinit var storage: StorageService

    private fun completedUpload(
        bucket: String = "test-bucket",
        objectKey: String = "tmp/obj.bin",
        targetFileId: UUID? = null,
        length: Long = 4
    ) = UploadEntity(
        id = UUID.randomUUID(),
        filename = "name.txt",
        contentType = "text/plain",
        length = length,
        offset = length,
        rawMetadataHeader = null,
        status = "COMPLETED",
        bucket = bucket,
        objectKey = objectKey,
        chunkCount = 1,
        checksum = "sha1:abc",
        concatType = "NONE",
        uploadConcatHeader = null,
        mergeMode = "SERVER_SIDE",
        expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
        createdAt = Instant.now().minusSeconds(60),
        completedAt = Instant.now(),
        uploaderId = null,
        targetFileId = targetFileId,
        tempFilePath = null,
        bufferedSize = 0
    )

    @Test
    fun `materialize creates file and first version`() {
        // Preload temp object so canonicalization can read it
        storage.ensureBucket("test-bucket")
        storage.putObject("test-bucket", "tmp/obj.bin", "DATA".toByteArray())

        val (file, version) = versioningService.materializeFromCompletedUpload(completedUpload())

        assertNotNull(file.id)
        assertNotNull(version.id)
        assertEquals(1, version.versionNumber)
        // Verify persisted
        assertTrue(fileRepo.findById(file.id).isPresent)
        assertTrue(versionRepo.findById(version.id).isPresent)
        assertEquals(version, fileRepo.findById(file.id).get().currentVersion)
    }

    @Test
    fun `materialize adds new version to existing file`() {
        val file = fileRepo.save(FileEntity())
        // Seed source object expected by materialization
        storage.ensureBucket("test-bucket")
        storage.putObject("test-bucket", "tmp/obj.bin", "DATA".toByteArray())

        val upload = completedUpload(targetFileId = file.id, length = 10)
        val (savedFile, savedVersion) = versioningService.materializeFromCompletedUpload(upload)

        assertEquals(file.id, savedFile.id)
        assertEquals(savedVersion, savedFile.currentVersion)
        assertTrue(versionRepo.findById(savedVersion.id).isPresent)
    }

    @Test
    fun `materialize rejects upload not completed`() {
        val upload = completedUpload().apply {
            status = "PENDING"
        }
        assertThrows(IllegalArgumentException::class.java) {
            versioningService.materializeFromCompletedUpload(upload)
        }
    }

    @Test
    fun `materialize sets original and canonical object keys`() {
        storage.ensureBucket("test-bucket")
        storage.putObject("test-bucket", "tmp/obj.bin", "DATA".toByteArray())
        val (_, version) = versioningService.materializeFromCompletedUpload(completedUpload())
        assertEquals("tmp/obj.bin", version.originalObjectKey)
        assertTrue(version.objectKey.startsWith("uploads/"))
        // object exists at canonical key
        val bytes = storage.getObject("test-bucket", version.objectKey).readAllBytes()
        assertEquals(4, bytes.size)
    }

    @Test
    fun `materialize increments version number and preserves checksum`() {
        val file = fileRepo.save(FileEntity())
        storage.ensureBucket("test-bucket")
        storage.putObject("test-bucket", "tmp/obj.bin", "HELLO".toByteArray())
        val upload = completedUpload(targetFileId = file.id, length = 5).apply { checksum = "sha1:abc" }
        val (_, v) = versioningService.materializeFromCompletedUpload(upload)
        assertEquals(1, v.versionNumber) // first for this file created by save(FileEntity()) has no versions; next is 1
        assertEquals("sha1:abc", v.checksum)
    }

    @Test
    fun `second materialize on same file yields version 2`() {
        storage.ensureBucket("test-bucket")
        storage.putObject("test-bucket", "tmp/obj.bin", "A".toByteArray())
        val (file, _) = versioningService.materializeFromCompletedUpload(completedUpload(length = 1))
        // new version
        storage.putObject("test-bucket", "tmp/obj.bin", "AB".toByteArray())
        val (_, v2) = versioningService.materializeFromCompletedUpload(completedUpload(targetFileId = file.id, length = 2))
        assertEquals(2, v2.versionNumber)
        // Re-fetch counts via repository to avoid lazy init outside tx
        val count = versionRepo.countByFile(fileRepo.findById(file.id).get())
        assertEquals(2, count)
    }
}

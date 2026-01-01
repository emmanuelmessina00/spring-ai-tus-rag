package com.example.demo.tus.services

import com.example.demo.tus.entities.FileEntity
import com.example.demo.tus.entities.FileVersionEntity
import com.example.demo.tus.entities.UploadEntity
import com.example.demo.tus.repositories.FileRepository
import com.example.demo.tus.repositories.FileVersionRepository
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.*
import java.io.ByteArrayInputStream
import java.time.Instant
import java.util.*

class VersioningServiceImplTest {

    @Test
    fun `materialize throws when target file id not found`() {
        val missingId = UUID.randomUUID()
        val upload = completedUpload(targetFileId = missingId)
        whenever(fileRepo.findByIdForUpdate(missingId)).thenReturn(Optional.empty())

        val ex = assertThrows<IllegalStateException> { service.materializeFromCompletedUpload(upload) }
        assertTrue(ex.message!!.contains("Target file not found"))
    }

    @Test
    fun `canonical key uses default filename when upload filename is null`() {
        // Given: first upload with null filename so canonicalObjectKey must fallback to file-<uploadId>
        val upload = completedUpload(objectKey = "tmp/obj.bin").apply { this.filename = null }
        whenever(fileRepo.save(any<FileEntity>())).thenAnswer { it.arguments[0] as FileEntity }
        whenever(versionRepo.save(any<FileVersionEntity>())).thenAnswer { it.arguments[0] as FileVersionEntity }
        // Allow canonicalization copy to succeed
        whenever(storage.getObject(eq(upload.bucket), eq("tmp/obj.bin")))
            .thenReturn(ByteArrayInputStream("DATA".toByteArray()))
        doNothing().whenever(storage).putObjectStream(eq(upload.bucket), any(), any(), any())

        val (file, version) = service.materializeFromCompletedUpload(upload)

        // Then: objectKey updated to canonical path with file-<uploadId>
        assertTrue(version.objectKey.contains("/v1/file-"), "Expected canonical key to contain default file- prefix")
        assertTrue(version.objectKey.contains(file.id.toString()))
    }

    @Test
    fun `canonicalization failure keeps original object key`() {
        val upload = completedUpload(objectKey = "tmp/obj2.bin")
        whenever(fileRepo.save(any<FileEntity>())).thenAnswer { it.arguments[0] as FileEntity }
        whenever(versionRepo.save(any<FileVersionEntity>())).thenAnswer { it.arguments[0] as FileVersionEntity }
        // Force copy to fail so catch path is exercised
        whenever(storage.getObject(eq(upload.bucket), eq("tmp/obj2.bin")))
            .thenThrow(RuntimeException("minio down"))

        val (_, version) = service.materializeFromCompletedUpload(upload)

        assertEquals("tmp/obj2.bin", version.objectKey)
    }

    private val fileRepo: FileRepository = mock()
    private val versionRepo: FileVersionRepository = mock()
    private val storage: StorageService = mock()

    private val service: VersioningService = VersioningServiceImpl(fileRepo, versionRepo, storage)

    private fun completedUpload(
        id: UUID = UUID.randomUUID(),
        bucket: String = "bucket",
        objectKey: String = "tmp/obj.bin",
        targetFileId: UUID? = null,
        length: Long = 10
    ): UploadEntity = UploadEntity(
        id = id,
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
    fun `materialize creates new file and version 1 when no target file`() {
        // Arrange
        val upload = completedUpload()
        // fileRepo.save should assign an id (already random in ctor)
        val createdFile = FileEntity()
        whenever(fileRepo.save(any<FileEntity>())).thenReturn(createdFile)
        whenever(versionRepo.save(any<FileVersionEntity>())).thenAnswer { it.arguments[0] as FileVersionEntity }
        whenever(storage.getObject(eq(upload.bucket), eq(upload.objectKey!!)))
            .thenReturn(ByteArrayInputStream("data".toByteArray()))
        doNothing().whenever(storage).putObjectStream(eq(upload.bucket), any(), any(), any())

        // Act
        val (file, version) = service.materializeFromCompletedUpload(upload)

        // Assert
        assertNotNull(file.id)
        assertEquals(1, version.versionNumber)
        assertEquals(file, version.file)
        // File currentVersion should be set
        assertEquals(version, file.currentVersion)
        verify(fileRepo, atLeastOnce()).save(any())
        verify(versionRepo, atLeastOnce()).save(any())
    }

    @Test
    fun `materialize creates new version for existing file and updates currentVersion`() {
        val fileId = UUID.randomUUID()
        val file = FileEntity(id = fileId)
        val upload = completedUpload(objectKey = "tmp/old.bin", targetFileId = fileId, length = 5)
        whenever(fileRepo.findByIdForUpdate(fileId)).thenReturn(Optional.of(file))
        whenever(versionRepo.findMaxVersionNumber(file)).thenReturn(2) // next will be 3
        whenever(versionRepo.save(any<FileVersionEntity>())).thenAnswer { it.arguments[0] as FileVersionEntity }
        whenever(fileRepo.save(file)).thenAnswer { it.arguments[0] as FileEntity }
        whenever(storage.getObject(eq(upload.bucket), eq(upload.objectKey!!)))
            .thenReturn(ByteArrayInputStream(byteArrayOf(1,2,3,4,5)))
        doNothing().whenever(storage).putObjectStream(eq(upload.bucket), any(), any(), any())

        val (savedFile, savedVersion) = service.materializeFromCompletedUpload(upload)

        assertEquals(3, savedVersion.versionNumber)
        assertEquals(savedVersion, savedFile.currentVersion)
        verify(fileRepo).findByIdForUpdate(fileId)
        verify(versionRepo).findMaxVersionNumber(file)
        verify(versionRepo, atLeastOnce()).save(any())
        verify(fileRepo).save(file)
    }
}

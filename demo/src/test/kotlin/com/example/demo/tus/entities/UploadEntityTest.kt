package com.example.demo.tus.entities

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.*

class UploadEntityTest {

    private fun newEntity(id: UUID = UUID.randomUUID()): UploadEntity = UploadEntity(
        id = id,
        filename = null,
        contentType = null,
        length = null,
        offset = 0,
        rawMetadataHeader = null,
        status = "PENDING",
        bucket = "bucket-a",
        objectKey = null,
        chunkCount = 0,
        checksum = null,
        concatType = "NONE",
        uploadConcatHeader = null,
        mergeMode = "SERVER_SIDE",
        expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
        createdAt = Instant.now(),
        completedAt = null,
        uploaderId = null,
        targetFileId = null,
        tempFilePath = null,
        bufferedSize = 0
    )

    @Test
    fun `getters and setters cover all mutable fields`() {
        val e = newEntity()

        // simple scalar props
        e.filename = "doc.txt"
        e.contentType = "text/plain"
        e.length = 123L
        e.offset = 10L
        e.rawMetadataHeader = "k dm9pZA=="
        e.status = "COMPLETING"
        e.bucket = "another-bucket"
        e.objectKey = "uploads/abc"
        e.chunkCount = 7
        e.checksum = "sha1:deadbeef"
        e.concatType = "FINAL"
        e.uploadConcatHeader = "final; http://x/1 http://x/2"
        e.mergeMode = "SERVER_SIDE"
        e.expiresAtEpochMillis = System.currentTimeMillis() + 120_000
        val created = Instant.now().minusSeconds(5)
        val completed = Instant.now()
        e.createdAt = created
        e.completedAt = completed
        val uploader = UUID.randomUUID()
        e.uploaderId = uploader
        val fileId = UUID.randomUUID()
        e.targetFileId = fileId
        e.tempFilePath = "tmp/file.bin"
        e.bufferedSize = 2048

        assertEquals("doc.txt", e.filename)
        assertEquals("text/plain", e.contentType)
        assertEquals(123L, e.length)
        assertEquals(10L, e.offset)
        assertEquals("k dm9pZA==", e.rawMetadataHeader)
        assertEquals("COMPLETING", e.status)
        assertEquals("another-bucket", e.bucket)
        assertEquals("uploads/abc", e.objectKey)
        assertEquals(7, e.chunkCount)
        assertEquals("sha1:deadbeef", e.checksum)
        assertEquals("FINAL", e.concatType)
        assertEquals("final; http://x/1 http://x/2", e.uploadConcatHeader)
        assertEquals("SERVER_SIDE", e.mergeMode)
        assertTrue(e.expiresAtEpochMillis > 0)
        assertEquals(created, e.createdAt)
        assertEquals(completed, e.completedAt)
        assertEquals(uploader, e.uploaderId)
        assertEquals(fileId, e.targetFileId)
        assertEquals("tmp/file.bin", e.tempFilePath)
        assertEquals(2048, e.bufferedSize)
    }

    @Test
    fun `equals and hashCode rely on id`() {
        val id = UUID.randomUUID()
        val a = newEntity(id)
        val b = newEntity(id)
        val c = newEntity(UUID.randomUUID())

        // same instance
        assertEquals(a, a)
        // same id
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        // different id
        assertNotEquals(a, c)
        // null and different class
        assertNotEquals(a, null)
        assertNotEquals(a, "not an entity")
    }
}

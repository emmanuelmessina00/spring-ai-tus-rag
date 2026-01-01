package com.example.demo.tus.entities

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.*

class FileVersionEntityTest {

    private fun make(file: FileEntity = FileEntity(id = UUID.randomUUID())): FileVersionEntity = FileVersionEntity(
        file = file,
        versionNumber = 1,
        size = 42,
        checksum = null,
        contentType = null,
        filename = null,
        objectKey = "uploads/${UUID.randomUUID()}",
        originalObjectKey = null,
        uploadDate = Instant.now()
    )

    @Test
    fun `getters and setters`() {
        val file = FileEntity(id = UUID.randomUUID())
        val v = make(file)
        v.versionNumber = 2
        v.size = 100
        v.checksum = "sha1:abc"
        v.contentType = "application/pdf"
        v.filename = "doc.pdf"
        v.objectKey = "uploads/k1"
        v.originalObjectKey = "uploads/tmp"
        val t = Instant.now()
        v.uploadDate = t

        assertSame(file, v.file)
        assertEquals(2, v.versionNumber)
        assertEquals(100, v.size)
        assertEquals("sha1:abc", v.checksum)
        assertEquals("application/pdf", v.contentType)
        assertEquals("doc.pdf", v.filename)
        assertEquals("uploads/k1", v.objectKey)
        assertEquals("uploads/tmp", v.originalObjectKey)
        assertEquals(t, v.uploadDate)
    }

    @Test
    fun `equals and hashCode`() {
        val file = FileEntity(id = UUID.randomUUID())
        val id = UUID.randomUUID()
        val a = make(file).apply { id.also { this.id = it } }
        val b = make(file).apply { id.also { this.id = it } }
        val c = make(file) // different id
        assertEquals(a, a)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)
        assertNotEquals(a, null)
        assertNotEquals(a, "x")
    }
}

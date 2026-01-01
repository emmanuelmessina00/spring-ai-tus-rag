package com.example.demo.tus.entities

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.*

class FileEntityTest {

    @Test
    fun `lifecycle callbacks set timestamps`() {
        val f = FileEntity(
            id = UUID.randomUUID(),
            ownerUserId = null,
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
            currentVersion = null,
            versions = mutableListOf(),
            shares = mutableListOf()
        )
        f.onCreate()
        assertTrue(f.createdAt <= f.updatedAt)
        val beforeUpdate = f.updatedAt
        Thread.sleep(1)
        f.onUpdate()
        assertTrue(f.updatedAt.isAfter(beforeUpdate))
    }

    @Test
    fun `equals and hashCode by id`() {
        val id = UUID.randomUUID()
        val a = FileEntity(id = id)
        val b = FileEntity(id = id)
        val c = FileEntity(id = UUID.randomUUID())
        assertEquals(a, a)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)
        assertNotEquals(a, null)
        assertNotEquals(a, "x")
    }

    @Test
    fun `relationships can be wired`() {
        val file = FileEntity(id = UUID.randomUUID())
        val v1 = FileVersionEntity(
            file = file,
            versionNumber = 1,
            size = 10,
            checksum = "sum",
            contentType = "text/plain",
            filename = "f.txt",
            objectKey = "uploads/${UUID.randomUUID()}",
            originalObjectKey = null,
            uploadDate = Instant.now()
        )
        file.versions.add(v1)
        file.currentVersion = v1
        val share = FileShareEntity(
            file = file,
            userId = UUID.randomUUID(),
            permission = Permission.READ
        )
        file.shares.add(share)

        assertEquals(1, file.versions.size)
        assertSame(v1, file.currentVersion)
        assertEquals(1, file.shares.size)
        assertSame(file, v1.file)
        assertSame(file, share.file)
    }
}

package com.example.demo.tus.entities

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.*

class FileShareEntityTest {

    private fun make(file: FileEntity = FileEntity(id = UUID.randomUUID())): FileShareEntity = FileShareEntity(
        file = file,
        userId = UUID.randomUUID(),
        permission = Permission.WRITE,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH
    )

    @Test
    fun `lifecycle methods set timestamps`() {
        val share = make()
        share.onCreate()
        assertTrue(share.createdAt <= share.updatedAt)
        val before = share.updatedAt
        Thread.sleep(1)
        share.onUpdate()
        assertTrue(share.updatedAt.isAfter(before))
    }

    @Test
    fun `equals and hashCode`() {
        val file = FileEntity(id = UUID.randomUUID())
        val id = UUID.randomUUID()
        val a = make(file).apply { this.id = id }
        val b = make(file).apply { this.id = id }
        val c = make(file) // different id
        assertEquals(a, a)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)
        assertNotEquals(a, null)
        assertNotEquals(a, "x")
    }

    @Test
    fun `getter and setter coverage`() {
        val file = FileEntity(id = UUID.randomUUID())
        val share = make(file)
        val newUser = UUID.randomUUID()
        share.userId = newUser
        share.permission = Permission.READ
        val created = Instant.now().minusSeconds(2)
        val updated = Instant.now()
        share.createdAt = created
        share.updatedAt = updated
        share.file = file

        assertEquals(newUser, share.userId)
        assertEquals(Permission.READ, share.permission)
        assertEquals(created, share.createdAt)
        assertEquals(updated, share.updatedAt)
        assertSame(file, share.file)
    }
}

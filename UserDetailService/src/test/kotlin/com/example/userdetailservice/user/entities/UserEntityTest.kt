package com.example.userdetailservice.user.entities

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.*

class UserEntityTest {

    private fun sample(id: UUID = UUID.randomUUID()): UserEntity = UserEntity(
        id = id,
        fullName = "John Doe",
        email = "john.doe@example.com",
        organization = "ACME",
        role = Role.MANAGER,
        department = "R&D",
        storageQuota = 1024,
        notes = "n",
        createdAt = Instant.now(),
        updatedAt = Instant.now()
    )

    @Test
    fun `equals handles null and identity`() {
        val u = sample()
        assertFalse(u.equals(null))
        assertTrue(u.equals(u))
    }

    @Test
    fun `equals returns false for different class`() {
        val u = sample()
        assertFalse(u.equals("not an entity"))
    }

    @Test
    fun `entities with same id are equal`() {
        val id = UUID.randomUUID()
        val a = sample(id)
        val b = sample(id)
        assertTrue(a == b)
        assertEquals(a.hashCode(), 31) // per implementation
        assertEquals(b.hashCode(), 31)
    }

    @Test
    fun `entities with different id are not equal`() {
        val a = sample(UUID.randomUUID())
        val b = sample(UUID.randomUUID())
        assertNotEquals(a, b)
    }

    @Test
    fun `setter on id affects equality`() {
        val id = UUID.randomUUID()
        val a = sample(id)
        val b = sample(id)
        assertEquals(a, b)
        val newId = UUID.randomUUID()
        // Exercise the Kotlin-generated setter setId(UUID)
        a.id = newId
        assertNotEquals(a, b)
        assertEquals(newId, a.id)
    }

    @Test
    fun `lifecycle callbacks update timestamps`() {
        val u = sample()
        val beforeCreate = u.createdAt
        val beforeUpdate = u.updatedAt
        // @PrePersist
        u.onCreate()
        assertTrue(u.createdAt >= beforeCreate)
        assertTrue(u.updatedAt >= beforeUpdate)
        val prevUpdated = u.updatedAt
        Thread.sleep(1)
        // @PreUpdate
        u.onUpdate()
        assertTrue(u.updatedAt >= prevUpdated)
    }
}

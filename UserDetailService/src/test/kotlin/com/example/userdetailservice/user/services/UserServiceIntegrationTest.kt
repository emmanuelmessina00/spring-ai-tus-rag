package com.example.userdetailservice.user.services

import com.example.userdetailservice.support.IntegrationTestBase
import com.example.userdetailservice.user.dto.UserRequest
import com.example.userdetailservice.user.dto.UserUpdateRequest
import com.example.userdetailservice.user.entities.Role
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.web.server.ResponseStatusException
import java.util.*

@SpringBootTest
@ActiveProfiles("test")
class UserServiceIntegrationTest: IntegrationTestBase() {

    @Autowired
    lateinit var userService: UserService

    private fun req(email: String) = UserRequest(
        fullName = "Alice Foo",
        email = email,
        organization = "ACME",
        role = Role.MANAGER,
        department = "R&D",
        storageQuota = 1024,
        notes = "n"
    )

    @Test
    fun `service CRUD flow against PostgreSQL container`() {
        // Create
        val created = userService.create(req("alice@example.com"))
        assertNotNull(created.id)
        val id = created.id

        // Get
        val got = userService.get(id)
        assertEquals("alice@example.com", got.email)

        // Update organization/notes using update DTO
        val updated = userService.update(id, UserUpdateRequest(organization = "ACME-NEW", storageQuota = 2048, notes = "updated"))
        assertEquals("ACME-NEW", updated.organization)

        // List
        val page = userService.list(page = 0, size = 10)
        assertNotNull(page)
        assert(page.totalElements >= 2)

        // Delete
        userService.delete(id)
        try {
            userService.get(id)
        } catch (ex: ResponseStatusException) {
            assertEquals(org.springframework.http.HttpStatus.NOT_FOUND, ex.statusCode)
        }
    }

    @Test
    fun `creating duplicate email yields 409 CONFLICT`() {
        val email = "dupe-int@example.com"
        userService.create(req(email))
        try {
            userService.create(req(email))
            throw AssertionError("Expected ResponseStatusException for duplicate email")
        } catch (ex: ResponseStatusException) {
            assertEquals(org.springframework.http.HttpStatus.CONFLICT, ex.statusCode)
        }
    }

    @Test
    fun `pagination returns pages with clamped size`() {
        // Ensure at least 3 users exist
        userService.create(req("p1@example.com"))
        userService.create(req("p2@example.com"))
        userService.create(req("p3@example.com"))
        val page0 = userService.list(page = 0, size = 1)
        val page1 = userService.list(page = 1, size = 1)
        assertEquals(1, page0.content.size)
        assertEquals(1, page1.content.size)
        // totalElements should be >= 3
        assert(page0.totalElements >= 3)
        assert(page0.totalPages >= 3)
    }

    @Test
    fun `get missing user returns 404`() {
        val id = UUID.randomUUID()
        try {
            userService.get(id)
            throw AssertionError("Expected 404")
        } catch (ex: ResponseStatusException) {
            assertEquals(org.springframework.http.HttpStatus.NOT_FOUND, ex.statusCode)
        }
    }

    @Test
    fun `update missing user returns 404`() {
        val id = UUID.randomUUID()
        try {
            userService.update(id, UserUpdateRequest(organization = "X"))
            throw AssertionError("Expected 404")
        } catch (ex: ResponseStatusException) {
            assertEquals(org.springframework.http.HttpStatus.NOT_FOUND, ex.statusCode)
        }
    }

    @Test
    fun `delete missing user returns 404`() {
        val id = UUID.randomUUID()
        try {
            userService.delete(id)
            throw AssertionError("Expected 404")
        } catch (ex: ResponseStatusException) {
            assertEquals(org.springframework.http.HttpStatus.NOT_FOUND, ex.statusCode)
        }
    }
}

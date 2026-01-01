package com.example.demo.tus.services

import com.example.demo.support.IntegrationTestBase
import com.example.demo.tus.entities.FileEntity
import com.example.demo.tus.entities.Permission
import com.example.demo.tus.repositories.FileRepository
import com.example.demo.tus.repositories.FileShareRepository
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import java.util.*

@SpringBootTest
@ActiveProfiles("test")
class FileSharingServiceIntegrationTest : IntegrationTestBase() {

    private val TEST_USER_ID: java.util.UUID = java.util.UUID.fromString("00000000-0000-0000-0000-000000000001")

    private fun setAuth(roles: List<String> = listOf("staff")) { setAuthFor(TEST_USER_ID, roles) }
    private fun setAuthFor(userId: java.util.UUID, roles: List<String> = listOf("staff")) {
        val jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("sub", userId.toString())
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
    lateinit var shareRepo: FileShareRepository

    @Autowired
    lateinit var service: FileSharingService

    private fun createUserInUds(email: String = "user-${UUID.randomUUID()}@example.com"): UUID {
        // Use the running UDS base URL from IntegrationTestBase
        val base = udsBaseUrl
        val req = mapOf(
            "fullName" to "Test User",
            "email" to email,
            "organization" to "ACME",
            "role" to "MANAGER",
            "department" to "R&D",
            "storageQuota" to 1000,
            "notes" to "n"
        )
        val client = java.net.http.HttpClient.newHttpClient()
        val body = java.net.http.HttpRequest.BodyPublishers.ofString(com.fasterxml.jackson.module.kotlin.jacksonObjectMapper().writeValueAsString(req))
        val httpReq = java.net.http.HttpRequest.newBuilder()
            .uri(java.net.URI.create("$base/api/v1/users"))
            .header("Content-Type", "application/json")
            .POST(body)
            .build()
        val resp = client.send(httpReq, java.net.http.HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() != 201) {
            throw IllegalStateException("UDS user create failed: ${resp.statusCode()} ${resp.body()}")
        }
        val node = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper().readTree(resp.body())
        return java.util.UUID.fromString(node.get("id").asText())
    }

    @Test
    fun `add, list, delete shares against real JPA`() {
        // Arrange: persist a file
        val file = fileRepo.save(FileEntity(ownerUserId = TEST_USER_ID))
        val userA = createUserInUds()

        // Act: add share
        val dto = service.addShare(file.id, userA, Permission.READ)

        // Assert persisted
        val shares = shareRepo.findByFile_Id(file.id)
        assertEquals(1, shares.size)
        assertEquals(dto.id, shares[0].id)
        assertEquals(userA, shares[0].userId)

        // Update existing share permission
        val updated = service.addShare(file.id, userA, Permission.WRITE)
        assertEquals(Permission.WRITE, updated.permission)

        // List via service
        val listed = service.listShares(file.id)
        assertEquals(1, listed.size)
        assertEquals(Permission.WRITE, listed[0].permission)

        // List by user (must authenticate as that user)
        setAuthFor(userA)
        val byUser = service.listSharedWith(userA)
        assertEquals(1, byUser.size)
        assertEquals(file.id, byUser[0].fileId)

        // Delete as owner
        setAuth()
        service.deleteShare(file.id, dto.id)
        assertTrue(shareRepo.findByFile_Id(file.id).isEmpty())
    }

    @Test
    fun `listShares throws for missing file`() {
        val missing = UUID.randomUUID()
        val ex = org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.FileNotFoundException> {
            service.listShares(missing)
        }
        assertTrue(ex.message!!.contains(missing.toString()))
    }

    @Test
    fun `addShare throws for missing file`() {
        val missingFile = UUID.randomUUID()
        val user = createUserInUds()
        val ex = org.junit.jupiter.api.assertThrows<com.example.demo.tus.exceptions.FileNotFoundException> {
            service.addShare(missingFile, user, Permission.READ)
        }
        assertTrue(ex.message!!.contains(missingFile.toString()))
    }

    @Test
    fun `addShare throws when user does not exist in UDS`() {
        val file = fileRepo.save(FileEntity(ownerUserId = TEST_USER_ID))
        val notExistingUser = UUID.randomUUID()
        val ex = org.junit.jupiter.api.assertThrows<IllegalArgumentException> {
            service.addShare(file.id, notExistingUser, Permission.READ)
        }
        assertTrue(ex.message!!.contains("Target user not found"))
    }

    @Test
    fun `deleteShare with wrong file id throws`() {
        val file = fileRepo.save(FileEntity(ownerUserId = TEST_USER_ID))
        val user = createUserInUds()
        val dto = service.addShare(file.id, user, Permission.READ)
        val wrongFile = UUID.randomUUID()
        val ex = org.junit.jupiter.api.assertThrows<IllegalArgumentException> {
            service.deleteShare(wrongFile, dto.id)
        }
        assertTrue(ex.message!!.contains("Share not found"))
    }

    @Test
    fun `listSharedWith for user with no shares returns empty`() {
        val user = createUserInUds("noshare@example.com")
        // Must be authenticated as the user to list their shares
        setAuthFor(user)
        val res = service.listSharedWith(user)
        assertTrue(res.isEmpty())
    }
}

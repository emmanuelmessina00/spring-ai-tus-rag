package com.example.demo.tus.controllers

import com.example.demo.support.IntegrationTestBase
import com.example.demo.tus.entities.FileEntity
import com.example.demo.tus.repositories.FileRepository
import com.fasterxml.jackson.databind.ObjectMapper
import org.hamcrest.Matchers.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*
import java.util.*

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FileControllerMockMvcTest : IntegrationTestBase() {

    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var fileRepo: FileRepository

    @Autowired
    lateinit var objectMapper: ObjectMapper

    private val base = "/api/v1/files"

    private val TEST_USER_ID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private fun auth(roles: List<String> = listOf("staff")) =
        org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt()
            .jwt { jwt ->
                jwt.claim("sub", TEST_USER_ID.toString())
                jwt.claim("realm_access", mapOf("roles" to roles))
            }
            .authorities(org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_staff"))

    private fun authFor(userId: UUID, roles: List<String> = listOf("staff")) =
        org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt()
            .jwt { jwt ->
                jwt.claim("sub", userId.toString())
                jwt.claim("realm_access", mapOf("roles" to roles))
            }
            .authorities(org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_staff"))

    @BeforeEach
    fun cleanDb() {
        fileRepo.deleteAll()
    }

    private fun createUserInUds(email: String = "mockmvc.user-${UUID.randomUUID()}@example.com"): UUID {
        val baseUrl = udsBaseUrl
        val req = mapOf(
            "fullName" to "MockMVC User",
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
            .uri(java.net.URI.create("$baseUrl/api/v1/users"))
            .header("Content-Type", "application/json")
            .POST(body)
            .build()
        val resp = client.send(httpReq, java.net.http.HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() != 201) {
            throw IllegalStateException("UDS user create failed: ${resp.statusCode()} ${resp.body()}")
        }
        val node = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper().readTree(resp.body())
        return UUID.fromString(node.get("id").asText())
    }

    @Test
    fun `GET file returns 404 when not found`() {
        mockMvc.perform(get("$base/{id}", UUID.randomUUID()).with(auth()))
            .andExpect(status().isNotFound)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.title", `is`("File not found")))
    }

    @Test
    fun `share endpoints work via MockMVC`() {
        val file = fileRepo.save(FileEntity(ownerUserId = TEST_USER_ID))
        val userId = createUserInUds()

        val createRes = mockMvc.perform(
            post("$base/{id}/shares", file.id).with(auth())
                .param("userId", userId.toString())
                .param("permission", "READ")
        )
            .andExpect(status().isOk)
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.fileId", `is`(file.id.toString())))
            .andExpect(jsonPath("$.userId", `is`(userId.toString())))
            .andExpect(jsonPath("$.permission", `is`("READ")))
            .andReturn()

        val createdShareId = objectMapper.readTree(createRes.response.contentAsString).get("id").asText()

        mockMvc.perform(get("$base/{id}/shares", file.id).with(auth()))
            .andExpect(status().isOk)
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$", hasSize<Any>(1)))
            .andExpect(jsonPath("$[0].id", `is`(createdShareId)))

        mockMvc.perform(
            post("$base/{id}/shares", file.id).with(auth())
                .param("userId", userId.toString())
                .param("permission", "WRITE")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.permission", `is`("WRITE")))

        mockMvc.perform(delete("$base/{id}/shares/{shareId}", file.id, UUID.fromString(createdShareId)).with(auth()))
            .andExpect(status().isNoContent)

        mockMvc.perform(get("$base/{id}/shares", file.id).with(auth()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$", hasSize<Any>(0)))
    }

    @Test
    fun `invalid UUID in path yields 400`() {
        mockMvc.perform(get("$base/shared-with/not-a-uuid").with(auth()))
            .andExpect(status().isBadRequest)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.title", `is`("Invalid parameter")))
    }

    @Test
    fun `list shares for missing file returns 404`() {
        mockMvc.perform(get("$base/{id}/shares", UUID.randomUUID()).with(auth()))
            .andExpect(status().isNotFound)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `list shared-with valid user returns empty array`() {
        val user = UUID.randomUUID()
        mockMvc.perform(get("$base/shared-with/{userId}", user).with(authFor(user)))
            .andExpect(status().isOk)
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$", `is`(empty<List<Any>>())))
    }

    @Test
    fun `download current content returns 404 when no version`() {
        val file = fileRepo.save(FileEntity(ownerUserId = TEST_USER_ID))
        mockMvc.perform(get("$base/{id}/content", file.id).with(auth()))
            .andExpect(status().isNotFound)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `download specific version returns 404 when version missing`() {
        val file = fileRepo.save(FileEntity(ownerUserId = TEST_USER_ID))
        mockMvc.perform(get("$base/{id}/versions/{v}/content", file.id, 99).with(auth()))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `init new version upload returns 201 and headers`() {
        val file = fileRepo.save(FileEntity(ownerUserId = TEST_USER_ID))
        val res = mockMvc.perform(
            post("$base/{id}/versions", file.id).with(auth())
                .header("Tus-Resumable", "1.0.0")
                .header("Upload-Length", "0")
        )
            .andExpect(status().isCreated)
            .andExpect(header().exists("Location"))
            .andExpect(header().string("Tus-Resumable", "1.0.0"))
            .andReturn()
        val loc = res.response.getHeader("Location")!!
        assert(loc.contains("/uploads/"))
    }

    @Test
    fun `create share with invalid permission enum yields 400`() {
        val file = fileRepo.save(FileEntity(ownerUserId = TEST_USER_ID))
        mockMvc.perform(
            post("$base/{id}/shares", file.id).with(auth())
                .param("userId", UUID.randomUUID().toString())
                .param("permission", "EXECUTE")
        )
            .andExpect(status().isBadRequest)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }
}

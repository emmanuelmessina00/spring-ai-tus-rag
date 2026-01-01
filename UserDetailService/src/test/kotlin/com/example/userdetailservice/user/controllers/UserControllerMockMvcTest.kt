package com.example.userdetailservice.user.controllers

import com.example.userdetailservice.support.IntegrationTestBase
import com.example.userdetailservice.user.dto.UserRequest
import com.example.userdetailservice.user.entities.Role
import com.example.userdetailservice.user.repositories.UserRepository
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
class UserControllerMockMvcTest : IntegrationTestBase() {

    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Autowired
    lateinit var userRepository: UserRepository

    private val base = "/api/v1/users"

    @BeforeEach
    fun cleanDb() {
        userRepository.deleteAll()
    }

    private fun req(email: String) = UserRequest(
        fullName = "John Doe",
        email = email,
        organization = "ACME",
        role = Role.MANAGER,
        department = "R&D",
        storageQuota = 1000,
        notes = "n"
    )

    @Test
    fun `GET list returns empty page initially`() {
        mockMvc.perform(get(base))
            .andExpect(status().isOk)
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.content", `is`(empty<List<Any>>())))
            .andExpect(jsonPath("$.page", `is`(0)))
            .andExpect(jsonPath("$.size", `is`(20)))
    }

    @Test
    fun `POST create validates payload and returns 400 on invalid`() {
        val invalid = mapOf(
            // missing fullName and organization, invalid email
            "email" to "not-an-email",
            "role" to "MANAGER"
        )
        mockMvc.perform(
            post(base)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(invalid))
        )
            .andExpect(status().isBadRequest)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `full CRUD via MockMVC with conflicts and errors`() {
        // CREATE
        val createJson = objectMapper.writeValueAsBytes(req("john@example.com"))
        val createResult = mockMvc.perform(
            post(base)
                .contentType(MediaType.APPLICATION_JSON)
                .content(createJson)
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.email", `is`("john@example.com")))
            .andReturn()

        val createdBody = createResult.response.contentAsString
        val createdId = objectMapper.readTree(createdBody).get("id").asText()

        // GET
        mockMvc.perform(get("$base/$createdId"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id", `is`(createdId)))
            .andExpect(jsonPath("$.email", `is`("john@example.com")))

        // LIST with pagination
        mockMvc.perform(get(base).param("page", "0").param("size", "1"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.size", `is`(1)))
            .andExpect(jsonPath("$.content", hasSize<Any>(1)))

        // UPDATE (email is IAM-managed and not changed by this API)
        val updateJson = objectMapper.writeValueAsBytes(req("john.new@example.com"))
        mockMvc.perform(put("$base/$createdId").contentType(MediaType.APPLICATION_JSON).content(updateJson))
            .andExpect(status().isOk)
            // Email must remain unchanged
            .andExpect(jsonPath("$.email", `is`("john@example.com")))

        // CREATE another to trigger potential conflict (should not affect PUT semantics)
        mockMvc.perform(
            post(base)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(req("conflict@example.com")))
        )
            .andExpect(status().isCreated)

        // UPDATE with duplicate email in body should still succeed and keep original email
        mockMvc.perform(put("$base/$createdId").contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(req("conflict@example.com"))))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.email", `is`("john@example.com")))

        // DELETE
        mockMvc.perform(delete("$base/$createdId"))
            .andExpect(status().isNoContent)

        // GET after delete -> 404
        mockMvc.perform(get("$base/$createdId"))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `GET with invalid UUID returns 400`() {
        mockMvc.perform(get("$base/not-a-uuid"))
            .andExpect(status().isBadRequest)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.title", `is`("Invalid parameter")))
    }
    @Test
    fun `POST create duplicate email returns 409`() {
        val payload = objectMapper.writeValueAsBytes(req("dup.mockmvc@example.com"))
        mockMvc.perform(post(base).contentType(MediaType.APPLICATION_JSON).content(payload))
            .andExpect(status().isCreated)
        mockMvc.perform(post(base).contentType(MediaType.APPLICATION_JSON).content(payload))
            .andExpect(status().isConflict)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `DELETE missing user returns 404`() {
        mockMvc.perform(delete("$base/{id}", UUID.randomUUID()))
            .andExpect(status().isNotFound)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `PUT update with invalid body returns 400`() {
        // First create a valid user to have an id
        val created = mockMvc.perform(
            post(base)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(req("upd.mockmvc@example.com")))
        ).andReturn()
        val id = objectMapper.readTree(created.response.contentAsString).get("id").asText()
        // Now send invalid update (missing required fields, invalid email)
        val invalid = mapOf("email" to "not-an-email")
        mockMvc.perform(
            put("$base/$id")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(invalid))
        )
            .andExpect(status().isBadRequest)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }
}

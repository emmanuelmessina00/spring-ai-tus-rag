package com.example.demo.tus.controllers

import com.example.demo.support.IntegrationTestBase
import com.example.demo.tus.TusConstants
import org.hamcrest.Matchers.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UploadControllerMockMvcTest : IntegrationTestBase() {

    @Autowired
    lateinit var mockMvc: MockMvc

    private val TEST_USER_ID = java.util.UUID.fromString("00000000-0000-0000-0000-000000000001")
    private fun auth() = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt()
        .jwt { jwt ->
            jwt.claim("sub", TEST_USER_ID.toString())
            jwt.claim("realm_access", mapOf("roles" to listOf("staff")))
        }
        .authorities(org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_staff"))

    @Test
    fun `OPTIONS on uploads exposes TUS headers`() {
        mockMvc.perform(options("/api/v1/uploads").with(auth()))
            .andExpect(status().isNoContent)
            .andExpect(header().string(TusConstants.HEADER_TUS_VERSION, TusConstants.TUS_RESUMABLE_VERSION))
            .andExpect(header().string(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION))
            .andExpect(header().string(TusConstants.HEADER_TUS_EXTENSION, containsString("creation")))
            .andExpect(header().string(TusConstants.HEADER_TUS_MAX_SIZE, notNullValue()))
    }

    @Test
    fun `full flow create - head - patch invalid - delete`() {
        // CREATE
        val creation = mockMvc.perform(
            post("/api/v1/uploads").with(auth())
                .header(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
                .header(TusConstants.HEADER_UPLOAD_LENGTH, "5")
                .header(TusConstants.HEADER_UPLOAD_METADATA, "filename Zm9vLnR4dA==,contentType dGV4dC9wbGFpbg==")
        )
            .andExpect(status().isCreated)
            .andExpect(header().exists("Location"))
            .andExpect(header().string(TusConstants.HEADER_UPLOAD_OFFSET, "0"))
            .andReturn()

        val location = creation.response.getHeader("Location")!!
        val id = location.substringAfterLast('/')

        // HEAD
        mockMvc.perform(
            head("/api/v1/uploads/{id}", id).with(auth())
                .header(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
        )
            .andExpect(status().isOk)
            .andExpect(header().string(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION))
            .andExpect(header().string(TusConstants.HEADER_UPLOAD_OFFSET, "0"))
            .andExpect(header().exists(TusConstants.HEADER_UPLOAD_LENGTH))

        // PATCH with wrong content-type -> 415
        mockMvc.perform(
            patch("/api/v1/uploads/{id}", id).with(auth())
                .header(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
                .header(TusConstants.HEADER_UPLOAD_OFFSET, "0")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")
        )
            .andExpect(status().isUnsupportedMediaType)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))

        // DELETE terminate
        mockMvc.perform(
            delete("/api/v1/uploads/{id}", id).with(auth())
                .header(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
        )
            .andExpect(status().isNoContent)
            .andExpect(header().string(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION))
    }
    @Test
    fun `POST create missing Tus-Resumable returns 412`() {
        mockMvc.perform(
            post("/api/v1/uploads").with(auth())
                .header(TusConstants.HEADER_UPLOAD_LENGTH, "1")
        )
            .andExpect(status().isPreconditionFailed)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `POST create with both Upload-Length and Upload-Defer-Length returns 400`() {
        mockMvc.perform(
            post("/api/v1/uploads").with(auth())
                .header(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
                .header(TusConstants.HEADER_UPLOAD_LENGTH, "10")
                .header(TusConstants.HEADER_UPLOAD_DEFER_LENGTH, "1")
        )
            .andExpect(status().isBadRequest)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `HEAD unknown upload returns 404`() {
        mockMvc.perform(
            head("/api/v1/uploads/{id}", java.util.UUID.randomUUID()).with(auth())
                .header(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
        )
            .andExpect(status().isNotFound)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `PATCH unknown upload returns 404`() {
        mockMvc.perform(
            patch("/api/v1/uploads/{id}", java.util.UUID.randomUUID()).with(auth())
                .header(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
                .header(TusConstants.HEADER_UPLOAD_OFFSET, "0")
                .contentType(MediaType.parseMediaType("application/offset+octet-stream"))
                .content("abc".toByteArray())
        )
            .andExpect(status().isNotFound)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `DELETE unknown upload returns 404`() {
        mockMvc.perform(
            delete("/api/v1/uploads/{id}", java.util.UUID.randomUUID()).with(auth())
                .header(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
        )
            .andExpect(status().isNotFound)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `POST final concat with invalid part UUID returns 400`() {
        val partsSpec = "final; http://localhost/api/v1/uploads/not-a-uuid"
        mockMvc.perform(
            post("/api/v1/uploads").with(auth())
                .header(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
                .header(TusConstants.HEADER_UPLOAD_CONCAT, partsSpec)
        )
            .andExpect(status().isBadRequest)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `POST partial with defer-length present returns 400`() {
        mockMvc.perform(
            post("/api/v1/uploads").with(auth())
                .header(TusConstants.HEADER_TUS_RESUMABLE, TusConstants.TUS_RESUMABLE_VERSION)
                .header(TusConstants.HEADER_UPLOAD_CONCAT, "partial")
                .header(TusConstants.HEADER_UPLOAD_DEFER_LENGTH, "1")
                .header(TusConstants.HEADER_UPLOAD_LENGTH, "1")
        )
            .andExpect(status().isBadRequest)
            .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
    }
}

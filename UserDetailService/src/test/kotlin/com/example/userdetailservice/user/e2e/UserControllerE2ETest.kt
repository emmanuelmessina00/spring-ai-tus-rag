
package com.example.userdetailservice.user.e2e

import com.example.userdetailservice.support.IntegrationTestBase
import com.example.userdetailservice.user.dto.PageResponse
import com.example.userdetailservice.user.dto.UserRequest
import com.example.userdetailservice.user.dto.UserResponse
import com.example.userdetailservice.user.entities.Role
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.client.TestRestTemplate
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.http.*
import java.util.*

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@org.springframework.test.context.ActiveProfiles("test")
class UserControllerE2ETest : IntegrationTestBase() {

    @LocalServerPort
    private var port: Int = 0

    @Autowired
    lateinit var rest: TestRestTemplate

    private fun baseUrl(path: String = "") = "http://localhost:$port/api/v1/users$path"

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
    fun `full CRUD flow with errors`() {
        // CREATE
        val createResp = rest.postForEntity(baseUrl(), req("john@example.com"), UserResponse::class.java)
        assertEquals(HttpStatus.CREATED, createResp.statusCode)
        val created = createResp.body!!
        assertNotNull(created.id)
        val id = created.id

        // GET
        val getResp = rest.getForEntity(baseUrl("/$id"), UserResponse::class.java)
        assertEquals(HttpStatus.OK, getResp.statusCode)
        assertEquals("john@example.com", getResp.body!!.email)

        // LIST page=0 size=1
        val listResp = rest.exchange(
            baseUrl("?page=0&size=1"),
            HttpMethod.GET,
            null,
            object : org.springframework.core.ParameterizedTypeReference<PageResponse<UserResponse>>() {}
        )
        assertEquals(HttpStatus.OK, listResp.statusCode)
        assertEquals(1, listResp.body!!.size)
        assertTrue(listResp.body!!.totalElements >= 1)

        // UPDATE (email is IAM-managed; remains unchanged)
        val updateReq = req("john.new@example.com")
        val updateEntity = HttpEntity(updateReq)
        val updateResp = rest.exchange(baseUrl("/$id"), HttpMethod.PUT, updateEntity, UserResponse::class.java)
        assertEquals(HttpStatus.OK, updateResp.statusCode)
        assertEquals("john@example.com", updateResp.body!!.email)
        
        // Creating another user should not affect PUT semantics; duplicate email in body is ignored by update
        val otherCreate = rest.postForEntity(baseUrl(), req("conflict@example.com"), UserResponse::class.java)
        assertEquals(HttpStatus.CREATED, otherCreate.statusCode)
        val conflictReq = req("conflict@example.com")
        val conflictEntity = HttpEntity(conflictReq)
        val conflictResp = rest.exchange(baseUrl("/$id"), HttpMethod.PUT, conflictEntity, UserResponse::class.java)
        assertEquals(HttpStatus.OK, conflictResp.statusCode)
        assertEquals("john@example.com", conflictResp.body!!.email)

        // DELETE
        val deleteResp = rest.exchange(baseUrl("/$id"), HttpMethod.DELETE, null, Void::class.java)
        assertEquals(HttpStatus.NO_CONTENT, deleteResp.statusCode)

        // GET 404 after delete
        val notFoundResp = rest.getForEntity(baseUrl("/$id"), String::class.java)
        assertEquals(HttpStatus.NOT_FOUND, notFoundResp.statusCode)
    }

    @Test
    fun `list returns empty page initially`() {
        val resp = rest.getForEntity(baseUrl(), String::class.java)
        assertEquals(HttpStatus.OK, resp.statusCode)
        // Basic sanity: content array present
        assertTrue(resp.body!!.contains("\"content\":"))
    }

    @Test
    fun `create invalid payload returns 400 with problem details`() {
        val headers = HttpHeaders().apply { contentType = MediaType.APPLICATION_JSON }
        val invalid = mapOf(
            // missing fullName and organization, invalid email
            "email" to "not-an-email",
            "role" to "MANAGER"
        )
        val entity = HttpEntity(invalid, headers)
        val resp = rest.postForEntity(baseUrl(), entity, String::class.java)
        assertEquals(HttpStatus.BAD_REQUEST, resp.statusCode)
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, resp.headers.contentType)
    }

    @Test
    fun `get with invalid UUID returns 400`() {
        val resp = rest.getForEntity(baseUrl("/not-a-uuid"), String::class.java)
        assertEquals(HttpStatus.BAD_REQUEST, resp.statusCode)
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, resp.headers.contentType)
    }

    @Test
    fun `create duplicate email returns 409`() {
        val first = rest.postForEntity(baseUrl(), req("dup.e2e@example.com"), UserResponse::class.java)
        assertEquals(HttpStatus.CREATED, first.statusCode)
        val second = rest.postForEntity(baseUrl(), req("dup.e2e@example.com"), String::class.java)
        assertEquals(HttpStatus.CONFLICT, second.statusCode)
    }

    @Test
    fun `delete missing user returns 404`() {
        val resp = rest.exchange(baseUrl("/${UUID.randomUUID()}"), HttpMethod.DELETE, null, String::class.java)
        assertEquals(HttpStatus.NOT_FOUND, resp.statusCode)
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, resp.headers.contentType)
    }

    @Test
    fun `update with invalid body returns 400`() {
        // create
        val created = rest.postForEntity(baseUrl(), req("upd.e2e@example.com"), UserResponse::class.java)
        val id = created.body!!.id
        // invalid update
        val headers = HttpHeaders().apply { contentType = MediaType.APPLICATION_JSON }
        val invalid = mapOf("email" to "bad")
        val resp = rest.exchange(baseUrl("/$id"), HttpMethod.PUT, HttpEntity(invalid, headers), String::class.java)
        assertEquals(HttpStatus.BAD_REQUEST, resp.statusCode)
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, resp.headers.contentType)
    }

    @Test
    fun `pagination with size 1 returns one element per page`() {
        // seed at least 3 users with unique emails
        rest.postForEntity(baseUrl(), req("p1.e2e@example.com"), UserResponse::class.java)
        rest.postForEntity(baseUrl(), req("p2.e2e@example.com"), UserResponse::class.java)
        rest.postForEntity(baseUrl(), req("p3.e2e@example.com"), UserResponse::class.java)

        val p0 = rest.exchange(
            baseUrl("?page=0&size=1"), HttpMethod.GET, null,
            object : org.springframework.core.ParameterizedTypeReference<PageResponse<UserResponse>>() {}
        )
        val p1 = rest.exchange(
            baseUrl("?page=1&size=1"), HttpMethod.GET, null,
            object : org.springframework.core.ParameterizedTypeReference<PageResponse<UserResponse>>() {}
        )
        assertEquals(HttpStatus.OK, p0.statusCode)
        assertEquals(HttpStatus.OK, p1.statusCode)
        assertEquals(1, p0.body!!.content.size)
        assertEquals(1, p1.body!!.content.size)
    }
}

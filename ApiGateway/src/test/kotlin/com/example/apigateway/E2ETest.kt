package com.example.apigateway

import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.client.TestRestTemplate
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import java.net.URI
import java.util.UUID


/*
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class E2ETest : IntegrationTestBase() {

    companion object {
        // Local copy of TUS constants to avoid cross-module test dependency
        const val TUS_RESUMABLE_VERSION = "1.0.0"
        const val HEADER_TUS_VERSION = "Tus-Version"
        const val HEADER_TUS_RESUMABLE = "Tus-Resumable"
        const val HEADER_TUS_EXTENSION = "Tus-Extension"
        const val HEADER_TUS_MAX_SIZE = "Tus-Max-Size"
        const val HEADER_UPLOAD_OFFSET = "Upload-Offset"
        const val HEADER_UPLOAD_LENGTH = "Upload-Length"
        const val HEADER_UPLOAD_DEFER_LENGTH = "Upload-Defer-Length"
        const val HEADER_UPLOAD_CHECKSUM = "Upload-Checksum"
        const val HEADER_UPLOAD_CONCAT = "Upload-Concat"
        const val HEADER_UPLOAD_METADATA = "Upload-Metadata"
    }

    @LocalServerPort
    private var port: Int = 0

    @Autowired
    lateinit var rest: TestRestTemplate

    private fun baseUrl(path: String = "") = "http://localhost:$port$path"

    private fun obtainToken(username: String = "john", password: String = "john"): String {
        // ROPC against Keycloak public-test-client
        val form = listOf(
            "grant_type" to "password",
            "client_id" to "public-test-client",
            "username" to username,
            "password" to password
        ).joinToString("&") { it.first + "=" + java.net.URLEncoder.encode(it.second, Charsets.UTF_8) }
        val req = java.net.http.HttpRequest.newBuilder()
            .uri(URI.create(keycloakTokenUrl))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofString(form))
            .build()
        val resp = java.net.http.HttpClient.newHttpClient().send(req, java.net.http.HttpResponse.BodyHandlers.ofString())
        require(resp.statusCode() == 200) { "Token request failed: ${resp.statusCode()} ${resp.body()}" }
        val json = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper().readTree(resp.body())
        return json.get("access_token").asText()
    }

    private fun authHeaders(token: String) = HttpHeaders().apply { setBearerAuth(token) }

    private fun tusHeaders(token: String, block: HttpHeaders.() -> Unit = {}): HttpHeaders = HttpHeaders().apply {
        setBearerAuth(token)
        add(HEADER_TUS_RESUMABLE, TUS_RESUMABLE_VERSION)
        block()
    }


    private fun latestMyFileId(token: String): UUID {
        val resp = rest.exchange(
            baseUrl("/api/v1/files/mine"),
            HttpMethod.GET,
            HttpEntity<Void>(authHeaders(token)),
            String::class.java
        )
        Assertions.assertEquals(HttpStatus.OK, resp.statusCode)
        val arr = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper().readTree(resp.body)
        Assertions.assertTrue(arr.isArray && arr.size() > 0, "Expected at least one file in list")
        val last = arr.get(arr.size() - 1)
        return UUID.fromString(last.get("id").asText())
    }

    @Test
    fun `e2e happy path upload-download-share`() {
        val token = obtainToken("john", "john")
        // 1) Create a TUS upload (2 bytes)
        val metadata = "filename Zmlyc3QudHh0,contentType dGV4dC9wbGFpbg==" // filename first.txt
        val headers = tusHeaders(token) {
            add(HEADER_UPLOAD_LENGTH, "2")
            add(HEADER_UPLOAD_METADATA, metadata)
        }
        val createEntity = HttpEntity(ByteArray(0), headers)
        val createResp = rest.postForEntity(baseUrl("/api/v1/uploads"), createEntity, Void::class.java)
        Assertions.assertEquals(HttpStatus.CREATED, createResp.statusCode)
        val uploadUrl = createResp.headers.location!!.toString()

        // 2) Append two bytes with PATCH
        val patchHeaders = tusHeaders(token) {
            add(HEADER_UPLOAD_OFFSET, "0")
            contentType = MediaType.parseMediaType("application/offset+octet-stream")
        }
        val patchEntity = HttpEntity("OK".toByteArray(), patchHeaders)
        val patchResp = rest.exchange(uploadUrl, HttpMethod.PATCH, patchEntity, Void::class.java)
        Assertions.assertEquals(HttpStatus.NO_CONTENT, patchResp.statusCode)
        Assertions.assertEquals("2", patchResp.headers.getFirst(HEADER_UPLOAD_OFFSET))

        // 3) Locate the created file via REST through gateway
        val fileId = latestMyFileId(token)

        // 4) GET file details via REST
        val fileResp = rest.exchange(baseUrl("/api/v1/files/$fileId"), HttpMethod.GET, HttpEntity<Void>(authHeaders(token)), String::class.java)
        Assertions.assertEquals(HttpStatus.OK, fileResp.statusCode)
        Assertions.assertTrue(fileResp.body!!.contains("\"id\":\"$fileId\""))

        // 5) Download current content
        val downloadResp = rest.exchange(baseUrl("/api/v1/files/$fileId/content"), HttpMethod.GET, HttpEntity<Void>(authHeaders(token)), ByteArray::class.java)
        Assertions.assertEquals(HttpStatus.OK, downloadResp.statusCode)
        Assertions.assertEquals(2, downloadResp.body!!.size)
        Assertions.assertEquals("OK", String(downloadResp.body!!))

        // 6) List shares (skip creation to avoid coupling with UDS user provisioning)
        val listShares = rest.exchange(baseUrl("/api/v1/files/$fileId/shares"), HttpMethod.GET, HttpEntity<Void>(authHeaders(token)), String::class.java)
        Assertions.assertEquals(HttpStatus.OK, listShares.statusCode)
        // Should be an array (possibly empty)
        Assertions.assertTrue(listShares.body!!.trim().startsWith("["))
    }

    @Test
    fun `e2e new version flow`() {
        val token = obtainToken("john", "john")
        // Seed initial file via a first upload
        val metadata = "filename YS50eHQ=,contentType dGV4dC9wbGFpbg==" // filename a.txt
        val headers = tusHeaders(token) {
            add(HEADER_UPLOAD_LENGTH, "1")
            add(HEADER_UPLOAD_METADATA, metadata)
        }
        val create = rest.postForEntity(baseUrl("/api/v1/uploads"), HttpEntity(ByteArray(0), headers), Void::class.java)
        Assertions.assertEquals(HttpStatus.CREATED, create.statusCode)
        val u1 = create.headers.location!!.toString()
        val p1h = tusHeaders(token) {
            add(HEADER_UPLOAD_OFFSET, "0")
            contentType = MediaType.parseMediaType("application/offset+octet-stream")
        }
        rest.exchange(u1, HttpMethod.PATCH, HttpEntity("X".toByteArray(), p1h), Void::class.java)

        // Locate file via listing
        val fileId = latestMyFileId(token)

        // Start a new version upload via Files API
        val vHeaders = tusHeaders(token) {
            add(HEADER_UPLOAD_LENGTH, "3")
            add(HEADER_UPLOAD_METADATA, "filename Yi50eHQ=,contentType dGV4dC9wbGFpbg==") // b.txt
        }
        val initResp = rest.exchange(baseUrl("/api/v1/files/$fileId/versions"), HttpMethod.POST, HttpEntity(ByteArray(0), vHeaders), Void::class.java)
        Assertions.assertEquals(HttpStatus.CREATED, initResp.statusCode)
        val verUploadUrl = initResp.headers.location!!.toString()

        // PATCH full contents for version 2
        val vPatchHeaders = tusHeaders(token) {
            add(HEADER_UPLOAD_OFFSET, "0")
            contentType = MediaType.parseMediaType("application/offset+octet-stream")
        }
        val vPatch = rest.exchange(verUploadUrl, HttpMethod.PATCH, HttpEntity("XYZ".toByteArray(), vPatchHeaders), Void::class.java)
        Assertions.assertEquals(HttpStatus.NO_CONTENT, vPatch.statusCode)

        // Verify file now reports totalVersions >= 2 and current updated
        val fileDto = rest.exchange(baseUrl("/api/v1/files/$fileId"), HttpMethod.GET, HttpEntity<Void>(authHeaders(token)), String::class.java)
        Assertions.assertEquals(HttpStatus.OK, fileDto.statusCode)
        val json = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper().readTree(fileDto.body)
        Assertions.assertTrue(json.get("totalVersions").asInt() >= 2)
        Assertions.assertEquals("b.txt", json.get("currentVersion").get("filename").asText())
    }

    @Test
    fun `OPTIONS uploads returns TUS headers`() {
        val token = obtainToken("john", "john")
        val resp = rest.exchange(baseUrl("/api/v1/uploads"), HttpMethod.OPTIONS, HttpEntity<Void>(authHeaders(token)), Void::class.java)
        Assertions.assertEquals(HttpStatus.NO_CONTENT, resp.statusCode)
        Assertions.assertEquals(
            TUS_RESUMABLE_VERSION,
            resp.headers.getFirst(HEADER_TUS_VERSION)
        )
        Assertions.assertEquals(
            TUS_RESUMABLE_VERSION,
            resp.headers.getFirst(HEADER_TUS_RESUMABLE)
        )
        Assertions.assertNotNull(resp.headers.getFirst(HEADER_TUS_EXTENSION))
        Assertions.assertNotNull(resp.headers.getFirst(HEADER_TUS_MAX_SIZE))
    }

    @Test
    fun `POST create without Tus-Resumable returns 412`() {
        val token = obtainToken("john", "john")
        val headers = HttpHeaders().apply {
            setBearerAuth(token)
            add(HEADER_UPLOAD_LENGTH, "1")
        }
        val resp = rest.postForEntity(baseUrl("/api/v1/uploads"), HttpEntity(ByteArray(0), headers), String::class.java)
        Assertions.assertEquals(HttpStatus.PRECONDITION_FAILED, resp.statusCode)
        Assertions.assertEquals(MediaType.APPLICATION_PROBLEM_JSON, resp.headers.contentType)
    }

    @Test
    fun `HEAD unknown upload returns 404`() {
        val token = obtainToken("john", "john")
        val headers = HttpHeaders().apply {
            setBearerAuth(token)
            add(HEADER_TUS_RESUMABLE, TUS_RESUMABLE_VERSION)
        }
        val entity = HttpEntity<Void>(headers)
        val resp = rest.exchange(baseUrl("/api/v1/uploads/${UUID.randomUUID()}"), HttpMethod.HEAD, entity, Void::class.java)
        Assertions.assertEquals(HttpStatus.NOT_FOUND, resp.statusCode)
    }

    @Test
    fun `final concatenation end-to-end`() {
        val token = obtainToken("john", "john")
        // Create partial 1 with body
        val p1h = tusHeaders(token) {
            add(HEADER_UPLOAD_LENGTH, "2")
            add(HEADER_UPLOAD_CONCAT, "partial")
            contentType = MediaType.parseMediaType("application/offset+octet-stream")
        }
        val p1 = rest.postForEntity(baseUrl("/api/v1/uploads"), HttpEntity("AA".toByteArray(), p1h), Void::class.java)
        Assertions.assertEquals(HttpStatus.CREATED, p1.statusCode)
        val p1Url = p1.headers.location!!.toString()

        // Create partial 2 with body
        val p2h = tusHeaders(token) {
            add(HEADER_UPLOAD_LENGTH, "3")
            add(HEADER_UPLOAD_CONCAT, "partial")
            contentType = MediaType.parseMediaType("application/offset+octet-stream")
        }
        val p2 = rest.postForEntity(baseUrl("/api/v1/uploads"), HttpEntity("BBB".toByteArray(), p2h), Void::class.java)
        Assertions.assertEquals(HttpStatus.CREATED, p2.statusCode)
        val p2Url = p2.headers.location!!.toString()

        // Final concatenation
        val meta = "filename ZmluYWwuYmlu,contentType YXBwbGljYXRpb24vb2N0ZXQtc3RyZWFt"
        val finalHeaders = tusHeaders(token) {
            add(HEADER_UPLOAD_METADATA, meta)
            add(HEADER_UPLOAD_CONCAT, "final; $p1Url $p2Url")
        }
        val finalResp = rest.postForEntity(baseUrl("/api/v1/uploads"), HttpEntity<Void>(finalHeaders), Void::class.java)
        Assertions.assertEquals(HttpStatus.CREATED, finalResp.statusCode)
        Assertions.assertEquals("5", finalResp.headers.getFirst(HEADER_UPLOAD_OFFSET))
    }

    @Test
    fun `delete file via REST removes it`() {
        val token = obtainToken("john", "john")
        // Seed a small upload and complete
        val headers = tusHeaders(token) {
            add(HEADER_UPLOAD_LENGTH, "2")
            add(HEADER_UPLOAD_METADATA, "filename Zm8udHh0,contentType dGV4dC9wbGFpbg==")
        }
        val created = rest.postForEntity(baseUrl("/api/v1/uploads"), HttpEntity(ByteArray(0), headers), Void::class.java)
        val loc = created.headers.location!!.toString()
        val ph = tusHeaders(token) {
            add(HEADER_UPLOAD_OFFSET, "0")
            contentType = MediaType.parseMediaType("application/offset+octet-stream")
        }
        rest.exchange(loc, HttpMethod.PATCH, HttpEntity("OK".toByteArray(), ph), Void::class.java)
        val fileId = latestMyFileId(token)
        val del = rest.exchange(baseUrl("/api/v1/files/$fileId"), HttpMethod.DELETE, HttpEntity<Void>(authHeaders(token)), Void::class.java)
        Assertions.assertEquals(HttpStatus.NO_CONTENT, del.statusCode)
        val getAfter = rest.exchange(baseUrl("/api/v1/files/$fileId"), HttpMethod.GET, HttpEntity<Void>(authHeaders(token)), String::class.java)
        Assertions.assertEquals(HttpStatus.NOT_FOUND, getAfter.statusCode)
    }

    @Test
    fun `list shared-with invalid UUID returns 400`() {
        val token = obtainToken("john", "john")
        val resp = rest.exchange(baseUrl("/api/v1/files/shared-with/not-a-uuid"), HttpMethod.GET, HttpEntity<Void>(authHeaders(token)), String::class.java)
        Assertions.assertEquals(HttpStatus.BAD_REQUEST, resp.statusCode)
        Assertions.assertEquals(MediaType.APPLICATION_PROBLEM_JSON, resp.headers.contentType)
    }

    @Test
    fun `deferred length HEAD shows Upload-Defer-Length header`() {
        val token = obtainToken("john", "john")
        val headers = tusHeaders(token) {
            add(HEADER_UPLOAD_DEFER_LENGTH, "1")
        }
        val created = rest.postForEntity(baseUrl("/api/v1/uploads"), HttpEntity(ByteArray(0), headers), Void::class.java)
        Assertions.assertEquals(HttpStatus.CREATED, created.statusCode)
        val loc = created.headers.location!!.toString()
        val h = HttpHeaders().apply {
            setBearerAuth(token)
            add(HEADER_TUS_RESUMABLE, TUS_RESUMABLE_VERSION)
        }
        val head = rest.exchange(loc, HttpMethod.HEAD, HttpEntity<Void>(h), Void::class.java)
        Assertions.assertEquals(HttpStatus.OK, head.statusCode)
        Assertions.assertEquals("1", head.headers.getFirst(HEADER_UPLOAD_DEFER_LENGTH))
    }

    @Test
    fun `protected route without token returns 401 in test profile`() {
        val resp = rest.getForEntity(baseUrl("/api/v1/files/mine"), String::class.java)
        Assertions.assertEquals(HttpStatus.UNAUTHORIZED, resp.statusCode)
    }

    @Test
    fun `manager cannot finalize personal parts owned by another user`() {
        // Bob (staff) creates two partial uploads (personal scope by default)
        val bobToken = obtainToken("bob", "bob")
        val h1 = tusHeaders(bobToken) { add("Upload-Length", "1"); add("Upload-Concat", "partial") }
        val p1 = rest.postForEntity(baseUrl("/api/v1/uploads"), HttpEntity(ByteArray(0), h1), Void::class.java)
        Assertions.assertEquals(HttpStatus.CREATED, p1.statusCode)
        val p1Url = p1.headers.location!!.toString()
        val ph = tusHeaders(bobToken) { add("Upload-Offset", "0"); contentType = MediaType.parseMediaType("application/offset+octet-stream") }
        val pr1 = rest.exchange(p1Url, HttpMethod.PATCH, HttpEntity("A".toByteArray(), ph), Void::class.java)
        Assertions.assertEquals(HttpStatus.NO_CONTENT, pr1.statusCode)

        val h2 = tusHeaders(bobToken) { add("Upload-Length", "1"); add("Upload-Concat", "partial") }
        val p2 = rest.postForEntity(baseUrl("/api/v1/uploads"), HttpEntity(ByteArray(0), h2), Void::class.java)
        Assertions.assertEquals(HttpStatus.CREATED, p2.statusCode)
        val p2Url = p2.headers.location!!.toString()
        val pr2 = rest.exchange(p2Url, HttpMethod.PATCH, HttpEntity("B".toByteArray(), ph), Void::class.java)
        Assertions.assertEquals(HttpStatus.NO_CONTENT, pr2.statusCode)

        // Mary (manager) attempts to create a final upload referencing Bob's parts → should be forbidden for personal files
        val maryToken = obtainToken("mary", "mary")
        val finHeaders = tusHeaders(maryToken) {
            add("Upload-Metadata", "filename IG90aGVycy50eHQ=,contentType dGV4dC9wbGFpbg==")
            add("Upload-Concat", "final; $p1Url $p2Url")
        }
        val finalResp = rest.postForEntity(baseUrl("/api/v1/uploads"), HttpEntity<Void>(finHeaders), String::class.java)
        // In some environments upstream may map AccessDenied differently; assert 4xx with preference for 403
        val sc = finalResp.statusCode
        if (sc != HttpStatus.FORBIDDEN) {
            System.out.println("[DEBUG_LOG] finalize parts response status=" + sc + " body=" + finalResp.body)
        }
        Assertions.assertEquals(HttpStatus.FORBIDDEN, finalResp.statusCode)
    }

    @Test
    fun `staff can create and read own personal file`() {
        val bobToken = obtainToken("bob", "bob")
        val headers = tusHeaders(bobToken) {
            add("Upload-Length", "2")
            add("Upload-Metadata", "filename Ym9iLnR4dA==,contentType dGV4dC9wbGFpbg==")
        }
        val created = rest.postForEntity(baseUrl("/api/v1/uploads"), HttpEntity(ByteArray(0), headers), Void::class.java)
        Assertions.assertEquals(HttpStatus.CREATED, created.statusCode)
        val loc = created.headers.location!!.toString()
        val ph = tusHeaders(bobToken) { add("Upload-Offset", "0"); contentType = MediaType.parseMediaType("application/offset+octet-stream") }
        val patch = rest.exchange(loc, HttpMethod.PATCH, HttpEntity("OK".toByteArray(), ph), Void::class.java)
        Assertions.assertEquals(HttpStatus.NO_CONTENT, patch.statusCode)

        // List "mine" and ensure at least one entry
        val list = rest.exchange(baseUrl("/api/v1/files/mine"), HttpMethod.GET, HttpEntity<Void>(authHeaders(bobToken)), String::class.java)
        Assertions.assertEquals(HttpStatus.OK, list.statusCode)
        val arr = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper().readTree(list.body)
        Assertions.assertTrue(arr.isArray)
        Assertions.assertTrue(arr.size() > 0)

        // Fetch last file details
        val lastId = UUID.fromString(arr.get(arr.size() - 1).get("id").asText())
        val details = rest.exchange(baseUrl("/api/v1/files/$lastId"), HttpMethod.GET, HttpEntity<Void>(authHeaders(bobToken)), String::class.java)
        Assertions.assertEquals(HttpStatus.OK, details.statusCode)
        Assertions.assertTrue(details.body!!.contains("\"id\":\"$lastId\""))
    }

}
*/

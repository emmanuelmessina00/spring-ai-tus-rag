package com.example.demo.user.client

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.boot.web.client.RestTemplateBuilder
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.ExpectedCount
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.DefaultResponseCreator
import org.springframework.test.web.client.response.MockRestResponseCreators
import org.springframework.web.client.DefaultResponseErrorHandler
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestTemplate
import java.util.UUID

class RestUserDetailClientTest {

    private fun client(baseUrl: String = "http://example.com"): Pair<RestUserDetailClient, RestTemplate> {
        val c = RestUserDetailClient(RestTemplateBuilder(), baseUrl)
        // Access the private RestTemplate via reflection so we can bind MockRestServiceServer
        val f = RestUserDetailClient::class.java.getDeclaredField("restTemplate").apply { isAccessible = true }
        val rt = f.get(c) as RestTemplate
        return c to rt
    }

    private fun DefaultResponseCreator.json(): DefaultResponseCreator = this.contentType(MediaType.APPLICATION_JSON)

    @Test
    fun `exists returns true on 200 OK`() {
        val (client, rt) = client()
        val server = MockRestServiceServer.bindTo(rt).build()
        val id = UUID.randomUUID()
        val url = "http://example.com/api/v1/users/$id"
        server.expect(ExpectedCount.once(), requestTo(url))
            .andRespond(MockRestResponseCreators.withStatus(HttpStatus.OK).json().body("{}"))

        val res = client.exists(id)
        assertTrue(res)
        server.verify()
    }

    @Test
    fun `exists returns false on 204 No Content`() {
        val (client, rt) = client()
        val server = MockRestServiceServer.bindTo(rt).build()
        val id = UUID.randomUUID()
        val url = "http://example.com/api/v1/users/$id"
        server.expect(requestTo(url))
            .andRespond(MockRestResponseCreators.withStatus(HttpStatus.NO_CONTENT))

        val res = client.exists(id)
        assertFalse(res)
        server.verify()
    }

    @Test
    fun `exists returns false on 404 Not Found when RestTemplate throws`() {
        val (client, rt) = client()
        // Replace error handler to default so 404 triggers HttpClientErrorException and covers catch branch
        rt.errorHandler = DefaultResponseErrorHandler()
        val server = MockRestServiceServer.bindTo(rt).build()
        val id = UUID.randomUUID()
        val url = "http://example.com/api/v1/users/$id"
        server.expect(requestTo(url))
            .andRespond(MockRestResponseCreators.withStatus(HttpStatus.NOT_FOUND))

        val res = client.exists(id)
        assertFalse(res)
        server.verify()
    }

    @Test
    fun `exists throws on 400 Bad Request`() {
        val (client, rt) = client()
        // Ensure 4xx are thrown to hit rethrow branch in catch
        rt.errorHandler = DefaultResponseErrorHandler()
        val server = MockRestServiceServer.bindTo(rt).build()
        val id = UUID.randomUUID()
        val url = "http://example.com/api/v1/users/$id"
        server.expect(requestTo(url))
            .andRespond(MockRestResponseCreators.withStatus(HttpStatus.BAD_REQUEST).json().body("{\"error\":\"bad\"}"))

        val ex = assertThrows(HttpClientErrorException.BadRequest::class.java) {
            client.exists(id)
        }
        assertEquals(HttpStatus.BAD_REQUEST, ex.statusCode)
        server.verify()
    }

    @Test
    fun `exists throws on 500 Internal Server Error (via custom error handler)`() {
        val (client, rt) = client()
        // Use the client's custom error handler (default as constructed)
        val server = MockRestServiceServer.bindTo(rt).build()
        val id = UUID.randomUUID()
        val url = "http://example.com/api/v1/users/$id"
        server.expect(requestTo(url))
            .andRespond(MockRestResponseCreators.withStatus(HttpStatus.INTERNAL_SERVER_ERROR))

        val ex = assertThrows(Exception::class.java) {
            client.exists(id)
        }
        // Spring throws HttpServerErrorException for 500
        assertTrue(ex is org.springframework.web.client.HttpServerErrorException)
        server.verify()
    }
}

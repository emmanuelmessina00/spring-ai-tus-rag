package com.example.demo.user.client

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.web.client.RestTemplateBuilder
import org.springframework.http.HttpStatus
import org.springframework.http.client.ClientHttpResponse
import org.springframework.stereotype.Component
import org.springframework.web.client.DefaultResponseErrorHandler
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestTemplate
import java.io.IOException
import java.util.UUID

/**
 * REST client to communicate with UserDetailService from the FileService module.
 * Currently supports checking if a user exists: GET /api/v1/users/{id}.
 */
interface UserDetailClient {
    fun exists(userId: UUID): Boolean
    fun departmentOf(userId: UUID): String?
    fun departments(): List<String>
}

@Component
class RestUserDetailClient(
    builder: RestTemplateBuilder,
    // This is an internal service-to-service call. Do NOT go through the ApiGateway (8080),
    // because the gateway is an OAuth2 client expecting a browser session.
    @Value("\${user.service.base-url:http://localhost:8081}")
    private val baseUrl: String,
    @Value("\${keycloak.client-id:}")
    private val clientId: String = "",
    @Value("\${keycloak.client-secret:}")
    private val clientSecret: String = "",
    @Value("\${keycloak.token-uri:}")
    private val tokenUri: String = "",
) : UserDetailClient {

    private val log = LoggerFactory.getLogger(RestUserDetailClient::class.java)

    private val restTemplate: RestTemplate = builder
        // Prevent throwing exceptions for 404 so we can map to false
        .errorHandler(object : DefaultResponseErrorHandler() {
            @Throws(IOException::class)
            override fun handleError(response: ClientHttpResponse) {
                // Only treat 5xx as errors to propagate; 4xx we'll handle manually
                if (response.statusCode.is5xxServerError) {
                    super.handleError(response)
                }
            }
        })
        .build()

    private fun haveClientCredentials(): Boolean = clientId.isNotBlank() && clientSecret.isNotBlank() && tokenUri.isNotBlank()

    private fun getAccessToken(): String {
        val headers = org.springframework.http.HttpHeaders().apply {
            contentType = org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED
        }
        val body = org.springframework.util.LinkedMultiValueMap<String, String>().apply {
            add("grant_type", "client_credentials")
            add("client_id", clientId)
            add("client_secret", clientSecret)
        }
        val request = org.springframework.http.HttpEntity(body, headers)
        val response = restTemplate.postForEntity(tokenUri, request, Map::class.java)
        @Suppress("UNCHECKED_CAST")
        val map = response.body as Map<String, Any>?
        val token = map?.get("access_token") as? String
        if (token.isNullOrBlank()) throw IllegalStateException("Failed to obtain access token from Keycloak")
        return token
    }

    override fun exists(userId: UUID): Boolean {
        val url = "$baseUrl/api/v1/users/$userId"
        return try {
            val headers = org.springframework.http.HttpHeaders()
            if (haveClientCredentials()) {
                val token = getAccessToken()
                headers.setBearerAuth(token)
            }
            val entity = org.springframework.http.HttpEntity<Void>(headers)
            val response = restTemplate.exchange(url, org.springframework.http.HttpMethod.GET, entity, String::class.java)
            val ok = response.statusCode == HttpStatus.OK
            if (!ok) log.warn("user_check_non_ok status={} url={}", response.statusCode, url)
            ok
        } catch (ex: HttpClientErrorException) {
            if (ex.statusCode == HttpStatus.NOT_FOUND) {
                false
            }
            //"non sono in grado di confermare l'esistenza dell'utente, (es. token scaduto o ruolo mancante sul token client credentials)"
            else if (ex.statusCode == HttpStatus.FORBIDDEN || ex.statusCode == HttpStatus.UNAUTHORIZED) {
                log.warn("user_check_auth_failed status={} url={} msg={}", ex.statusCode, url, ex.message)
                false
            } else {
                throw ex
            }
        } catch (ex: Exception) {
            // Network or other error: log and rethrow to surface infrastructure issue
            log.error("user_check_error url={} message={}", url, ex.message)
            throw ex
        }
    }

    override fun departmentOf(userId: UUID): String? {
        val url = "$baseUrl/api/v1/users/$userId"
        return try {
            val headers = org.springframework.http.HttpHeaders()
            if (haveClientCredentials()) {
                val token = getAccessToken()
                headers.setBearerAuth(token)
            }
            val entity = org.springframework.http.HttpEntity<Void>(headers)
            val response = restTemplate.exchange(url, org.springframework.http.HttpMethod.GET, entity, String::class.java)
            if (response.statusCode != HttpStatus.OK) return null
            val body = response.body ?: return null
            val node = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper().readTree(body)
            node.get("department")?.asText(null)
        } catch (ex: HttpClientErrorException) {
            if (ex.statusCode == HttpStatus.NOT_FOUND) {
                null
            } else if (ex.statusCode == HttpStatus.FORBIDDEN || ex.statusCode == HttpStatus.UNAUTHORIZED) {
                log.warn("dept_fetch_auth_failed status={} url={} msg={}", ex.statusCode, url, ex.message)
                null
            } else {
                throw ex
            }
        } catch (ex: Exception) {
            log.error("dept_fetch_error url={} message={}", url, ex.message)
            throw ex
        }
    }

    override fun departments(): List<String> {
        val url = "$baseUrl/api/v1/departments"
        return try {
            val headers = org.springframework.http.HttpHeaders()
            if (haveClientCredentials()) {
                val token = getAccessToken()
                headers.setBearerAuth(token)
            }
            val entity = org.springframework.http.HttpEntity<Void>(headers)
            val response = restTemplate.exchange(url, org.springframework.http.HttpMethod.GET, entity, String::class.java)
            if (response.statusCode != HttpStatus.OK) return emptyList()
            val body = response.body ?: return emptyList()
            val mapper = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper()
            val node = mapper.readTree(body)
            if (node.isArray) node.mapNotNull { it.asText() } else emptyList()
        } catch (ex: HttpClientErrorException) {
            if (ex.statusCode == HttpStatus.FORBIDDEN || ex.statusCode == HttpStatus.UNAUTHORIZED) {
                log.warn("departments_fetch_auth_failed status={} url={} msg={}", ex.statusCode, url, ex.message)
                emptyList()
            } else {
                throw ex
            }
        } catch (ex: Exception) {
            log.error("departments_fetch_error url={} message={}", url, ex.message)
            throw ex
        }
    }
}

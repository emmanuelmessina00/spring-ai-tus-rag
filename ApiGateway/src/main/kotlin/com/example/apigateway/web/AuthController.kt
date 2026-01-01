package com.example.apigateway.web

import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.view.RedirectView
import java.security.Principal
import com.fasterxml.jackson.databind.ObjectMapper
import java.util.Base64

@RestController
@RequestMapping("/api/auth")
class AuthController {

    @GetMapping("/userinfo")
    fun userInfo(
        principal: Principal?,
        authentication: Authentication?,
        @RegisteredOAuth2AuthorizedClient(registrationId = "gateway-client") authorizedClient: OAuth2AuthorizedClient?
    ): ResponseEntity<Map<String, Any?>> {
        if (authentication == null || !authentication.isAuthenticated) {
            return ResponseEntity.ok(mapOf("authenticated" to false))
        }

        val baseRoles = (authentication.authorities ?: emptyList<GrantedAuthority>())
            .mapNotNull { it.authority }

        // Try to decode JWT access token to extract realm_access and resource_access, if available
        var realmRoles: List<String> = emptyList()
        var clientRoles: List<String> = emptyList()
        var additionalClaims: Map<String, Any?> = emptyMap()
        try {
            val token = authorizedClient?.accessToken?.tokenValue
            if (!token.isNullOrBlank()) {
                val parts = token.split('.')
                if (parts.size >= 2) {
                    val payload = parts[1]
                    val decoded = String(Base64.getUrlDecoder().decode(payload))
                    val mapper = ObjectMapper()
                    val json = mapper.readValue(decoded, Map::class.java) as Map<String, Any?>
                    additionalClaims = json
                    val ra = json["realm_access"] as? Map<*, *>
                    if (ra != null) {
                        val rr = ra["roles"] as? Collection<*>
                        if (rr != null) realmRoles = rr.mapNotNull { it?.toString() }
                    }
                    val res = json["resource_access"] as? Map<*, *>
                    if (res != null) {
                        // try to collect roles for known clients (merge all)
                        val collected = mutableListOf<String>()
                        for ((_, v) in res) {
                            val m = v as? Map<*, *>
                            val r = m?.get("roles") as? Collection<*>
                            if (r != null) collected.addAll(r.mapNotNull { it?.toString() })
                        }
                        clientRoles = collected
                    }
                }
            }
        } catch (e: Exception) {
            // ignore parsing errors and fallback to authorities-based roles
        }

        // Merge roles and de-duplicate
        val allRoles = (baseRoles + realmRoles + clientRoles).map { it } .distinct()

        val body = mutableMapOf<String, Any?>()
        body["authenticated"] = true
        body["name"] = (principal?.name ?: "")
        body["sub"] = additionalClaims["sub"] // Add user ID (UUID) from JWT
        body["preferred_username"] = additionalClaims["preferred_username"]
        body["email"] = additionalClaims["email"]
        body["roles"] = allRoles
        body["realm_access"] = additionalClaims["realm_access"] // Include realm_access for frontend
        // do not expose full token claims in the userinfo response

        return ResponseEntity.ok(body)
    }

    @GetMapping("/token")
    fun accessToken(@RegisteredOAuth2AuthorizedClient(registrationId = "gateway-client") authorizedClient: OAuth2AuthorizedClient?): ResponseEntity<Map<String, String?>> {
        val token = try {
            authorizedClient?.accessToken?.tokenValue
        } catch (e: Exception) {
            null
        }
        return ResponseEntity.ok(mapOf("access_token" to token))
    }

    // Convenience endpoint to trigger login from a SPA
    @GetMapping("/login")
    fun loginRedirect(): RedirectView = RedirectView("/oauth2/authorization/gateway-client")
}

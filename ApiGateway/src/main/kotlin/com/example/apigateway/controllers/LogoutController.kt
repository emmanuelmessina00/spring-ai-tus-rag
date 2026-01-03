package com.example.apigateway.controllers

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.util.UriComponentsBuilder

@Controller
class LogoutController {

    @GetMapping("/logout")
    fun logout(request: HttpServletRequest, response: HttpServletResponse): String {
        // Clear Spring Security context
        val auth = SecurityContextHolder.getContext().authentication
        if (auth != null) {
            SecurityContextLogoutHandler().logout(request, response, auth)
        }
        
        // Build Keycloak logout URL with proper redirect
        val keycloakLogoutUrl = UriComponentsBuilder
            .fromHttpUrl("http://localhost:9090/realms/file-management/protocol/openid-connect/logout")
            .queryParam("post_logout_redirect_uri", "http://localhost:8080/")
            .queryParam("client_id", "gateway-client")
            .toUriString()
        
        return "redirect:$keycloakLogoutUrl"
    }
}

package com.example.apigateway.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * No-op authorization relay filter kept to avoid changing routing behavior while
 * we expose the access token via the controller for the SPA to use.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class AuthorizationRelayFilter() : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        filterChain.doFilter(request, response)
    }
}

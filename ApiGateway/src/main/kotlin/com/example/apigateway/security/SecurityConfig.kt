package com.example.apigateway.security

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.authority.mapping.GrantedAuthoritiesMapper
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.csrf.CookieCsrfTokenRepository
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

@Configuration
@org.springframework.context.annotation.Profile("!test")
@EnableWebSecurity
class SecurityConfig(
    private val clientRegistrationRepository: ClientRegistrationRepository
) {

    @Bean
    fun grantedAuthoritiesMapper(): GrantedAuthoritiesMapper {
        return GrantedAuthoritiesMapper { authorities ->
            println("=== GrantedAuthoritiesMapper CALLED ===")
            println("Input authorities: $authorities")

            val mappedAuthorities = mutableSetOf<GrantedAuthority>()

            authorities.forEach { authority ->
                println("Processing authority: $authority (type: ${authority::class.simpleName})")

                // Keep existing authorities
                mappedAuthorities.add(authority)

                // Extract Keycloak realm roles from OIDC token
                if (authority is OidcUserAuthority) {
                    println("Found OidcUserAuthority!")
                    val realmAccess = authority.attributes["realm_access"] as? Map<*, *>
                    println("realm_access: $realmAccess")
                    val roles = realmAccess?.get("roles") as? Collection<*>
                    println("roles from realm_access: $roles")
                    roles?.forEach { role ->
                        val grantedRole = SimpleGrantedAuthority("ROLE_$role")
                        println("Adding role: $grantedRole")
                        mappedAuthorities.add(grantedRole)
                    }
                }
            }

            println("Final mapped authorities: $mappedAuthorities")
            println("=== GrantedAuthoritiesMapper END ===")
            mappedAuthorities
        }
    }

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        // Handler for RP-initiated logout
        val logoutHandler = OidcClientInitiatedLogoutSuccessHandler(clientRegistrationRepository).apply {
            setPostLogoutRedirectUri("{baseUrl}/")
        }

        return http
            .authorizeHttpRequests {
                it
                    // Public endpoints: error pages, OAuth2 flows, and auth endpoints
                    .requestMatchers(
                        "/error",
                        "/actuator/**",
                        "/api/auth/**",
                        "/oauth2/**",
                        "/login/**"
                    ).permitAll()
                    
                    // Static resources: allow frontend assets
                    .requestMatchers(
                        "/",
                        "/index.html",
                        "/assets/**",
                        "/favicon.ico",
                        "/vite.svg",
                        "/*.js",
                        "/*.css",
                        "/*.json"
                    ).permitAll()
                    
                    // API endpoints: require authentication
                    .requestMatchers("/api/**").authenticated()
                    
                    // All other requests (SPA routes): allow access
                    // StaticResourceConfiguration will handle returning index.html for React Router
                    .anyRequest().permitAll()
            }
            .oauth2Login { oauth2 ->
                oauth2.userInfoEndpoint { userInfo ->
                    userInfo.userAuthoritiesMapper(grantedAuthoritiesMapper())
                }
            }
            .logout { l ->
                l.logoutSuccessHandler(logoutHandler)
            }
            .csrf { c ->
                // Disable CSRF for API endpoints (REST API with OAuth2/JWT tokens)
                // CSRF protection is not needed for stateless API calls with Bearer tokens
                c.ignoringRequestMatchers("/api/**")
                // Keep CSRF enabled for traditional form submissions if needed
                c.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
            }
            .cors { }
            // It's a browser client → keep session stateful
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED) }
            // allow frames for H2-console if ever used
            .headers { h: HeadersConfigurer<HttpSecurity> -> h.frameOptions { f -> f.sameOrigin() } }
            .build()
    }

    @Bean
    fun corsConfigurationSource(): CorsConfigurationSource {
        val cfg = CorsConfiguration().apply {
            // Adjust for your frontend origin(s) when running separately
            allowedOriginPatterns = listOf("http://localhost:*", "http://127.0.0.1:*")
            allowedMethods = listOf("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD")
            // Allow required headers, including TUS protocol headers and CSRF header
            allowedHeaders = listOf("*")
            // Expose relevant response headers so the browser can read them (TUS + general)
            exposedHeaders = listOf(
                "Location",
                "Link",
                // TUS headers
                "Tus-Version",
                "Tus-Extension",
                "Tus-Max-Size",
                "Upload-Offset",
                "Upload-Length",
                "Upload-Expires",
                "Tus-Checksum-Algorithm",
                "Upload-Concat",
                "Tus-Resumable"
            )
            allowCredentials = true
            maxAge = 3600
        }
        return UrlBasedCorsConfigurationSource().also { it.registerCorsConfiguration("/**", cfg) }
    }
}
package com.example.demo.security

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter
import org.springframework.security.web.SecurityFilterChain

class KeycloakRealmRoleConverter : java.util.function.Function<Jwt, MutableCollection<out GrantedAuthority>> {
    override fun apply(jwt: Jwt): MutableCollection<out GrantedAuthority> {
        val realmAccess = jwt.getClaim<Map<String, Any>?>("realm_access") ?: emptyMap()
        val roles = (realmAccess["roles"] as? Collection<*>)?.filterIsInstance<String>() ?: emptyList()
        return roles.map { 
            // Se il ruolo inizia già con ROLE_, non aggiungere il prefisso
            val roleName = if (it.startsWith("ROLE_")) it else "ROLE_$it"
            SimpleGrantedAuthority(roleName)
        }.toMutableList()
    }
}

@Configuration
@Profile("!test")
@EnableWebSecurity
@EnableMethodSecurity
class SecurityConfig {
    private fun jwtAuthenticationConverter(): JwtAuthenticationConverter {
        val converter = JwtAuthenticationConverter()
        converter.setJwtGrantedAuthoritiesConverter { jwt -> KeycloakRealmRoleConverter().apply(jwt) }
        return converter
    }

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        return http
            .authorizeHttpRequests { it.anyRequest().authenticated() }
            .oauth2ResourceServer { rs -> rs.jwt { jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()) } }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .csrf { it.disable() }
            .build()
    }
}

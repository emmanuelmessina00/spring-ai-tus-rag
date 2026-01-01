package com.example.userdetailservice.security

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.web.SecurityFilterChain

@Configuration
@Profile("test")
class SecurityConfigTest {
    @Bean
    fun testSecurityFilterChain(http: HttpSecurity): SecurityFilterChain {
        // In integration tests, we run UDS as a sidecar container and call it directly.
        // To avoid dealing with real JWTs across containers, we permit all requests.
        return http
            .authorizeHttpRequests { it.anyRequest().permitAll() }
            .csrf { it.disable() }
            .build()
    }
}

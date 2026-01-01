package com.example.userdetailservice.config

import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.web.servlet.config.annotation.CorsRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/**
 * Legacy CORS configuration used only when calling the service directly (without the ApiGateway).
 * In normal operation behind the ApiGateway, CORS is centralized at the gateway and this bean is disabled.
 */
@Profile("dev-direct")
@Configuration
class CorsConfig : WebMvcConfigurer {
    override fun addCorsMappings(registry: CorsRegistry) {
        registry.addMapping("/**")
            .allowedOrigins("*")
            .allowedMethods("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS", "HEAD")
            .allowedHeaders("*")
            .exposedHeaders("Location")
    }
}

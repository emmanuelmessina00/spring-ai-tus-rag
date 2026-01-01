package com.example.demo.config

import com.example.demo.tus.TusConstants
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.config.annotation.CorsRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/**
 * CORS configuration for the TUS upload service.
 * Allows requests from the API Gateway and frontend.
 */
@Configuration
class CorsConfig : WebMvcConfigurer {
    override fun addCorsMappings(registry: CorsRegistry) {
        registry.addMapping("/**")
            .allowedOriginPatterns("http://localhost:*", "http://127.0.0.1:*")
            .allowedMethods("OPTIONS", "GET", "POST", "HEAD", "PATCH", "PUT", "DELETE")
            .allowedHeaders("*")
            .allowCredentials(true)
            .exposedHeaders(
                TusConstants.HEADER_TUS_VERSION,
                TusConstants.HEADER_TUS_EXTENSION,
                TusConstants.HEADER_TUS_MAX_SIZE,
                TusConstants.HEADER_UPLOAD_OFFSET,
                TusConstants.HEADER_UPLOAD_LENGTH,
                TusConstants.HEADER_UPLOAD_EXPIRES,
                TusConstants.HEADER_TUS_CHECKSUM_ALGORITHM,
                TusConstants.HEADER_UPLOAD_CONCAT,
                TusConstants.HEADER_UPLOAD_METADATA,
                "Location",
                TusConstants.HEADER_TUS_RESUMABLE
            )
    }
}
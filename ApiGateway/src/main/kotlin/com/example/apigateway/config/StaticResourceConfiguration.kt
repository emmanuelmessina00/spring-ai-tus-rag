package com.example.apigateway.config

import org.springframework.context.annotation.Configuration
import org.springframework.core.io.ClassPathResource
import org.springframework.core.io.Resource
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.springframework.web.servlet.resource.PathResourceResolver
import java.io.IOException

@Configuration
class StaticResourceConfiguration : WebMvcConfigurer {

    /**
     * Serve static files from classpath:/static/
     * This is where the Vite build output will be placed.
     * 
     * For any route that doesn't match an existing file and doesn't start with /api,
     * return index.html to enable React Router client-side routing.
     */
    override fun addResourceHandlers(registry: ResourceHandlerRegistry) {
        registry.addResourceHandler("/**")
            .addResourceLocations("classpath:/static/")
            .setCachePeriod(0) // Disable caching for development
            .resourceChain(true)
            .addResolver(object : PathResourceResolver() {
                @Throws(IOException::class)
                override fun getResource(resourcePath: String, location: Resource): Resource? {
                    val requestedResource = location.createRelative(resourcePath)
                    
                    // If the resource exists and is readable, return it
                    if (requestedResource.exists() && requestedResource.isReadable) {
                        return requestedResource
                    }
                    
                    // For all other paths that don't start with /api, /oauth2, /login, /logout, /actuator
                    // return index.html to enable React Router
                    val isApiPath = resourcePath.startsWith("api/") || 
                                   resourcePath.startsWith("oauth2/") || 
                                   resourcePath.startsWith("login/") ||
                                   resourcePath.startsWith("logout") ||
                                   resourcePath.startsWith("actuator/")
                    
                    return if (!isApiPath) {
                        ClassPathResource("/static/index.html")
                    } else {
                        null
                    }
                }
            })
    }
}
package com.example.userdetailservice.config

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenAPIConfig {
    @Bean
    fun openAPI(): OpenAPI = OpenAPI().info(
        Info()
            .title("UserDetailService API")
            .description("CRUD APIs for users")
            .version("v1")
    )
}

package com.example.aiservice.services

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.web.reactive.function.client.WebClient

@Service
class FileRetrievalService(
    private val webClient: WebClient,
    @Value("\${services.file-service.url:http://localhost:8080}") private val fileServiceUrl: String
) {
    private val log = LoggerFactory.getLogger(FileRetrievalService::class.java)

    fun downloadFileContent(fileVersionId: String): ByteArray? {
        log.info("Attempting to download version $fileVersionId from $fileServiceUrl")
        return try {
            webClient.get()
                .uri("$fileServiceUrl/api/v1/files/versions/$fileVersionId/content")
                .retrieve()
                .bodyToMono(ByteArray::class.java)
                .block()
        } catch (e: Exception) {
            log.error("Error downloading version $fileVersionId: ${e.message}", e)
            null
        }
    }
}
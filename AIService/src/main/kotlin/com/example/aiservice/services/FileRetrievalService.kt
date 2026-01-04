package com.example.aiservice.services

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono

data class AiMetadataRequest(
    val summary: String?,
    val keywords: List<String>?,
    val sensitivity: String?,
    val aiProcessingStatus: String? = "COMPLETED"
)

@Service
class FileRetrievalService(
    private val webClient: WebClient,
    @Value("\${services.file-service.url:http://localhost:8080}") private val fileServiceUrl: String
) {
    private val log = LoggerFactory.getLogger(FileRetrievalService::class.java)

    //This method operate with the file service for the download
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

    //This method operate with the file service for send the metadata
    fun sendAiMetadata(fileVersionId: String, summary: String, keywords: List<String>, sensitivity: String) {
        val request = AiMetadataRequest(summary, keywords, sensitivity, "COMPLETED")

        log.info("Sending AI metadata for version $fileVersionId to FileService")

        try {
            webClient.post()
                .uri("$fileServiceUrl/api/v1/files/versions/$fileVersionId/ai-metadata")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Mono.just(request), AiMetadataRequest::class.java)
                .retrieve()
                .toBodilessEntity()
                .block()

            log.info("Metadata saved successfully for version $fileVersionId")
        } catch (e: Exception) {
            log.error("Failed to save AI metadata for version $fileVersionId: ${e.message}", e)
            throw e
        }
    }
}
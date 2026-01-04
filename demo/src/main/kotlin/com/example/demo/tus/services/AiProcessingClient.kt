package com.example.demo.tus.services

import com.example.demo.tus.dto.ChatRequest
import com.example.demo.tus.dto.ChatResponse
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.web.reactive.function.client.WebClient
import reactor.core.publisher.Mono

@Service
class AiProcessingClient(
    @Value("\${services.ai-service.url:http://ai-service:8083}") private val aiServiceUrl: String,
    @Qualifier("oauth2WebClient") private val webClient: WebClient
) {

    fun askQuestion(question: String, userId: String, fileIds: List<String>?): String {

        //Here we build the body to send to Ai Service
        val payload = mapOf(
            "question" to question,
            "userId" to userId,
            "fileIds" to fileIds
        )

        return try {
            val response = webClient.post()
                .uri("$aiServiceUrl/api/v1/chat")
                .bodyValue(payload)
                .retrieve()
                .bodyToMono(ChatResponse::class.java)
                .block()

            response?.answer ?: "No answer from AI"
        } catch (e: Exception) {
            "Error calling AI Service: ${e.message}"
        }
    }
}
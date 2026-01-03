package com.example.aiservice.controllers

import org.springframework.ai.chat.client.ChatClient
import org.springframework.ai.chat.prompt.PromptTemplate
import org.springframework.ai.vectorstore.SearchRequest
import org.springframework.ai.vectorstore.VectorStore
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.slf4j.LoggerFactory

data class ChatRequest(
    val question: String,
    val userId: String,
    val fileIds: List<String>? = null 
)

data class ChatResponse(val answer: String)

@RestController
@RequestMapping("/api/v1/chat")
class ChatController(
    chatClientBuilder: ChatClient.Builder,
    private val vectorStore: VectorStore
) {

    private val chatClient: ChatClient = chatClientBuilder.build()
    private val log = LoggerFactory.getLogger(ChatController::class.java)

    @PostMapping
    fun chatWithDocuments(@RequestBody request: ChatRequest): ChatResponse {
        log.info("RAG Query - userId: ${request.userId}, question: ${request.question}, fileIds: ${request.fileIds}")

       //here we build the security filter
        var filterExpression = "ownerUserId == '${request.userId}'"
        if (!request.fileIds.isNullOrEmpty()) {
            val fileFilter = request.fileIds.joinToString(" OR ") { "fileId == '$it'" }
            filterExpression = "($filterExpression) AND ($fileFilter)"
        }

        log.info("RAG Query - Filter: $filterExpression")
        val similarDocs = vectorStore.similaritySearch(
            SearchRequest.query(request.question)
                .withTopK(3)
                .withFilterExpression(filterExpression)
        )
        log.info("RAG Query - Found ${similarDocs.size} similar documents")

        if (similarDocs.isEmpty()) {
            return ChatResponse("Non ho trovato informazioni pertinenti nei tuoi documenti per rispondere a questa domanda.")
        }

        val context = similarDocs.joinToString("\n") { it.content }
        val promptTemplate = PromptTemplate("""
            You are a helpful assistant answering questions based strictly on the provided context.
            
            CONTEXT:
            {context}
            
            QUESTION:
            {question}
            
            If the answer is not in the context, say "I don't know based on the documents provided."
        """.trimIndent())

        val prompt = promptTemplate.create(mapOf(
            "context" to context,
            "question" to request.question
        ))

        val response = chatClient.prompt(prompt).call().content()

        return ChatResponse(response ?: "No response")
    }
}
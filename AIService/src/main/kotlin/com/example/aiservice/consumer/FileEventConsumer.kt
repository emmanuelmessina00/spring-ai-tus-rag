package com.example.aiservice.consumer
import com.example.aiservice.entities.FileEnrichmentEntity
import com.example.aiservice.events.FileUploadedEvent
import com.example.aiservice.repositories.FileEnrichmentRepository
import com.example.aiservice.services.FileRetrievalService
import org.slf4j.LoggerFactory
import org.springframework.ai.chat.client.ChatClient
import org.springframework.ai.document.Document
import org.springframework.ai.transformer.splitter.TokenTextSplitter
import org.springframework.ai.vectorstore.VectorStore
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service

data class AiResponse(
    val summary: String,
    val tags: List<String>,
    val sensitivity: String // PUBLIC, INTERNAL, CONFIDENTIAL
)

@Service
class FileEventConsumer(private val repository: FileEnrichmentRepository,
                        private val fileRetrievalService: FileRetrievalService,
                        chatClientBuilder: ChatClient.Builder,
                        private val vectorStore: VectorStore) {

    private val log = LoggerFactory.getLogger(FileEventConsumer::class.java)
    private val chatClient = chatClientBuilder.build()
    //listen the topic
    @KafkaListener(topics = ["\${application.kafka.topic.file-uploaded}"], groupId = "\${spring.kafka.consumer.group-id}")
    fun consume(event: FileUploadedEvent) {
        log.info("Received event for fileId: ${event.fileId} (version: ${event.fileVersionId})")

        //we filter only the text file
        if (isTextFile(event.contentType)) {
            log.info("Processing text file: ${event.filename}")
            
            // Check if already processed (idempotency)
            val existing = repository.findByFileId(event.fileId)
            if (existing.isPresent) {
                log.info("File ${event.fileId} already processed with status: ${existing.get().processingStatus}. Skipping.")
                return
            }
            
            //here we create an initial entity at pending state and save it in the repository
            val enrichment = FileEnrichmentEntity(
                fileId = event.fileId,
                fileVersionId = event.fileVersionId,
                processingStatus = "PENDING"
            )
            repository.save(enrichment)

            //here we download the file taked from the service
            val content = fileRetrievalService.downloadFileContent(event.fileVersionId.toString())

            if (content != null && content.isNotEmpty()) {
                val textContent = String(content)
                log.info("SUCCESS: Downloaded ${content.size} bytes. Content preview: ${textContent.take(50)}...")

               //here we implement the RAG logic and save the chunks into the vectorStore
                log.info("RAG: Chunking and indexing document...")

                // we create the document
                val doc = Document(textContent, mapOf(
                    "fileId" to event.fileId,
                    "fileVersionId" to event.fileVersionId,
                    "ownerUserId" to event.ownerUserId,
                    "filename" to event.filename
                ))

                // slice the document in tokens
                val splitter = TokenTextSplitter()
                val chunks = splitter.apply(listOf(doc))

                //saving the vector in vectorstore
                vectorStore.add(chunks)
                log.info("RAG: Saved ${chunks.size} chunks to VectorStore.")

                //here we use the ai logic
                val aiResponse = chatClient.prompt()
                    .system("""
                    You are an intelligent document assistant.
                    Analyze the provided text and output a JSON object containing:
                    - "summary": a concise summary (3-6 sentences).
                    - "tags": a list of 5-10 relevant keywords.
                    - "sensitivity": one of [PUBLIC, INTERNAL, CONFIDENTIAL].
                    
                    Return ONLY valid JSON.
                """.trimIndent())
                    .user(textContent)
                    .call()
                    .entity(AiResponse::class.java)

                log.info("AI Analysis complete: sensitivity=${aiResponse!!.sensitivity}")

                //sending ai metadata to file service
                fileRetrievalService.sendAiMetadata(
                    event.fileVersionId.toString(),
                    aiResponse.summary,
                    aiResponse.tags,
                    aiResponse.sensitivity
                )

               //update the status to completed
                enrichment.processingStatus = "COMPLETED"
                repository.save(enrichment)

            } else {
                log.error("FAILED to download content for file ${event.fileId}")
                enrichment.processingStatus = "FAILED"
                repository.save(enrichment)
            }

        } else {
            log.info("Skipping non-text file: ${event.filename}")
        }
    }

    private fun isTextFile(contentType: String?): Boolean {
        if (contentType == null) return false
        //logic usable to identify the content
        return contentType.startsWith("text/") ||
                contentType.contains("json") ||
                contentType.contains("xml") ||
                contentType.contains("markdown") ||
                contentType.contains("octet-stream") // Accept generic binary that might be text
    }
}
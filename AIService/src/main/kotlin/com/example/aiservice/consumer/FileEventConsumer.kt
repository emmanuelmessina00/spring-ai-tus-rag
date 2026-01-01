package com.example.aiservice.consumer


import com.example.aiservice.entities.FileEnrichmentEntity
import com.example.aiservice.events.FileUploadedEvent
import com.example.aiservice.repositories.FileEnrichmentRepository
import com.example.aiservice.services.FileRetrievalService
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Service

@Service
class FileEventConsumer(private val repository: FileEnrichmentRepository,private val fileRetrievalService: FileRetrievalService) {

    private val log = LoggerFactory.getLogger(FileEventConsumer::class.java)

    //listen the topic
    @KafkaListener(topics = ["\${application.kafka.topic.file-uploaded}"], groupId = "\${spring.kafka.consumer.group-id}")
    fun consume(event: FileUploadedEvent) {
        log.info("Received event for fileId: ${event.fileId} (version: ${event.fileVersionId})")

        //we filter only the text file
        if (isTextFile(event.contentType)) {
            log.info("Processing text file: ${event.filename}")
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

                // TODO: Step 5 - Chiamata a OpenAI/Ollama qui!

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
                contentType.contains("markdown")
    }
}
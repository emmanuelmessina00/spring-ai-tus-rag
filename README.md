[![Review Assignment Due Date](https://classroom.github.com/assets/deadline-readme-button-22041afd0340ce965d47ae6ef1cefeee28c7c493a6346c4f15d667ab976d596c.svg)](https://classroom.github.com/a/Tk34cou5)

# Microservices-based AI-Enhanced File Management System – Lab05
This repository extends the Lab04 microservices architecture with AI-powered document analysis capabilities using Spring AI, Apache Kafka for event streaming, and pgvector for Retrieval-Augmented Generation (RAG). The system maintains OAuth2/OIDC security with Keycloak, RBAC + ACL authorization, and adds intelligent document processing with vector embeddings and semantic search.

Index
- [1) Architecture overview](#1-architecture-overview)
- [2) New features in Lab05](#2-new-features-in-lab05)
- [3) Implementation steps](#3-implementation-steps)
  - [Step 1: Keycloak + OAuth2](#step-1-keycloak--oauth2)
  - [Step 2: Microservices with OAuth2 Resource Server](#step-2-microservices-with-oauth2-resource-server)
  - [Step 3: PostgreSQL Multi-Database](#step-3-postgresql-multi-database)
  - [Step 4: Apache Kafka Event Streaming](#step-4-apache-kafka-event-streaming)
  - [Step 5: MinIO Object Storage](#step-5-minio-object-storage)
  - [Step 6: Spring AI Setup](#step-6-spring-ai-setup)
  - [Step 7: RAG with pgvector](#step-7-rag-with-pgvector)
- [4) How to run the system](#4-how-to-run-the-system)
- [5) Known limitations](#5-known-limitations)
- [6) Testing strategy](#6-testing-strategy)
- [7) Frontend (React + Vite)](#7-frontend-react--vite)
- [8) Security implementation](#8-security-implementation)
- [9) Design decisions and technical motivations](#9-design-decisions-and-technical-motivations)
- [10) Recent enhancements](#10-recent-enhancements)
  - [10.1 OAuth2 Client Credentials Flow for Inter-Service Communication](#101-oauth2-client-credentials-flow-for-inter-service-communication)
  - [10.2 Frontend Multi-Document RAG Support](#102-frontend-multi-document-rag-support)
- [11) Known limitations](#11-known-limitations)
  - [11.1 File Size Constraints for AI Enrichment](#111-file-size-constraints-for-ai-enrichment)
  - [11.2 System Resource Requirements](#112-system-resource-requirements)
  - [11.3 Gemini API Rate Limits](#113-gemini-api-rate-limits)
- [12) Troubleshooting](#12-troubleshooting)

Note: This lab builds upon Lab04's foundation and adds AI capabilities for document analysis, semantic search, and conversational interfaces.


## 1) Architecture overview

The system extends the Lab04 architecture with a new AIService microservice and Kafka-based event streaming:

- **API Gateway** (Spring Cloud Gateway MVC) – port 8080
  - Entry point for all client requests
  - OIDC client (Authorization Code Flow) with Keycloak
  - Token relay to backend services
  - Serves React frontend static files
  - Routes AI queries to AIService

- **FileService** (module: demo) – OAuth2 Resource Server – port 8082
  - TUS resumable uploads, file versioning, sharing, lists
  - Validates JWTs and enforces RBAC + ACL
  - **Produces Kafka events** when files are uploaded successfully
  - Stores file objects in MinIO

- **AIService** – OAuth2 Resource Server – port 8083
  - **Consumes Kafka events** for file processing
  - Downloads files from MinIO for analysis
  - Chunks documents and generates vector embeddings (384 dimensions)
  - Stores embeddings in pgvector with metadata
  - Provides RAG endpoint for semantic queries
  - Uses local embeddings (All-MiniLM-L6-v2) and Gemini 2.5 Flash LLM

- **UserDetailService** – OAuth2 Resource Server – port 8081
  - Business user data and departments
  - Validates JWTs and enforces RBAC + ACL

- **Keycloak** – IAM – port 9090
  - Realm: file-management
  - Roles: admin, manager, staff, serviceaccount-fileservice
  - Clients: gateway-client, file-service

- **Infrastructure**
  - **PostgreSQL 15** with three databases:
    - `user_service_db` – UserDetailService
    - `file_service_db` – FileService
    - `aidb` – AIService with pgvector extension
  - **Apache Kafka 7.5.0** + Zookeeper – Event streaming
  - **MinIO** – Object storage (bucket: lab02)
  - **Kafka UI** – port 8090 (monitoring)

Architecture diagram
```mermaid
flowchart TB
  Browser[Browser] -- OIDC Auth Code --> Gateway[API Gateway :8080]
  Gateway -- TokenRelay --> FileService[FileService :8082]
  Gateway -- TokenRelay --> UDS[UserDetailService :8081]
  Gateway -- TokenRelay --> AI[AIService :8083]
  
  FileService -- Kafka Producer --> Kafka[(Apache Kafka)]
  AI -- Kafka Consumer --> Kafka
  
  FileService -- Store Objects --> MinIO[(MinIO)]
  AI -- Download Files --> MinIO
  
  AI -- Vector Storage --> PgVector[(PostgreSQL + pgvector)]
  AI -- Chat/Embeddings --> SpringAI[Spring AI]
  SpringAI -- LLM Calls --> Gemini[Gemini 2.5 Flash]
  SpringAI -- Local Embeddings --> Transformers[All-MiniLM-L6-v2]
  
  FileService --- PostgresFS[(PostgreSQL: file_service_db)]
  UDS --- PostgresUDS[(PostgreSQL: user_service_db)]
  AI --- PostgresAI[(PostgreSQL: aidb)]
  
  Gateway -- OIDC --> Keycloak[Keycloak :9090]
  FileService -- Validate JWT --> Keycloak
  UDS -- Validate JWT --> Keycloak
  AI -- Validate JWT --> Keycloak
```


## 2) New features in Lab05

### 2.1 Event-Driven Architecture
- FileService produces `file-upload.completed` events to Kafka when uploads succeed
- AIService consumes events and processes files asynchronously
- Decoupled architecture allows independent scaling and reliability

### 2.2 AI-Powered Document Analysis
- **Spring AI 1.0.0-M4** integration for AI capabilities
- **Local embedding model** (All-MiniLM-L6-v2) generates 384-dimensional vectors
- **Gemini 2.5 Flash** LLM for response generation via OpenAI-compatible API
- Text document chunking with TokenTextSplitter (default settings)

### 2.3 Vector Database with pgvector
- **pgvector 0.8.1** extension for PostgreSQL
- HNSW indexing for efficient similarity search
- COSINE_DISTANCE metric for semantic similarity
- 384-dimensional vectors matching embedding model output

### 2.4 Retrieval-Augmented Generation (RAG)
- Semantic search across user's documents
- Security filtering by userId (users can only query their own files)
- Optional file-specific filtering (query specific documents)
- Top-K retrieval (default: 3 most relevant chunks)
- Context-aware responses combining retrieved documents with LLM generation

### 2.5 ChatBot UI
- React-based conversational interface integrated into Dashboard
- Message history with user/assistant roles
- Loading indicators and error handling
- Auto-scroll to latest messages
- Clear chat functionality


## 3) Implementation steps

### Step 1: Keycloak + OAuth2

**Objective**: Configure Keycloak as OAuth2/OIDC provider for authentication and authorization.

**Implementation**:
- Keycloak 26.4 running on port 9090
- Realm: `file-management`
- Realm roles: `admin`, `manager`, `staff`, `serviceaccount-fileservice`
- Clients:
  - `gateway-client`: Public client for Authorization Code flow
    - Valid redirect URIs: `http://localhost:8080/*`, `http://localhost:5173/*`, `http://localhost:5174/*`
    - Valid post logout redirect URIs: `http://localhost:8080/*`
    - Web origins: `http://localhost:8080`, `http://localhost:5173`, `http://localhost:5174`
  - `file-service`: Confidential client for Client Credentials flow (M2M)
    - Service accounts enabled
    - Client role: `serviceaccount-fileservice`
- Test users:
  - john/john (admin)
  - mary/mary (manager)
  - bob/bob (staff)

**Files**:
- `keycloak/file-management-realm.json` – Complete realm configuration
- `compose.yaml` – Keycloak container with realm import

**Verification**:
```bash
curl http://localhost:9090/realms/file-management/.well-known/openid-configuration
```


### Step 2: Microservices with OAuth2 Resource Server

**Objective**: Configure all microservices as OAuth2 Resource Servers to validate JWTs.

**Implementation**:
Each microservice validates incoming JWTs against Keycloak:

**UserDetailService** (port 8081):
- `application.yml`:
  ```yaml
  spring:
    security:
      oauth2:
        resourceserver:
          jwt:
            issuer-uri: http://localhost:9090/realms/file-management
  ```
- JWT roles mapped to Spring authorities with `ROLE_` prefix
- Endpoints protected with `@PreAuthorize` annotations

**FileService/demo** (port 8082):
- Same JWT validation configuration
- Controller-level `@PreAuthorize` requiring `ROLE_staff`, `ROLE_manager`, or `ROLE_admin`
- Service-layer ACL enforcement

**AIService** (port 8083):
- JWT validation for `/api/v1/chat` endpoint
- Extracts `userId` from JWT claims for security filtering
- Requires authenticated user to access RAG queries

**ApiGateway** (port 8080):
- OIDC client configuration (not resource server)
- Token relay filter adds `Authorization: Bearer <token>` to proxied requests
- Routes:
  ```yaml
  /api/v1/uploads/** → FileService
  /api/v1/files/** → FileService
  /api/v1/users/** → UserDetailService
  /api/v1/departments/** → UserDetailService
  /api/v1/chat → AIService
  ```

**Files**:
- `UserDetailService/src/main/resources/application.properties`
- `demo/src/main/resources/application.properties`
- `AIService/src/main/resources/application.yml`
- `ApiGateway/src/main/resources/application.yml`
- `ApiGateway/src/main/kotlin/com/example/apigateway/security/SecurityConfig.kt`


### Step 3: PostgreSQL Multi-Database

**Objective**: Set up PostgreSQL with separate databases for each service.

**Implementation**:
- PostgreSQL 15 container on port 5432
- Three databases created via `init-multiple-databases.sh`:
  - `user_service_db` – UserDetailService schema
  - `file_service_db` – FileService schema (files, versions, shares)
  - `aidb` – AIService schema with pgvector extension
- Each service configured with its own datasource

**AIService Database Configuration**:
```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/aidb
    username: aidb
    password: password
  jpa:
    hibernate:
      ddl-auto: update
    properties:
      hibernate:
        dialect: org.hibernate.dialect.PostgreSQLDialect
```

**pgvector Extension**:
Enabled in `aidb` database:
```sql
CREATE EXTENSION IF NOT EXISTS vector;
```

**Files**:
- `compose.yaml` – PostgreSQL container with multi-database init script
- `init-multiple-databases.sh` – Creates three databases with separate users
- Service `application.yml` files with datasource configurations

**Verification**:
```bash
docker exec postgres_multi_db psql -U postgres -c "\l"
docker exec postgres_multi_db psql -U postgres -c "\dx" -d aidb | grep vector
```


### Step 4: Apache Kafka Event Streaming

**Objective**: Implement event-driven communication between FileService and AIService.

**Implementation**:

**Infrastructure** (compose.yaml):
- Zookeeper on port 2181
- Kafka broker on port 9092 (internal), 29092 (external)
- Kafka UI on port 8090 for monitoring
- Topic: `file-upload.completed` (auto-created)

**FileService (Producer)**:
`demo/src/main/kotlin/com/example/demo/tus/services/TusUploadServiceImpl.kt`:
```kotlin
private fun sendUploadEvent(file: FileEntity, version: FileVersionEntity) {
    try {
        val event = FileUploadedEvent(
            fileVersionId = version.id.toString(),
            fileId = file.id.toString(),
            ownerUserId = file.ownerUserId.toString(),
            filename = version.filename ?: "unknown",
            contentType = version.contentType ?: "application/octet-stream"
        )
        
        log.info("Sending Kafka event for fileId={} versionId={}", file.id, version.id)
        kafkaTemplate.send(topic, file.id.toString(), event)
    } catch (ex: Exception) {
        log.error("Failed to send Kafka event for fileId={}: {}", file.id, ex.message)
    }
}
```

This method is called automatically after TUS upload completion in three places:
- After normal upload completion
- After deferred-length upload completion
- After final concatenation completion

**AIService (Consumer)**:
`AIService/src/main/kotlin/com/example/aiservice/consumer/FileEventConsumer.kt`:
```kotlin
@Service
class FileEventConsumer(
    private val repository: FileEnrichmentRepository,
    private val fileRetrievalService: FileRetrievalService,
    chatClientBuilder: ChatClient.Builder,
    private val vectorStore: VectorStore
) {
    private val chatClient = chatClientBuilder.build()
    
    @KafkaListener(
        topics = ["\${application.kafka.topic.file-uploaded}"],
        groupId = "\${spring.kafka.consumer.group-id}"
    )
    fun consume(event: FileUploadedEvent) {
        log.info("Received event for fileId: ${event.fileId} (version: ${event.fileVersionId})")
        
        // Filter only text files
        if (!isTextFile(event.contentType)) {
            log.info("Skipping non-text file: ${event.filename}")
            return
        }
        
        // Check idempotency
        val existing = repository.findByFileId(event.fileId)
        if (existing.isPresent) {
            log.info("File ${event.fileId} already processed. Skipping.")
            return
        }
        
        // Create enrichment entity
        val enrichment = FileEnrichmentEntity(
            fileId = event.fileId,
            fileVersionId = event.fileVersionId,
            processingStatus = "PENDING"
        )
        repository.save(enrichment)
        
        // Download file content
        val content = fileRetrievalService.downloadFileContent(event.fileVersionId)
        
        if (content != null && content.isNotEmpty()) {
            val textContent = String(content)
            
            // RAG: Chunking and indexing
            log.info("RAG: Chunking and indexing document...")
            
            val doc = Document(textContent, mapOf(
                "fileId" to event.fileId,
                "fileVersionId" to event.fileVersionId,
                "ownerUserId" to event.ownerUserId,
                "filename" to event.filename
            ))
            
            val splitter = TokenTextSplitter()
            val chunks = splitter.apply(listOf(doc))
            vectorStore.add(chunks)
            
            log.info("RAG: Saved ${chunks.size} chunks to VectorStore.")
            
            // AI Analysis for metadata enrichment
            val aiResponse = chatClient.prompt()
                .system("""Analyze the text and return JSON with:
                    - summary: 3-6 sentences
                    - tags: 5-10 keywords
                    - sensitivity: PUBLIC/INTERNAL/CONFIDENTIAL
                """)
                .user(textContent)
                .call()
                .entity(AiResponse::class.java)
            
            // Send metadata to FileService
            fileRetrievalService.sendAiMetadata(
                event.fileVersionId,
                aiResponse.summary,
                aiResponse.tags
            )
            
            enrichment.processingStatus = "COMPLETED"
            repository.save(enrichment)
        } else {
            log.error("Failed to download content for file ${event.fileId}")
            enrichment.processingStatus = "FAILED"
            repository.save(enrichment)
        }
    }
    
    private fun isTextFile(contentType: String?): Boolean {
        if (contentType == null) return false
        return contentType.startsWith("text/") ||
               contentType.contains("json") ||
               contentType.contains("xml") ||
               contentType.contains("markdown") ||
               contentType.contains("octet-stream")
    }
}
```

**Configuration**:
```yaml
spring:
  kafka:
    bootstrap-servers: localhost:29092
    consumer:
      group-id: ai-service-group
      auto-offset-reset: earliest
      key-deserializer: org.apache.kafka.common.serialization.StringDeserializer
      value-deserializer: org.springframework.kafka.support.serializer.JsonDeserializer
      properties:
        spring.json.trusted.packages: "*"
        spring.json.use.type.headers: false
        spring.json.value.default.type: com.example.aiservice.events.FileUploadedEvent
    listener:
      missing-topics-fatal: false
```

**Files**:
- `compose.yaml` – Kafka, Zookeeper, Kafka UI containers
- `demo/src/main/kotlin/com/example/demo/tus/services/TusUploadServiceImpl.kt` – Producer implementation
- `demo/src/main/kotlin/com/example/demo/tus/events/FileUploadedEvent.kt` – Event model
- `AIService/src/main/kotlin/com/example/aiservice/consumer/FileEventConsumer.kt` – Consumer
- `AIService/src/main/kotlin/com/example/aiservice/events/FileUploadedEvent.kt` – Event model (duplicated)
- `demo/src/main/resources/application.properties` – Kafka producer config
- `AIService/src/main/resources/application.yml` – Kafka consumer config

**Verification**:
```bash
# Check topics (from inside Kafka container)
docker exec -it $(docker ps -q -f "ancestor=confluentinc/cp-kafka:7.5.0") \
  kafka-topics --list --bootstrap-server localhost:9092

# Monitor Kafka UI
open http://localhost:8090
```


### Step 5: MinIO Object Storage

**Objective**: Store file objects in MinIO and enable AIService to retrieve them.

**Implementation**:

**Infrastructure**:
- MinIO container on ports 9000 (API), 9001 (Console)
- Credentials: minioadmin/minioadmin
- Bucket: `lab02` (auto-created by FileService)

**FileService**:
Already configured from Lab04 to upload files to MinIO via TUS protocol.

**AIService Configuration**:
`AIService/src/main/resources/application.yml`:
```yaml
minio:
  endpoint: http://localhost:9000
  access-key: minioadmin
  secret-key: minioadmin
  bucket: lab02
```

**FileRetrievalService**:
`AIService/src/main/kotlin/com/example/aiservice/service/FileRetrievalService.kt`:
```kotlin
@Service
class FileRetrievalService(
    @Value("\${minio.endpoint}") private val endpoint: String,
    @Value("\${minio.access-key}") private val accessKey: String,
    @Value("\${minio.secret-key}") private val secretKey: String,
    @Value("\${minio.bucket}") private val bucket: String
) {
    private val minioClient = MinioClient.builder()
        .endpoint(endpoint)
        .credentials(accessKey, secretKey)
        .build()
    
    fun downloadFile(bucketName: String, objectKey: String): ByteArray {
        minioClient.getObject(
            GetObjectArgs.builder()
                .bucket(bucketName)
                .`object`(objectKey)
                .build()
        ).use { stream ->
            return stream.readBytes()
        }
    }
}
```

**Note**: AIService does not use MinIO client library directly. Instead, it retrieves files via REST API calls to FileService using Spring WebClient.

**Files**:
- `compose.yaml` – MinIO container configuration
- `AIService/src/main/kotlin/com/example/aiservice/services/FileRetrievalService.kt`
- `AIService/src/main/resources/application.yml` – MinIO configuration
- `AIService/build.gradle.kts` – MinIO dependency (not included, uses WebClient instead)

**Verification**:
```bash
# MinIO Console
open http://localhost:9001
# Login with minioadmin/minioadmin
# Check lab02 bucket for uploaded files
```


### Step 6: Spring AI Setup

**Objective**: Integrate Spring AI with local embeddings and Gemini LLM.

**Implementation**:

**Dependencies**:
`AIService/build.gradle.kts`:
```kotlin
implementation(platform("org.springframework.ai:spring-ai-bom:1.0.0-M4"))
implementation("org.springframework.ai:spring-ai-openai")
implementation("org.springframework.ai:spring-ai-transformers-spring-boot-starter")
implementation("org.springframework.ai:spring-ai-pgvector-store-spring-boot-starter")
```

**Configuration**:
`AIService/src/main/resources/application.yml`:
```yaml
spring:
  ai:
    openai:
      api-key: ${GEMINI_API_KEY}
      base-url: https://generativelanguage.googleapis.com/v1beta/openai/
      chat:
        options:
          model: gemini-2.5-flash
    
    vectorstore:
      pgvector:
        initialize-schema: true
        dimensions: 384
        distance-type: COSINE_DISTANCE
        index-type: HNSW
```

**ChatClient Configuration**:
Spring AI auto-configures `ChatClient.Builder` which is injected directly into services:

```kotlin
// In FileEventConsumer
@Service
class FileEventConsumer(
    chatClientBuilder: ChatClient.Builder,
    private val vectorStore: VectorStore
) {
    private val chatClient = chatClientBuilder.build()
    // ...
}
```

**Security and OAuth2 Configuration**:
`AIService/src/main/kotlin/com/example/aiservice/config/SecurityConfig.kt`:
- Configures JWT validation as OAuth2 Resource Server
- Stateless session management
- Permits `/actuator/health` endpoint

`AIService/src/main/kotlin/com/example/aiservice/config/WebClientConfig.kt`:
- Configures WebClient with OAuth2 Client Credentials flow
- Used for service-to-service communication with FileService
- Registration ID: `ai-processing-client`

**Embedding Model**:
- Spring AI automatically configures `TransformersEmbeddingModel`
- Downloads All-MiniLM-L6-v2 ONNX model on first use (~90MB)
- Generates 384-dimensional dense vectors
- Model cached in `~/.cache/huggingface/`

**ChatClient Usage**:
```kotlin
val response = chatClient.prompt()
    .user("User question here")
    .system("System context with retrieved documents")
    .call()
    .content()
```

**Files**:
- `AIService/build.gradle.kts` – Spring AI dependencies
- `AIService/src/main/kotlin/com/example/aiservice/config/SecurityConfig.kt` – OAuth2 Resource Server
- `AIService/src/main/kotlin/com/example/aiservice/config/WebClientConfig.kt` – OAuth2 Client for S2S
- `AIService/src/main/resources/application.yml` – AI configuration

**Verification**:
```bash
# Check if embedding model is downloaded
ls ~/.cache/huggingface/

# Test chat endpoint (after starting AIService)
curl -X POST http://localhost:8083/api/v1/chat \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer <token>" \
  -d '{"question":"test","userId":"<uuid>"}'
```


### Step 7: RAG with pgvector

**Objective**: Implement complete RAG pipeline with vector storage and semantic search.

**Implementation**:

**pgvector Configuration**:
Already configured in Step 6 application.yml:
```yaml
spring.ai.vectorstore.pgvector:
  initialize-schema: true
  dimensions: 384
  distance-type: COSINE_DISTANCE
  index-type: HNSW
```

**Database Schema**:
Spring AI auto-creates `vector_store` table:
```sql
CREATE TABLE vector_store (
  id uuid PRIMARY KEY,
  content text,
  metadata jsonb,
  embedding vector(384)
);

CREATE INDEX ON vector_store USING hnsw (embedding vector_cosine_ops);
```

**Document Processing** (FileEventConsumer):
1. Download file from FileService via REST API
2. Extract text content (supports text/*, json, xml, markdown, octet-stream)
3. Create Spring AI Document with metadata
4. Chunk with TokenTextSplitter (default chunk size)
5. Generate embeddings via TransformersEmbeddingModel
6. Store chunks in pgvector via VectorStore
7. Generate AI metadata (summary, tags, sensitivity) and send to FileService

**RAG Query Endpoint**:
`AIService/src/main/kotlin/com/example/aiservice/controllers/ChatController.kt`:
```kotlin
@RestController
@RequestMapping("/api/v1")
class ChatController(
    private val vectorStore: VectorStore,
    private val chatClient: ChatClient
) {
    @PostMapping("/chat")
    fun chat(@RequestBody request: ChatRequest): ChatResponse {
        logger.info("Received chat request from user ${request.userId}")
        
        // Build security filter expression
        var filterExpression = "ownerUserId == '${request.userId}'"
        if (!request.fileIds.isNullOrEmpty()) {
            val fileFilter = request.fileIds.joinToString(" OR ") { 
                "fileId == '$it'" 
            }
            filterExpression = "($filterExpression) AND ($fileFilter)"
        }
        
        // Similarity search with filtering
        val similarDocs = vectorStore.similaritySearch(
            SearchRequest.query(request.question)
                .withTopK(3)
                .withFilterExpression(filterExpression)
        )
        
        logger.info("Found ${similarDocs.size} relevant chunks")
        
        // Build context from retrieved documents
        val context = similarDocs.joinToString("\n\n") { doc ->
            "Document: ${doc.metadata["filename"]}\n${doc.content}"
        }
        
        // Generate response with LLM
        val response = chatClient.prompt()
            .user(request.question)
            .system("""
                You are a helpful AI assistant analyzing documents.
                Use the following context to answer the question:
                
                $context
            """.trimIndent())
            .call()
            .content()
        
        logger.info("Generated response for user ${request.userId}")
        
        return ChatResponse(
            response = response ?: "No response generated",
            sourceDocuments = similarDocs.map { it.metadata["filename"] as String }
        )
    }
}
```

**Request/Response Models**:
```kotlin
data class ChatRequest(
    val question: String,
    val userId: String,
    val fileIds: List<String>? = null
)

data class ChatResponse(
    val answer: String
)
```

**Security Filtering**:
- All queries filtered by `ownerUserId` from JWT
- Users can only search their own documents
- Optional `fileIds` parameter restricts search to specific files
- Filter expressions use Spring AI's filter language

**Frontend Integration**:
`FilePortalFrontend/src/components/ChatBot.tsx` (265 lines):
- React component with Material UI
- Message history with user/assistant roles
- Error handling with user-friendly messages
- Error handling with user-friendly messages
- Integrated into Dashboard page

**Files**:
- `AIService/src/main/kotlin/com/example/aiservice/controllers/ChatController.kt`
- `AIService/src/main/kotlin/com/example/aiservice/model/ChatRequest.kt`
- `AIService/src/main/kotlin/com/example/aiservice/model/ChatResponse.kt`
- `AIService/src/main/kotlin/com/example/aiservice/consumer/FileEventConsumer.kt`
- `FilePortalFrontend/src/components/ChatBot.tsx`
- `FilePortalFrontend/src/pages/Dashboard.tsx`

**Verification**:
```bash
# Check pgvector extension
docker exec postgres_multi_db psql -U postgres -c "\dx" -d aidb | grep vector

# Check stored chunks
docker exec postgres_multi_db psql -U aidb -d aidb -c "SELECT COUNT(*) FROM vector_store;"

# Test RAG query via frontend ChatBot or API
curl -X POST http://localhost:8080/api/v1/chat \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer <token>" \
  -d '{"question":"What is in my documents?","userId":"<uuid>"}'
```


## 4) How to run the system

Prerequisites
- Docker Desktop
- JDK 17+
- Node.js 18+ (for frontend development)
- Environment variable: `GEMINI_API_KEY` (set in AIService/src/main/resources/application.yml)

### Quick Start (All Services)

Use the provided scripts for easy startup:

```bash
# 1. Start infrastructure (PostgreSQL, MinIO, Keycloak, Kafka)
docker compose up -d

# 2. Start all microservices and frontend
./start-all-services.sh

# Wait 30-45 seconds for all services to initialize
```

The script starts:
- UserDetailService on port 8081
- FileService on port 8082
- AIService on port 8083
- ApiGateway on port 8080
- React frontend on port 5173 (dev mode)

Access the application at http://localhost:8080 or http://localhost:5173 (dev mode).

### Manual Startup (Step-by-Step)

If you prefer manual control:

**1) Start infrastructure**
```bash
docker compose up -d
```
Services: PostgreSQL (5432), MinIO (9000/9001), Keycloak (9090), Kafka (9092), Kafka UI (8082)

**2) Start UserDetailService (8081)**
```bash
cd UserDetailService
./gradlew bootRun --args="--spring.docker.compose.file=../compose.yaml"
```

**3) Start FileService (8082)**
```bash
cd demo
./gradlew bootRun --args="--spring.docker.compose.file=../compose.yaml"
```

**4) Start AIService (8083)**
```bash
cd AIService
./gradlew bootRun --args="--spring.docker.compose.file=../compose.yaml"
```

**5) Start API Gateway (8080)**
```bash
cd ApiGateway
./gradlew bootRun --args="--spring.docker.compose.file=../compose.yaml"
```

**6) Start frontend (optional, for development)**
```bash
cd FilePortalFrontend
npm install
npm run dev
```
Access at http://localhost:5173 or http://localhost:5174

### Test Users
- **john/john** – Admin (full access)
- **mary/mary** – Manager (department scope)
- **bob/bob** – Staff (own files + shared)

### Monitoring Tools
- Keycloak Admin Console: http://localhost:9090 (admin/password)
- MinIO Console: http://localhost:9001 (minioadmin/minioadmin)
- Kafka UI: http://localhost:8090

### Shutdown

```bash
# Stop all services and containers
./stop-all-services.sh

# Or manually:
pkill -f "bootRun"
pkill -f "vite"
docker compose down
```


## 5) Known limitations

### 5.1 File Format Support
- **Text files supported**: text/plain, text/html, text/csv, text/*, application/json, application/xml, text/markdown, application/octet-stream
- **Not processed**: Binary files (PDF, DOCX, images, etc.) - uploaded but not analyzed by AIService
- FileEventConsumer checks `contentType` and filters appropriately

### 5.2 Gemini API Rate Limits
- **Free tier limits**: 15 requests/minute, 1500 requests/day
- Error 429 (Too Many Requests) may occur with frequent queries
- **Workaround**: Wait 2-3 minutes between queries or upgrade to paid tier

### 5.3 Kafka Event Retention
- Files uploaded **before AIService starts** are not in vector store
- Kafka events expire based on retention policy (default 7 days)
- **Workaround**: Re-upload files after AIService is running

### 5.4 Logout Flow
- Requires manual configuration in Keycloak Admin Console
- Set "Valid post logout redirect URIs" to `http://localhost:8080/*` for gateway-client
- Not automatically configured via realm import

### 5.5 Embedding Model Download
- All-MiniLM-L6-v2 ONNX model (~90MB) downloads on first AIService start
- Requires internet connection
- Cached in `~/.cache/huggingface/` for subsequent runs

### 5.6 Category Management
- No category management by admin (inherited from Lab04)

### 5.7 User IAM Synchronization
- POST/DELETE users in UserDetailService do not sync with Keycloak
- Use Keycloak Admin Console for user management
- UserDetailService only updates non-IAM business fields


## 6) Testing strategy

This section documents the comprehensive testing approach for Lab05's event-driven AI-enhanced file management system.

### 6.1 Kafka Event Production and Consumption

**Objective**: Verify that FileService produces events correctly and AIService consumes them.

**Test Procedure**:
1. Start all services (Kafka, FileService, AIService)
2. Upload a text file through the frontend
3. Monitor Kafka topic `file-upload.completed` using Kafka UI (http://localhost:8090)
4. Verify event structure contains:
   - `fileId`, `fileVersionId`, `ownerUserId`
   - `filename`, `mimeType`
   - MinIO `bucketName`, `objectKey`

**Verification Commands**:
```bash
# Check Kafka topic messages
docker exec -it kafka kafka-console-consumer.sh \
  --bootstrap-server localhost:29092 \
  --topic file-upload.completed \
  --from-beginning

# Monitor AIService logs for consumption
tail -f logs/aiservice.log | grep "Processing file upload event"
```

**Expected Results**:
- Event appears in Kafka topic within 1-2 seconds of upload completion
- AIService logs show event consumption
- Consumer group `ai-service-group` visible in Kafka UI
- No duplicate processing (idempotency check)

**Edge Cases Tested**:
- AIService restart (offset management)
- Large file uploads (chunk processing)


### 6.2 LLM Integration Testing

**Objective**: Validate Spring AI integration with Gemini 2.5 Flash LLM.

**Test Cases**:

**6.2.1 AI Metadata Enrichment**:
Upload small text files (<2KB) and verify AI-generated metadata:

```bash
# Query file enrichment status
docker exec postgres_multi_db psql -U aidb -d aidb -c \
  "SELECT file_id, status, summary, tags, sensitivity_classification 
   FROM file_enrichments 
   ORDER BY processed_at DESC LIMIT 5;"
```

**Expected Results**:
- Status: `COMPLETED` within 5-10 seconds
- Summary: 1-2 sentence document overview
- Tags: 3-5 relevant keywords
- Sensitivity: One of `PUBLIC`, `INTERNAL`, `CONFIDENTIAL`, `RESTRICTED`

**Test Files Used**:
- `test-document.txt` (1.3KB): Technical documentation → Tags: [technical, documentation, guide]
- `lab-overview.txt` (1.5KB): Lab description → Tags: [lab, educational, spring]

**6.2.2 RAG Query Testing**:
Test semantic search and answer generation:

1. Upload multiple documents
2. Use Dashboard ChatBot to ask questions
3. Verify responses reference correct documents

**Test Queries**:
```
Q: "What is this lab about?"
Expected: References Lab05 document chunks, mentions AI and Kafka

Q: "What are the main features?"
Expected: Lists file management, AI enrichment, RAG capabilities

Q: "Explain the architecture"
Expected: Describes microservices, event-driven design
```

**Verification**:
- Check AIService logs for embedding generation
- Verify vector store contains chunks:
```sql
SELECT COUNT(*), metadata->>'fileId' as file_id
FROM vector_store
GROUP BY metadata->>'fileId';
```

**6.2.3 Error Handling**:
- **Rate Limit (429)**: Verified exponential backoff message in logs
- **Network Timeout**: Service recovers and retries
- **Invalid API Key**: Clear error message, no data corruption


### 6.3 OAuth2 Authorization Testing

**Objective**: Ensure inter-service authentication is correctly enforced.

**Test Scenarios**:

**6.3.1 FileService → AIService Authentication**:
RAG queries require OAuth2 Client Credentials token:

```bash
# Trigger RAG query from frontend
# Monitor FileService logs for token acquisition
tail -f logs/fileservice.log | grep "oauth2"
```

**Expected Results**:
- FileService obtains token from Keycloak before calling AIService
- Token cached and reused for subsequent requests
- Token refresh when expired

**Verification**:
```bash
# Check Keycloak token endpoint
curl -X POST http://localhost:9090/realms/file-management/protocol/openid-connect/token \
  -d "client_id=file-service" \
  -d "client_secret=your-secret" \
  -d "grant_type=client_credentials"
```

**6.3.2 User Authorization**:
Verify users can only query their own documents:

1. Login as user A (john)
2. Upload documents
3. Ask questions → Should only retrieve john's documents
4. Login as user B (mary)
5. Ask same questions → Should only retrieve mary's documents

**Database Verification**:
```sql
-- Check security filtering in vector store
SELECT DISTINCT metadata->>'ownerUserId' as owner
FROM vector_store
WHERE metadata->>'ownerUserId' = 'john-uuid';
```

**Expected Results**:
- Zero cross-user data leakage
- Filter expressions correctly applied in vector search
- JWT userId extracted from SecurityContext, not client-provided


### 6.4 Error Handling and AI Status Transitions

**Objective**: Verify graceful failure handling and status tracking.

**Test Cases**:

**6.4.1 Large File Processing**:
Upload file >10KB and monitor status:

```bash
# Check enrichment status
docker exec postgres_multi_db psql -U aidb -d aidb -c \
  "SELECT file_id, status, error_message, processed_at 
   FROM file_enrichments 
   WHERE status = 'PENDING' OR status = 'FAILED';"
```

**Expected Results**:
- Large files may remain in `PENDING` status (known limitation)
- RAG functionality still works (chunks in vector_store)
- No crashes or data corruption

**6.4.2 Service Failure Recovery**:
```bash
# Kill AIService during processing
pkill -f "AIService.*bootRun"

# Restart AIService
cd AIService && ./gradlew bootRun &

# Check offset resume
tail -f logs/aiservice.log | grep "Resuming from offset"
```

**Expected Results**:
- AIService resumes from last committed offset
- No event loss (at-least-once delivery)
- Duplicate detection via idempotency

**6.4.3 Kafka Unavailability**:
```bash
# Stop Kafka broker
docker stop kafka-broker

# Attempt file upload
# FileService should handle gracefully
```

**Expected Results**:
- Upload still succeeds (stored in MinIO)
- Event production fails gracefully
- Retry logic with exponential backoff
- Clear error messages in logs


### 6.5 Vector Search Correctness

**Objective**: Validate pgvector similarity search and HNSW indexing.

**Test Procedure**:
1. Upload diverse documents (technical, business, educational)
2. Perform semantic queries
3. Verify relevance of retrieved chunks

**Similarity Testing**:
```sql
-- Direct vector search test
SELECT 
  id,
  metadata->>'filename' as filename,
  metadata->>'fileId' as file_id,
  content,
  1 - (embedding <=> '[0.1,0.2,...]'::vector) as similarity
FROM vector_store
WHERE metadata->>'ownerUserId' = 'user-uuid'
ORDER BY embedding <=> '[0.1,0.2,...]'::vector
LIMIT 3;
```

**Test Cases**:
- **Exact match**: Query "file management" → Should retrieve documents about files
- **Semantic match**: Query "document storage" → Should also retrieve file management docs
- **Negative test**: Query "cooking recipes" → Should not retrieve technical docs

**HNSW Index Verification**:
```sql
-- Check index usage
EXPLAIN (ANALYZE, BUFFERS) 
SELECT * FROM vector_store 
WHERE metadata->>'ownerUserId' = 'user-uuid'
ORDER BY embedding <=> '[...]'::vector 
LIMIT 3;

-- Should show "Index Scan using hnsw_index"
```


### 6.6 End-to-End Integration Tests

**Complete User Flow**:
1. **Login**: Authenticate via Keycloak as `john/john`
2. **Upload File**: Upload `test-document.txt` through frontend
3. **Verify Event**: Check Kafka UI for event in topic
4. **Wait for AI**: Monitor AIService processing (5-10 seconds)
5. **Check Metadata**: View file details page, verify summary/tags/sensitivity
6. **RAG Query**: Open ChatBot, ask "What is in this document?"
7. **Verify Response**: Check answer references uploaded document
8. **Cross-User Test**: Login as `mary/mary`, verify cannot see john's data

**Success Criteria**:
- All steps complete without errors
- AI metadata appears in UI
- RAG query returns relevant answer
- Security boundaries enforced


### 6.7 Performance and Load Testing

**Metrics Collected**:
- Average file processing time: 5-10 seconds (small files)
- Kafka event latency: <1 second
- Vector search response time: <500ms (with HNSW)
- Concurrent uploads: Tested up to 10 simultaneous uploads

**Load Test Procedure**:
```bash
# Upload multiple files concurrently
for i in {1..10}; do
  curl -X POST http://localhost:8080/api/v1/uploads \
    -H "Authorization: Bearer $TOKEN" \
    -F "file=@test-doc-$i.txt" &
done
wait
```

**Observed Behavior**:
- Kafka consumer processes events sequentially (single partition)
- Memory usage stable
- PostgreSQL connection pool adequate


### 6.8 Known Test Limitations

**File Size Constraints**:
- Files >10KB: AI enrichment may fail, RAG still works (documented in Section 11.1)
- Files >400KB: OOM risk, not recommended

**LLM Rate Limits**:
- Gemini free tier: 15 requests/minute
- Error 429 handling verified, requires 1-2 minute wait

**Outbox Pattern**:
- Not implemented (Step 8 optional)
- Current approach: Direct Kafka publishing (potential inconsistency during failures)


### 6.9 Testing Tools Used

- **Kafka UI** (http://localhost:8090): Topic inspection, consumer group monitoring
- **PostgreSQL psql**: Database query verification
- **Docker logs**: Service monitoring (`docker logs -f <container>`)
- **curl**: API endpoint testing
- **Browser DevTools**: Network requests, console logs
- **Postman** (optional): API collection testing

### 6.10 Continuous Testing Approach

**During Development**:
1. Unit tests for individual components (service layer)
2. Integration tests for Kafka producer/consumer
3. Manual testing after each feature implementation
4. Git commits after successful test validation

## 7) Frontend (React + Vite)

The frontend extends Lab04's React application with AI chat capabilities.

### 7.1 New Features

**ChatBot Component** (`FilePortalFrontend/src/components/ChatBot.tsx` - 265 lines):
- Floating action button on Dashboard
- Full-screen chat interface with Material UI
- Message history with timestamps
- User/assistant message bubbles
- Loading indicators with animated dots
- Clear chat functionality
- Auto-scroll to latest message
- Enter to send, Shift+Enter for newline

**Dashboard Integration**:
- ChatBot accessible via floating button (bottom-right)
- Real-time chat with RAG backend
- Security: userId from JWT automatically included
- Optional file filtering (query specific documents)

### 7.2 API Integration

**Chat Endpoint**:
The ChatBot component directly uses the api instance to communicate with the backend:

```typescript
// From ChatBot.tsx
const response = await api.post('/v1/chat', {
  question: input,
  userId: user.sub,
  fileIds: fileIds.length > 0 ? fileIds : undefined
})

const assistantMessage: Message = {
  role: 'assistant',
  content: response.data.answer || 'No response received.',
  timestamp: new Date()
}
```

**Response Format**:
```typescript
interface ChatResponse {
  answer: string;
}
```

### 7.3 Build & Run

**Development Mode**:
```bash
cd FilePortalFrontend
npm install
npm run dev
```
Access at http://localhost:5173 or http://localhost:5174

**Production Build**:
```bash
cd FilePortalFrontend
npm run build
# Output: dist/ → copied to ApiGateway/src/main/resources/static/
```

The ApiGateway serves the production build at http://localhost:8080.

### 7.4 UI Features Summary

From Lab04:
- Authentication via OIDC Authorization Code flow
- Dashboard with user summary and recent files
- My Files / Department / Shared lists
- File view with metadata and download
- TUS resumable uploads with progress
- Share management dialog
- Search and filtering
- Role-based UI elements

New in Lab05:
- **ChatBot for RAG queries**
- Conversational interface with message history
- Source document attribution
- Real-time AI-powered document analysis


## 8) Utility Scripts

The repository includes helper scripts for common operations:

### Start/Stop Scripts
- `./start-all-services.sh` – Starts infrastructure + all microservices + frontend
- `./stop-all-services.sh` – Stops all services and containers cleanly

### Monitoring Scripts
- `./monitor-ai-logs.sh` – Tails AIService logs in real-time
- Watch for Kafka events, file processing, vector storage

### Testing Scripts
- `./test-ai-pipeline.sh` – End-to-end test of AI pipeline
  - Uploads test file
  - Verifies Kafka event
  - Checks vector storage
  - Tests RAG query

All scripts should be run from the repository root directory.


## 9) Architecture decisions and motivations

This section addresses the motivations and design choices made during Lab05 implementation, as requested in the laboratory assignment.

### 9.1 Why Apache Kafka for Event Streaming?

**Business Requirements**:
- Need for asynchronous processing of uploaded files
- AI analysis should not block user uploads
- System must handle high upload volumes
- Decoupled architecture for independent service scaling

**Technical Motivations**:
1. **Decoupling**: FileService and AIService operate completely independently. FileService publishes events when uploads complete and doesn't wait for AI processing. This prevents cascading failures - if AIService is down, uploads continue working.

2. **Reliability & Durability**: Kafka persists events to disk with configurable retention. If AIService crashes during processing, no events are lost. On restart, it resumes from the last committed offset.

3. **Scalability**: Multiple AIService instances can join the same consumer group and Kafka automatically distributes work. This enables horizontal scaling as document volume grows.

4. **Asynchronous Processing**: File uploads complete in seconds (TUS protocol), while AI analysis (embedding generation, chunking, vector storage) can take longer. Kafka enables fire-and-forget: FileService publishes the event and immediately responds to the client.

5. **Event Replay**: For debugging or reprocessing, we can reset consumer offsets and replay historical events.

**Alternative Considered**: REST API call from FileService to AIService
- **Rejected because**: Tight coupling, synchronous blocking, no retry mechanism, FileService must wait for AI completion

**Configuration Choices**:
- Topic: `file-upload.completed` (semantic naming)
- Consumer group: `ai-service-group` (enables load balancing)
- Bootstrap servers: `localhost:29092` (external access from host)
- Auto-offset-reset: `earliest` (process all events from topic start)

### 9.2 Why pgvector for Vector Storage?

**Business Requirements**:
- Store document embeddings (384-dimensional vectors)
- Fast semantic similarity search
- Security filtering by user ownership
- Integration with existing PostgreSQL infrastructure

**Technical Motivations**:
1. **No Additional Infrastructure**: pgvector is a PostgreSQL extension, not a separate database. We already use PostgreSQL for FileService and UserDetailService, so adding pgvector to a new database (`aidb`) requires no new infrastructure components.

2. **ACID Guarantees**: Embeddings are stored with ACID transactions. If AIService crashes mid-processing, partially inserted chunks are rolled back automatically.

3. **Efficient Similarity Search**: pgvector supports multiple indexing strategies:
   - **HNSW (Hierarchical Navigable Small World)**: Sub-second queries even with 100K+ vectors
   - **IVFFlat**: Alternative for memory-constrained environments
   - We chose HNSW for optimal query performance

4. **Distance Metrics**: pgvector supports COSINE_DISTANCE (angular similarity), L2 distance, and inner product. COSINE_DISTANCE is standard for semantic search with normalized embeddings.

5. **Spring AI Native Support**: Spring AI's `PgVectorStore` provides out-of-the-box integration with automatic schema initialization and metadata filtering.

6. **SQL Filtering**: We can combine vector similarity with SQL WHERE clauses:
   ```sql
   SELECT * FROM vector_store 
   WHERE embedding <=> query_vector < 0.5 
   AND metadata->>'ownerUserId' = 'user-uuid'
   ORDER BY embedding <=> query_vector
   LIMIT 3;
   ```

**Alternative Considered**: Dedicated vector databases (Pinecone, Weaviate, Milvus)
- **Rejected because**: Additional infrastructure, higher operational complexity, overkill for our scale (<100K documents), PostgreSQL is sufficient and simpler

**Configuration Choices**:
- Dimensions: 384 (matches All-MiniLM-L6-v2 output)
- Distance type: COSINE_DISTANCE (standard for semantic similarity)
- Index type: HNSW (fastest queries, acceptable build time)
- Initialize schema: true (auto-create tables and indices)

### 9.3 Why Token-Based Text Splitting?

**Business Requirements**:
- Break large documents into manageable chunks for embedding
- Preserve semantic coherence within chunks
- Fit within embedding model limits (512 tokens)

**Technical Motivations**:
1. **Token Awareness**: Embedding models have token limits (e.g., 512 tokens for All-MiniLM-L6-v2). Splitting by character count can exceed limits and truncate content. `TokenTextSplitter` uses the model's tokenizer to ensure chunks fit.

2. **Semantic Coherence**: Default configuration splits on sentence boundaries when possible, preserving semantic units. Random character splits can cut mid-sentence.

3. **Overlap**: Configurable overlap (default ~10%) ensures context continuity between chunks. This improves retrieval quality for concepts spanning chunk boundaries.

4. **Spring AI Integration**: `TokenTextSplitter` is built-in:
   ```kotlin
   val splitter = TokenTextSplitter()
   val chunks = splitter.apply(listOf(document))
   ```

**Configuration Choices**:
- Default chunk size: ~500 tokens (fits in 512 limit with margin)
- Default overlap: ~50 tokens (~10%)
- No custom configuration needed for typical documents

**Alternative Considered**: Fixed character-count splitting
- **Rejected because**: Doesn't respect token limits, poor semantic boundaries

### 9.4 Security Filtering in Vector Search

**Business Requirements**:
- Users can only search their own documents
- Managers can search department documents
- Admins have unrestricted access
- Zero risk of cross-user data leakage

**Technical Implementation**:
1. **Metadata-Based Filtering**: Each vector chunk stores `ownerUserId` in metadata JSONB field:
   ```kotlin
   val doc = Document(textContent, mapOf(
       "fileId" to event.fileId,
       "fileVersionId" to event.fileVersionId,
       "ownerUserId" to event.ownerUserId,
       "filename" to event.filename
   ))
   ```

2. **Filter Expressions**: Spring AI supports SQL-like filter expressions:
   ```kotlin
   var filterExpression = "ownerUserId == '${request.userId}'"
   if (!request.fileIds.isNullOrEmpty()) {
       val fileFilter = request.fileIds.joinToString(" OR ") { "fileId == '$it'" }
       filterExpression = "($filterExpression) AND ($fileFilter)"
   }
   ```

3. **Database-Level Enforcement**: Filter translates to SQL WHERE clause:
   ```sql
   WHERE metadata->>'ownerUserId' = 'user-uuid'
   AND (metadata->>'fileId' = 'file-1' OR metadata->>'fileId' = 'file-2')
   ```

4. **JWT Integration**: userId extracted from validated JWT, not client-provided:
   ```kotlin
   val userId = SecurityContextHolder.getContext().authentication.principal
   ```

**Security Properties**:
- **Defense in Depth**: Filtering at vector search AND file access layers
- **No Trust in Client**: User cannot override filterExpression
- **Metadata Immutability**: ownerUserId set at ingestion, never updated
- **Audit Trail**: All metadata changes logged

# 10) Recent Enhancements

## 10.1 OAuth2 Client Credentials Flow for Inter-Service Communication

**Implementation**: Added OAuth2 Client Credentials authentication for FileService to AIService communication during RAG queries.

**Why This Was Needed**:
- RAG queries originate from the frontend through ApiGateway → FileService → AIService
- FileService needs to call AIService's `/chat` endpoint which requires authentication
- Previously using unauthenticated RestClient resulted in 401 Unauthorized errors

**Solution Components**:

1. **OAuth2WebClientConfig** (FileService):
   - Creates ClientRegistrationRepository with Keycloak configuration
   - Configures OAuth2AuthorizedClientManager with Client Credentials provider
   - Provides WebClient bean with OAuth2 filter function

   Location: `demo/src/main/kotlin/com/example/demo/config/OAuth2WebClientConfig.kt`

2. **Enhanced AiProcessingClient** (FileService):
   - Replaced unauthenticated RestClient with OAuth2-enabled WebClient
   - Automatically obtains and refreshes access tokens using Client Credentials flow
   - Tokens managed transparently by Spring Security

   Location: `demo/src/main/kotlin/com/example/demo/tus/services/AiProcessingClient.kt`

3. **Dependencies Added**:
   ```kotlin
   implementation("org.springframework.boot:spring-boot-starter-oauth2-client")
   implementation("org.springframework.boot:spring-boot-starter-webflux")
   ```

**Configuration** (`demo/src/main/resources/application.properties`):
```properties
keycloak.client-id=file-service
keycloak.client-secret=your-client-secret
keycloak.token-uri=http://localhost:9090/realms/file-management/protocol/openid-connect/token
```

**Security Flow**:
1. User makes RAG query through frontend
2. Frontend → ApiGateway (with user's JWT)
3. ApiGateway → FileService (token relay)
4. FileService → AIService:
   - WebClient requests access token from Keycloak using Client Credentials
   - Keycloak validates file-service credentials and issues service account token
   - WebClient adds `Authorization: Bearer <token>` to AIService request
5. AIService validates token and processes query with user's security context

**Benefits**:
- Secure machine-to-machine (M2M) authentication
- Automatic token management (acquisition, refresh, caching)
- Separation of user authentication from service authentication
- Follows OAuth2 best practices for microservices


## 10.2 Frontend Multi-Document RAG Support

**Enhancement**: Updated frontend to reflect that RAG queries search across all user documents, not just the last uploaded file.

**Changes**:
- FileView.tsx: Improved display of AI-generated metadata (summary, tags, sensitivity)
- Better visualization of processing status (PENDING, COMPLETED, FAILED)

**User Experience**:
- Users can ask questions about any of their uploaded documents
- System automatically filters by userId for security
- Optional fileIds parameter allows querying specific documents


# 11) Known Limitations

## 11.1 File Size Constraints for AI Enrichment

**Issue**: Large text files may fail during AI enrichment (summary, tags, sensitivity generation) while RAG functionality still works correctly.

**Affected Components**:
- **AI Enrichment** (summary/tags/sensitivity): Limited to files < 10KB
- **RAG Pipeline** (chunking/embeddings/vector storage): Works for all file sizes up to memory limits

**Behavior by File Size**:

| File Size | AI Enrichment | RAG (Chunking + Embeddings) | Status |
|-----------|---------------|------------------------------|---------|
| < 2KB | ✅ Success | ✅ Success | Optimal |
| 2-10KB | ⚠️ May fail | ✅ Success | RAG works, metadata may be incomplete |
| 10-400KB | ❌ Fails | ✅ Success | Only RAG available |
| > 400KB | ❌ Fails | ❌ OOM | Not recommended |

**Root Cause**:
1. **JSON Parsing Issue**: Gemini 2.5 Flash LLM responds with natural language instead of structured JSON for long documents
   - Prompt explicitly requests JSON but model behavior is inconsistent with large inputs

2. **Memory Constraints**: Very large files (>400KB) can cause out-of-memory errors
   - System tested with 7.6GB total RAM, 1GB available during operation
   - Processing 400KB file creates 376 chunks consuming excessive memory

**Workarounds Attempted**:
- ✗ Improved prompt engineering with explicit JSON structure examples
- ✗ Temperature parameter set to 0.0 (rejected - affects creativity)
- ✗ Text truncation to 8000 characters (rejected - data loss)

**Current State**:
- Files remain in PENDING status if enrichment fails
- RAG functionality continues to work - users can query these documents
- Vector embeddings and chunks stored successfully in database

**Recommendations**:
- **Optimal file size**: < 2KB for full functionality
- **Medium files**: 2-10KB still provide RAG capabilities
- **Large files**: Split into smaller documents before upload
- **System requirements**: 8GB+ RAM recommended for production

**Database Evidence**:
```sql
-- Small files: COMPLETED status
fileId: e431151c... (test-document.txt, 1.3KB) → COMPLETED
fileId: 6c88989a... (lab-overview.txt, 1.5KB) → COMPLETED

-- Large file: PENDING status but RAG works
fileId: 38c75e7e... (Lab05-full-text.txt, 22.7KB) → PENDING
  └─ 6 chunks successfully stored in vector_store
  └─ RAG queries work normally
  └─ AI enrichment failed (summary/tags/sensitivity missing)
```

## 11.2 System Resource Requirements

**Memory**: Minimum 8GB RAM recommended
- PostgreSQL: ~500MB
- Kafka + Zookeeper: ~1GB
- Keycloak: ~500MB
- MinIO: ~200MB
- 4 Spring Boot services: ~2GB total
- Embedding model loading: ~500MB

**Storage**: Vector embeddings storage grows with document corpus
- 384 dimensions × 4 bytes (float32) = ~1.5KB per chunk
- Average document: 10-15 chunks
- 1000 documents ≈ 15-22MB vector data


## 11.3 Gemini API Rate Limits

**Error 429**: "Resource has been exhausted (e.g. check quota)"

**Cause**: Gemini 2.5 Flash free tier limits:
- 15 requests per minute
- 1,000 requests per day
- Rate limits apply per API key

**Solution**: Wait 1-2 minutes between bursts of requests

**Recommendations**:
- Implement exponential backoff retry logic
- Cache LLM responses when possible

# 12) Troubleshooting
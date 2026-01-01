package com.example.apigateway

import org.junit.jupiter.api.TestInstance
import org.slf4j.LoggerFactory
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Network
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.containers.output.Slf4jLogConsumer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import org.testcontainers.utility.MountableFile
import java.time.Duration

/**
 * ApiGateway IntegrationTestBase
 *
 * Scope:
 * - Starts PostgreSQL and MinIO containers.
 * - Boots the sidecar UserDetailService and demo service (file service) from their bootJars.
 * - Starts a Keycloak container importing the realm file found in project/keycloak.
 * - Exposes dynamic properties to the ApiGateway under test:
 *   - issuer-uri for Resource Server JWT validation (profile test)
 *   - overrides Gateway MVC route URIs to point to the mapped demo/UDS ports
 *
 * Rationale for having a separate base class from demo's IntegrationTestBase:
 * - The gateway’s E2E tests need Keycloak and route rewiring which are irrelevant to demo’s tests.
 * - Keeping them separate avoids cross-module test dependencies and reduces startup overhead when not needed.
 * - Shared logic would bring brittle inter-module arrows; duplication here is intentional and scoped.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Testcontainers
abstract class IntegrationTestBase {
    companion object {
        @JvmStatic
        private val network: Network = Network.newNetwork()

        @JvmStatic
        @Container
        private val postgres: PostgreSQLContainer<*> = PostgreSQLContainer("postgres:16-alpine").apply {
            withDatabaseName("demo_test")
            withUsername("test")
            withPassword("test")
            withNetwork(network)
            withNetworkAliases("pg")
        }

        @JvmStatic
        @Container
        private val minio: GenericContainer<*> = GenericContainer(DockerImageName.parse("quay.io/minio/minio:latest")).apply {
            withEnv("MINIO_ROOT_USER", "minioadmin")
            withEnv("MINIO_ROOT_PASSWORD", "minioadmin")
            withExposedPorts(9000, 9001)
            withNetwork(network)
            withNetworkAliases("minio")
            withCommand("server /data --console-address :9001")
            waitingFor(
                Wait.forHttp("/minio/health/ready").forPort(9000).withStartupTimeout(Duration.ofSeconds(90))
            )
        }

        @JvmStatic
        @Container
        private val keycloak: GenericContainer<*> = GenericContainer(DockerImageName.parse("quay.io/keycloak/keycloak:26.4")).apply {
            // Import realm from project keycloak dir
            val realmPath1 = java.nio.file.Paths.get("keycloak", "file-management-realm.json").toAbsolutePath()
            val realmPath2 = java.nio.file.Paths.get("..", "keycloak", "file-management-realm.json").normalize().toAbsolutePath()
            val hostRealm = if (java.nio.file.Files.exists(realmPath1)) realmPath1 else realmPath2
            withCopyFileToContainer(MountableFile.forHostPath(hostRealm), "/opt/keycloak/data/import/file-management-realm.json")
            withExposedPorts(8080)
            withEnv(mapOf(
                "KC_BOOTSTRAP_ADMIN_USERNAME" to "admin",
                "KC_BOOTSTRAP_ADMIN_PASSWORD" to "password",
                // Constrain JVM to avoid OOM on CI and speed up GC
                "JAVA_OPTS" to "-Xms512m -Xmx768m"
            ))
            withNetwork(network)
            withNetworkAliases("keycloak")
            withCommand("start-dev", "--import-realm")
            waitingFor(Wait.forLogMessage(".*Running the server in development mode.*", 1)
                .withStartupTimeout(Duration.ofSeconds(480)))
            // Log consumer per vedere i log del container durante i test
            val kcLogger = LoggerFactory.getLogger("keycloak-container")
            withLogConsumer(Slf4jLogConsumer(kcLogger))

        }

        @JvmStatic
        @Container
        private val uds: GenericContainer<*> = GenericContainer(DockerImageName.parse("eclipse-temurin:17-jre")).apply {
            withExposedPorts(8081)
            withNetwork(network)
            withNetworkAliases("uds")
            // Stream logs to help debug startup issues
            val udsLogger = LoggerFactory.getLogger("uds-container")
            withLogConsumer(Slf4jLogConsumer(udsLogger))
            waitingFor(Wait.forListeningPort().withStartupTimeout(Duration.ofSeconds(240)))
        }

        @JvmStatic
        @Container
        private val demo: GenericContainer<*> = GenericContainer(DockerImageName.parse("eclipse-temurin:17-jre")).apply {
            withExposedPorts(8082)
            withNetwork(network)
            // Stream logs to help debug startup issues
            val demoLogger = LoggerFactory.getLogger("demo-container")
            withLogConsumer(Slf4jLogConsumer(demoLogger))
            waitingFor(Wait.forListeningPort().withStartupTimeout(Duration.ofSeconds(240)))
        }

        @JvmStatic
        var udsBaseUrl: String = ""
        @JvmStatic
        var keycloakTokenUrl: String = ""
        @JvmStatic
        var issuerUri: String = ""
        @JvmStatic
        var demoBaseUrl: String = ""

        @JvmStatic
        @DynamicPropertySource
        fun register(reg: DynamicPropertyRegistry) {
            if (!postgres.isRunning) postgres.start()
            if (!minio.isRunning) minio.start()

            // Ensure Keycloak is running first so we can derive issuer and JWKs
            if (!keycloak.isRunning) keycloak.start()
            val kcPort = keycloak.getMappedPort(8080)
            val http = java.net.http.HttpClient.newHttpClient()

            // 1) Wait for master realm availability
            val masterWellKnown = "http://localhost:${kcPort}/realms/master/.well-known/openid-configuration"
            run {
                val startWait = System.currentTimeMillis()
                while (true) {
                    try {
                        val req = java.net.http.HttpRequest.newBuilder().uri(java.net.URI.create(masterWellKnown)).GET().build()
                        val resp = http.send(req, java.net.http.HttpResponse.BodyHandlers.ofString())
                        if (resp.statusCode() == 200) break
                    } catch (_: Exception) {}
                    if (System.currentTimeMillis() - startWait > 240_000) {
                        throw IllegalStateException("Keycloak master realm not available after 240s: $masterWellKnown")
                    }
                    Thread.sleep(1000)
                }
            }

            // 2) Ensure file-management realm exists; create via Admin API if missing
            val realmName = "file-management"
            val realmWellKnown = "http://localhost:${kcPort}/realms/${realmName}/.well-known/openid-configuration"
            var exists = false
            try {
                val checkReq = java.net.http.HttpRequest.newBuilder().uri(java.net.URI.create(realmWellKnown)).GET().build()
                val checkResp = http.send(checkReq, java.net.http.HttpResponse.BodyHandlers.ofString())
                exists = (checkResp.statusCode() == 200)
            } catch (_: Exception) { exists = false }
            if (!exists) {
                // Obtain admin token from master realm
                val form = listOf(
                    "grant_type" to "password",
                    "client_id" to "admin-cli",
                    "username" to "admin",
                    "password" to "password"
                ).joinToString("&") { it.first + "=" + java.net.URLEncoder.encode(it.second, Charsets.UTF_8) }
                val tokenReq = java.net.http.HttpRequest.newBuilder()
                    .uri(java.net.URI.create("http://localhost:${kcPort}/realms/master/protocol/openid-connect/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(form))
                    .build()
                val tokenResp = http.send(tokenReq, java.net.http.HttpResponse.BodyHandlers.ofString())
                if (tokenResp.statusCode() != 200) {
                    throw IllegalStateException("Failed to obtain Keycloak admin token: ${tokenResp.statusCode()} ${tokenResp.body()}")
                }
                val adminToken = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper().readTree(tokenResp.body()).get("access_token").asText()
                // Read realm JSON from repo and POST to /admin/realms
                val realmPath1 = java.nio.file.Paths.get("keycloak", "file-management-realm.json").toAbsolutePath()
                val realmPath2 = java.nio.file.Paths.get("..", "keycloak", "file-management-realm.json").normalize().toAbsolutePath()
                val hostRealm = if (java.nio.file.Files.exists(realmPath1)) realmPath1 else realmPath2
                val realmJson = java.nio.file.Files.readString(hostRealm)
                val importReq = java.net.http.HttpRequest.newBuilder()
                    .uri(java.net.URI.create("http://localhost:${kcPort}/admin/realms"))
                    .header("Authorization", "Bearer $adminToken")
                    .header("Content-Type", "application/json")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(realmJson))
                    .build()
                val importResp = http.send(importReq, java.net.http.HttpResponse.BodyHandlers.ofString())
                if (importResp.statusCode() != 201 && importResp.statusCode() != 409) { // 409 if already exists
                    throw IllegalStateException("Realm import failed: ${importResp.statusCode()} ${importResp.body()}")
                }
                // Wait until the realm becomes available
                val startWait = System.currentTimeMillis()
                while (true) {
                    try {
                        val req = java.net.http.HttpRequest.newBuilder().uri(java.net.URI.create(realmWellKnown)).GET().build()
                        val resp = http.send(req, java.net.http.HttpResponse.BodyHandlers.ofString())
                        if (resp.statusCode() == 200) break
                    } catch (_: Exception) {}
                    if (System.currentTimeMillis() - startWait > 240_000) {
                        throw IllegalStateException("Realm well-known not available after import: $realmWellKnown")
                    }
                    Thread.sleep(1000)
                }
            }

            issuerUri = "http://localhost:${kcPort}/realms/${realmName}"
            keycloakTokenUrl = "$issuerUri/protocol/openid-connect/token"

            // Start UDS app container
            if (!uds.isRunning) {
                // Copy bootJar
                var jarPath = java.nio.file.Paths.get("UserDetailService", "build", "libs", "UserDetailService-0.0.1-SNAPSHOT.jar").toAbsolutePath()
                if (!java.nio.file.Files.exists(jarPath)) {
                    jarPath = java.nio.file.Paths.get("..", "UserDetailService", "build", "libs", "UserDetailService-0.0.1-SNAPSHOT.jar").normalize().toAbsolutePath()
                }
                require(java.nio.file.Files.exists(jarPath)) { "UserDetailService bootJar not found at $jarPath. Build may have failed." }
                uds.withCopyFileToContainer(MountableFile.forHostPath(jarPath), "/app/app.jar")
                // Prefer connecting to Postgres via host mapped port to avoid Docker DNS alias issues on some setups
                val pgPortHost = postgres.getMappedPort(5432)
                val jdbcUrl = "jdbc:postgresql://host.docker.internal:${pgPortHost}/${postgres.databaseName}"
                val jwkSetUriInternal = "http://host.docker.internal:${kcPort}/realms/file-management/protocol/openid-connect/certs"

                uds.withEnv(mapOf(
                    "SPRING_DATASOURCE_URL" to jdbcUrl,
                    "SPRING_DATASOURCE_USERNAME" to postgres.username,
                    "SPRING_DATASOURCE_PASSWORD" to postgres.password,
                    "SPRING_DATASOURCE_DRIVER_CLASS_NAME" to "org.postgresql.Driver",
                    "SPRING_JPA_HIBERNATE_DDL_AUTO" to "update",
                    "SPRING_JPA_DATABASE_PLATFORM" to "org.hibernate.dialect.PostgreSQLDialect",
                    "SPRING_PROFILES_ACTIVE" to "test",
                    "SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWK_SET_URI" to jwkSetUriInternal,
                    "MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE" to "health,info",
                    "SERVER_PORT" to "8081"
                ))
                uds.withCommand("java", "-jar", "/app/app.jar")
                uds.start()
            }

            // Start Demo app container (FileService)
            if (!demo.isRunning) {
                var jarPath = java.nio.file.Paths.get("demo", "build", "libs", "demo-0.0.1-SNAPSHOT.jar").toAbsolutePath()
                if (!java.nio.file.Files.exists(jarPath)) {
                    jarPath = java.nio.file.Paths.get("..", "demo", "build", "libs", "demo-0.0.1-SNAPSHOT.jar").normalize().toAbsolutePath()
                }
                require(java.nio.file.Files.exists(jarPath)) { "demo bootJar not found at $jarPath. Build may have failed." }
                demo.withCopyFileToContainer(MountableFile.forHostPath(jarPath), "/app/app.jar")
                // Prefer connecting to Postgres via host mapped port to avoid Docker DNS alias issues on some setups
                val pgPortHost2 = postgres.getMappedPort(5432)
                val jdbcUrl = "jdbc:postgresql://host.docker.internal:${pgPortHost2}/${postgres.databaseName}"
                // Inside the container, prefer using host.docker.internal mapped Keycloak port to avoid DNS alias flakiness
                val jwkSetUriInternal = "http://host.docker.internal:${kcPort}/realms/file-management/protocol/openid-connect/certs"
                val minioPortHost = minio.getMappedPort(9000)
                demo.withEnv(mapOf(
                    "SPRING_DATASOURCE_URL" to jdbcUrl,
                    "SPRING_DATASOURCE_USERNAME" to postgres.username,
                    "SPRING_DATASOURCE_PASSWORD" to postgres.password,
                    "SPRING_DATASOURCE_DRIVER_CLASS_NAME" to "org.postgresql.Driver",
                    "SPRING_JPA_HIBERNATE_DDL_AUTO" to "update",
                    "SPRING_JPA_DATABASE_PLATFORM" to "org.hibernate.dialect.PostgreSQLDialect",
                    "SPRING_PROFILES_ACTIVE" to "test",
                    // Use host.docker.internal to reach MinIO via mapped host port to avoid DNS alias issues
                    "STORAGE_MINIO_ENDPOINT" to "http://host.docker.internal:${minioPortHost}",
                    "STORAGE_MINIO_BUCKET" to "test-bucket",
                    "STORAGE_MINIO_ACCESSKEY" to "minioadmin",
                    "STORAGE_MINIO_SECRETKEY" to "minioadmin",
                    // UDS reachable via network alias is fine
                    "USER_SERVICE_BASE_URL" to "http://uds:8081",
                    // decommenting the following causes issues
                    //"SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI" to issuerUriInternal,
                    "SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWK_SET_URI" to jwkSetUriInternal,
                    "SERVER_PORT" to "8082",
                    // Enable DEBUG logging in demo container to troubleshoot MinIO/bucket/config issues during tests
                    "LOGGING_LEVEL_ROOT" to "DEBUG",
                    "LOGGING_LEVEL_COM_EXAMPLE_DEMO" to "DEBUG",
                    "LOGGING_LEVEL_IO_MINIO" to "DEBUG",
                    "LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_SECURITY" to "DEBUG",
                    "LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_WEB" to "DEBUG"
                ))
                demo.withCommand("java", "-jar", "/app/app.jar")
                demo.start()
            }

            udsBaseUrl = "http://localhost:${uds.getMappedPort(8081)}"
            demoBaseUrl = "http://localhost:${demo.getMappedPort(8082)}"

            // Proactively wait for UDS and demo HTTP readiness on mapped host ports to avoid early 5xx/connection errors
            fun waitHttp(url: String, timeoutMs: Long, label: String) {
                val client = java.net.http.HttpClient.newHttpClient()
                val start = System.currentTimeMillis()
                while (true) {
                    try {
                        val req = java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create(url))
                            .header("Accept", "*/*")
                            .GET()
                            .build()
                        val resp = client.send(req, java.net.http.HttpResponse.BodyHandlers.discarding())
                        // consider 2xx-4xx as ready: service is listening and responding
                        if (resp.statusCode() in 200..499) {
                            // small settle time to absorb late initializers
                            Thread.sleep(500)
                            return
                        }
                    } catch (_: Exception) { }
                    if (System.currentTimeMillis() - start > timeoutMs) {
                        throw IllegalStateException("$label not ready after ${timeoutMs / 1000}s: $url")
                    }
                    Thread.sleep(500)
                }
            }
            val udsPort = uds.getMappedPort(8081)
            waitHttp("http://localhost:$udsPort/", 240_000, "UDS")
            val demoPort = demo.getMappedPort(8082)
            waitHttp("http://localhost:$demoPort/", 240_000, "Demo service")

            // Configure the gateway under test (runs in-host JVM). Prefer direct JWK Set URI to avoid well-known timing issues
            val jwkSetExternal = "http://localhost:${kcPort}/realms/${realmName}/protocol/openid-connect/certs"
            reg.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { jwkSetExternal }

            // Proactively wait for JWK Set endpoint to be available to avoid lazy JwtDecoder failures
            run {
                val start = System.currentTimeMillis()
                while (true) {
                    try {
                        val req = java.net.http.HttpRequest.newBuilder().uri(java.net.URI.create(jwkSetExternal)).GET().build()
                        val resp = http.send(req, java.net.http.HttpResponse.BodyHandlers.ofString())
                        if (resp.statusCode() == 200) break
                    } catch (_: Exception) {}
                    if (System.currentTimeMillis() - start > 240_000) {
                        throw IllegalStateException("JWK Set endpoint not available after 240s: $jwkSetExternal")
                    }
                    Thread.sleep(500)
                }
            }

            // Define full Gateway MVC routes programmatically to avoid YAML merging issues
            // IMPORTANT (test profile): do NOT apply TokenRelay filter. We already accept Bearer JWT and must forward it as-is.
            // Route 0: files -> demo
            reg.add("spring.cloud.gateway.server.webmvc.routes[0].id") { "files" }
            reg.add("spring.cloud.gateway.server.webmvc.routes[0].uri") { demoBaseUrl }
            reg.add("spring.cloud.gateway.server.webmvc.routes[0].predicates[0]") { "Path=/api/v1/files/**" }
            // Route 1: users -> uds
            reg.add("spring.cloud.gateway.server.webmvc.routes[1].id") { "users" }
            reg.add("spring.cloud.gateway.server.webmvc.routes[1].uri") { udsBaseUrl }
            reg.add("spring.cloud.gateway.server.webmvc.routes[1].predicates[0]") { "Path=/api/v1/users/**" }
            // Route 2: departments -> uds
            reg.add("spring.cloud.gateway.server.webmvc.routes[2].id") { "departments" }
            reg.add("spring.cloud.gateway.server.webmvc.routes[2].uri") { udsBaseUrl }
            reg.add("spring.cloud.gateway.server.webmvc.routes[2].predicates[0]") { "Path=/api/v1/departments,/api/v1/departments/**" }
            // Route 3: uploads -> demo
            reg.add("spring.cloud.gateway.server.webmvc.routes[3].id") { "uploads" }
            reg.add("spring.cloud.gateway.server.webmvc.routes[3].uri") { demoBaseUrl }
            reg.add("spring.cloud.gateway.server.webmvc.routes[3].predicates[0]") { "Path=/api/v1/uploads,/api/v1/uploads/**" }
        }
    }
}

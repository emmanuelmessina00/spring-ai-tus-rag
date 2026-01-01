package com.example.demo.support

import org.junit.jupiter.api.TestInstance
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.Network
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import org.testcontainers.utility.MountableFile
import java.time.Duration

/**
 * Demo IntegrationTestBase
 *
 * Scope:
 * - Starts PostgreSQL and MinIO Testcontainers shared on a network.
 * - Builds and boots the UserDetailService (UDS) once as a sidecar container and exposes its mapped base URL
 *   through DynamicPropertySource so the demo service can call it via the real HTTP client during tests.
 * - Registers Spring properties for the demo app under test (datasource, MinIO, user.service.base-url).
 *
 * This base is intentionally located in the demo module and tailored for tests of the demo service only.
 * The ApiGateway module has its own IntegrationTestBase, which additionally starts Keycloak and the demo
 * service itself as sidecars and wires the gateway to them. The two bases serve different purposes and are
 * not meant to be de-duplicated into a single class to avoid cross-module test coupling.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class IntegrationTestBase {
    companion object {
        @JvmStatic
        private val postgres: PostgreSQLContainer<*> = PostgreSQLContainer("postgres:16-alpine").apply {
            withDatabaseName("demo_test")
            withUsername("test")
            withPassword("test")
            withNetwork(Network.SHARED)
            withNetworkAliases("pg")
        }

        @JvmStatic
        private val minio: GenericContainer<*> = GenericContainer(DockerImageName.parse("quay.io/minio/minio:latest")).apply {
            withEnv("MINIO_ROOT_USER", "minioadmin")
            withEnv("MINIO_ROOT_PASSWORD", "minioadmin")
            withExposedPorts(9000, 9001)
            withNetwork(Network.SHARED)
            withNetworkAliases("minio")
            withCommand("server /data --console-address :9001")
            // Prefer HTTP health endpoint to avoid log format fragility
            waitingFor(
                Wait.forHttp("/minio/health/ready").forPort(9000)
                    .withStartupTimeout(Duration.ofSeconds(90))
            )
        }

        @JvmStatic
        private val uds: GenericContainer<*> = GenericContainer(DockerImageName.parse("eclipse-temurin:17-jre")).apply {
            withExposedPorts(8081)
            withNetwork(Network.SHARED)
            waitingFor(Wait.forListeningPort().withStartupTimeout(Duration.ofSeconds(240)))
        }

        @JvmStatic
        var udsBaseUrl: String = ""

        @JvmStatic
        @DynamicPropertySource
        fun registerDataSource(registry: DynamicPropertyRegistry) {
            if (!postgres.isRunning) {
                postgres.start()
            }
            // Start MinIO
            if (!minio.isRunning) {
                minio.start()
            }

            // Build and start the UserDetailService container with correct datasource pointing to the same Postgres
            if (!uds.isRunning) {
                // Copy built bootJar into container and run it
                // Resolve bootJar from root or when running inside demo module
                var jarPath = java.nio.file.Paths.get("UserDetailService", "build", "libs", "UserDetailService-0.0.1-SNAPSHOT.jar").toAbsolutePath()
                if (!java.nio.file.Files.exists(jarPath)) {
                    jarPath = java.nio.file.Paths.get("..", "UserDetailService", "build", "libs", "UserDetailService-0.0.1-SNAPSHOT.jar").normalize().toAbsolutePath()
                }
                require(java.nio.file.Files.exists(jarPath)) { "UserDetailService bootJar not found at $jarPath. Build may have failed." }
                uds.withCopyFileToContainer(MountableFile.forHostPath(jarPath), "/app/app.jar")
                val jdbcUrl = "jdbc:postgresql://pg:5432/${postgres.databaseName}"
                uds.withEnv(mapOf(
                    "SPRING_DATASOURCE_URL" to jdbcUrl,
                    "SPRING_DATASOURCE_USERNAME" to postgres.username,
                    "SPRING_DATASOURCE_PASSWORD" to postgres.password,
                    "SPRING_JPA_HIBERNATE_DDL_AUTO" to "update",
                    "SPRING_PROFILES_ACTIVE" to "test",
                    "MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE" to "health,info",
                    "SERVER_PORT" to "8081",
                    // If UDS ever needs MinIO, use the internal alias
                    "STORAGE_MINIO_ENDPOINT" to "http://minio:9000"
                ))
                uds.withCommand("java", "-jar", "/app/app.jar")
                uds.start()
            }

            // Provide Spring Boot properties for the demo app under test
            registry.add("spring.datasource.url") { postgres.jdbcUrl }
            registry.add("spring.datasource.username") { postgres.username }
            registry.add("spring.datasource.password") { postgres.password }
            registry.add("spring.datasource.driver-class-name") { "org.postgresql.Driver" }
            registry.add("spring.jpa.hibernate.ddl-auto") { "update" }
            registry.add("spring.flyway.enabled") { "false" }
            registry.add("spring.jpa.show-sql") { "false" }

            val minioEndpoint = "http://localhost:${minio.getMappedPort(9000)}"
            registry.add("storage.minio.endpoint") { minioEndpoint }
            registry.add("storage.minio.bucket") { "test-bucket" }
            registry.add("storage.minio.accessKey") { "minioadmin" }
            registry.add("storage.minio.secretKey") { "minioadmin" }

            udsBaseUrl = "http://localhost:${uds.getMappedPort(8081)}"
            registry.add("user.service.base-url") { udsBaseUrl }
        }
    }
}
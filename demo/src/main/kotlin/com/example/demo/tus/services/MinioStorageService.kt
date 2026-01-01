package com.example.demo.tus.services

import io.minio.BucketExistsArgs
import io.minio.ComposeObjectArgs
import io.minio.ComposeSource
import io.minio.GetObjectArgs
import io.minio.MakeBucketArgs
import io.minio.MinioClient
import io.minio.PutObjectArgs
import io.minio.RemoveObjectArgs
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.stereotype.Service
import java.io.ByteArrayInputStream
import java.io.InputStream

@Service
class MinioStorageService(
    private val minioClient: MinioClient
) : StorageService {
    override fun putObject(bucket: String, objectName: String, bytes: ByteArray) {
        ByteArrayInputStream(bytes).use { input ->
            minioClient.putObject(
                PutObjectArgs.builder()
                    .bucket(bucket)
                    .`object`(objectName)
                    .stream(input, bytes.size.toLong(), -1)
                    .build()
            )
        }
    }

    override fun putObjectStream(bucket: String, objectName: String, input: InputStream, size: Long) {
        input.use { ins ->
            minioClient.putObject(
                PutObjectArgs.builder()
                    .bucket(bucket)
                    .`object`(objectName)
                    .stream(ins, size, -1)
                    .build()
            )

        }
    }

    override fun getObject(bucket: String, objectName: String): InputStream {
        return minioClient.getObject(
            GetObjectArgs.builder().bucket(bucket).`object`(objectName).build()
        )
    }

    override fun deleteObject(bucket: String, objectName: String) {
        try {
            minioClient.removeObject(
                RemoveObjectArgs.builder().bucket(bucket).`object`(objectName).build()
            )
        } catch (_: Exception) {
            // ignore missing
        }
    }

    override fun composeObjects(bucket: String, sources: List<String>, destinationObject: String) {
        val composeSources = sources.map { src ->
            ComposeSource.builder().bucket(bucket).`object`(src).build()
        }
        minioClient.composeObject(
            ComposeObjectArgs.builder()
                .bucket(bucket)
                .`object`(destinationObject)
                .sources(composeSources)
                .build()
        )
    }

    override fun ensureBucket(bucket: String) {
        val exists = minioClient.bucketExists(
            BucketExistsArgs.builder().bucket(bucket).build()
        )
        if (!exists) {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucket).build())
        }
    }

}

@Configuration
class MinioConfig {
    @Bean
    fun minioClient(
        @Value("\${storage.minio.endpoint}") endpoint: String,
        @Value("\${storage.minio.accessKey}") accessKey: String,
        @Value("\${storage.minio.secretKey}") secretKey: String,
    ): MinioClient = MinioClient.builder()
        .endpoint(endpoint)
        .credentials(accessKey, secretKey)
        .build()
}

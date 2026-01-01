package com.example.demo.tus.services

import io.minio.*
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Test
import org.mockito.kotlin.*
import java.io.ByteArrayInputStream

class MinioStorageServiceTest {

    private val minio: MinioClient = mock()
    private val service = MinioStorageService(minio)

    @Test
    fun `putObject sends bytes to MinIO`() {
        whenever(minio.putObject(any())).thenReturn(mock())
        service.putObject("bkt", "obj", "hello".toByteArray())
        verify(minio).putObject(any())
    }

    @Test
    fun `putObjectStream delegates to MinIO`() {
        whenever(minio.putObject(any())).thenReturn(ObjectWriteResponse(null, null, null, null, null, null))
        val data = ByteArrayInputStream("data".toByteArray())
        service.putObjectStream("bkt", "obj", data, 4)
        verify(minio).putObject(any())
    }

    @Test
    fun `getObject delegates to MinIO`() {
        val bytes = "abc".toByteArray()
        val response: GetObjectResponse = mock()
        whenever(response.readAllBytes()).thenReturn(bytes)
        whenever(minio.getObject(any())).thenReturn(response)
        val ins = service.getObject("bkt", "obj")
        ins.use { i ->
            val read = i.readAllBytes()
            assert(String(read) == "abc")
        }
        verify(minio).getObject(any())
    }

    @Test
    fun `deleteObject swallows underlying errors`() {
        whenever(minio.removeObject(any())).thenThrow(RuntimeException("not found"))
        assertDoesNotThrow {
            service.deleteObject("bkt", "missing")
        }
        verify(minio).removeObject(any())
    }

    @Test
    fun `composeObjects calls compose with all sources`() {
        whenever(minio.composeObject(any())).thenReturn(ObjectWriteResponse(null, null, null, null, null, null))
        service.composeObjects("bkt", listOf("a", "b", "c"), "dest")
        verify(minio).composeObject(any())
    }

    @Test
    fun `ensureBucket creates when absent`() {
        whenever(minio.bucketExists(any())).thenReturn(false)
        org.mockito.Mockito.doNothing().`when`(minio).makeBucket(any())
        service.ensureBucket("new-bucket")
        verify(minio).makeBucket(any())
    }

    @Test
    fun `ensureBucket does not create when exists`() {
        whenever(minio.bucketExists(any())).thenReturn(true)
        service.ensureBucket("existing")
        verify(minio, never()).makeBucket(any())
    }
}

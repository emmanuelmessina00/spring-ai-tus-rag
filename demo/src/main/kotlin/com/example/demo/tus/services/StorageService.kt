package com.example.demo.tus.services

import java.io.InputStream

interface StorageService {
    fun putObject(bucket: String, objectName: String, bytes: ByteArray)
    fun putObjectStream(bucket: String, objectName: String, input: InputStream, size: Long)
    fun getObject(bucket: String, objectName: String): InputStream
    fun deleteObject(bucket: String, objectName: String)
    fun composeObjects(bucket: String, sources: List<String>, destinationObject: String)
    fun ensureBucket(bucket: String)
}
package com.example.aiservice.events

data class FileUploadedEvent(
    val fileVersionId: String,
    val fileId: String,
    val ownerUserId: String,
    val filename: String,
    val contentType: String
)
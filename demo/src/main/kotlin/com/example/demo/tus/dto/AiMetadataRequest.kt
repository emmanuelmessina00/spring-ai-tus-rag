package com.example.demo.tus.dto

data class AiMetadataRequest(
    val summary: String?,
    val keywords: List<String>?,
    val sensitivity: String?,
    val aiProcessingStatus: String? = "COMPLETED"
)
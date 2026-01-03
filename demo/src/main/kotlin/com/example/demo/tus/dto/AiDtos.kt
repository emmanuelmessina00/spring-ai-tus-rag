package com.example.demo.tus.dto

data class ChatRequest(
    val question: String,
    val fileIds: List<String>? = null
)

data class ChatResponse(
    val answer: String
)
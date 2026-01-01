package com.example.aiservice.entities

import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "file_enrichments")
class FileEnrichmentEntity (
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,

    @Column(nullable = false, unique = true)
    var fileId: String = "", // logic link to fileService
    @Column(nullable = false)
    var fileVersionId: String = "",

    @Column(columnDefinition = "TEXT")
    var summary: String? = null,

    @ElementCollection
    var tags: MutableList<String> = mutableListOf(),

    var sentiment: String? = null,

    var processingStatus: String = "PENDING" // PENDING, COMPLETED, FAILED
)
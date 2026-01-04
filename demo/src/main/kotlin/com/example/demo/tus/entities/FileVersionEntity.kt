package com.example.demo.tus.entities

import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.Instant
import java.util.UUID
import org.hibernate.proxy.HibernateProxy

@Entity
@Table(
    name = "file_versions",
    indexes = [
        Index(name = "idx_file_versions_file_id", columnList = "file_id"),
        Index(name = "idx_file_versions_version_no", columnList = "version_number")
    ],
    uniqueConstraints = [
        UniqueConstraint(name = "uk_file_version_per_file", columnNames = ["file_id", "version_number"])
    ]
)
class FileVersionEntity(
    @Id
    @Column(columnDefinition = "uuid")
    var id: UUID = UUID.randomUUID(),

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "file_id", nullable = false)
    var file: FileEntity,

    @Column(name = "version_number", nullable = false)
    var versionNumber: Int,

    @Column(nullable = false)
    var size: Long,

    @Column(nullable = true)
    var checksum: String? = null,

    @Column(nullable = true, length = 255)
    var contentType: String? = null,

    @Column(nullable = true, length = 500)
    var filename: String? = null,

    // Canonical object key
    @Column(nullable = false)
    var objectKey: String,

    // Original TUS final object key (kept to not break concatenation)
    @Column(name = "original_object_key", nullable = true, length = 1000)
    var originalObjectKey: String? = null,

    @Column(nullable = false)
    var uploadDate: Instant = Instant.now(),

    @Column(columnDefinition = "TEXT")
    var summary: String? = null,

    @ElementCollection
    @CollectionTable(name = "file_version_keywords", joinColumns = [JoinColumn(name = "version_id")])
    @Column(name = "keyword")
    var keywords: MutableList<String> = mutableListOf(),

    @Column(length = 50)
    var sensitivity: String? = null,

    @Column(name = "ai_processing_status", length = 20)
    var aiProcessingStatus: String? = null
)
{
    override fun equals(other: Any?): Boolean {
        if (other == null) return false
        if (this === other) return true
        val thisClass = if (this is HibernateProxy) this.hibernateLazyInitializer.persistentClass else this.javaClass
        val otherClass = if (other is HibernateProxy) other.hibernateLazyInitializer.persistentClass else other.javaClass
        if (thisClass != otherClass) return false
        other as FileVersionEntity
        return this.id != null && this.id == other.id
    }

    override fun hashCode(): Int = 31
}
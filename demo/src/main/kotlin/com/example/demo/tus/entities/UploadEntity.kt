package com.example.demo.tus.entities

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID
import org.hibernate.proxy.HibernateProxy

@Entity
@Table(
    name = "uploads",
    indexes = [
        Index(name = "idx_uploads_status", columnList = "status"),
        Index(name = "idx_uploads_content_type", columnList = "content_type"),
        Index(name = "idx_uploads_uploader_id", columnList = "uploader_id"),
        Index(name = "idx_uploads_created_at", columnList = "created_at"),
        Index(name = "idx_uploads_target_file_id", columnList = "target_file_id")
    ]
)
class UploadEntity(
    @Id
    @Column(columnDefinition = "uuid")
    var id: UUID = UUID.randomUUID(),

    @Column(length = 500)
    var filename: String? = null,
    @Column(length = 255)
    var contentType: String? = null,

    var length: Long? = null,
    @Column(name = "upload_offset")
    var offset: Long = 0,

    @Column(columnDefinition = "text")
    var rawMetadataHeader: String? = null,

    var status: String = "PENDING",

    @Column(length = 255)
    var bucket: String,
    var objectKey: String? = null,

    var chunkCount: Int = 0,

    var checksum: String? = null,

    var concatType: String = "NONE",
    var uploadConcatHeader: String? = null,
    
    var mergeMode: String = "SERVER_SIDE",

    @Column(nullable = false)
    var expiresAtEpochMillis: Long,

    @Column(nullable = false)
    var createdAt: Instant,
    var completedAt: Instant? = null,

    // Uploader identifier (UUID from authenticated user)
    @Column(name = "uploader_id", columnDefinition = "uuid", nullable = true)
    var uploaderId: java.util.UUID? = null,

    // Visibility intent captured at upload time via Upload-Metadata (scope)
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(name = "desired_visibility", nullable = false, length = 20)
    var desiredVisibility: FileVisibility = FileVisibility.PERSONAL,

    // Optional department for DEPARTMENT scope; may be null and resolved later via UDS
    @Column(name = "desired_department", length = 100)
    var desiredDepartment: String? = null,

    // If this upload is meant to create a new version for an existing File
    @Column(name = "target_file_id", columnDefinition = "uuid", nullable = true)
    var targetFileId: UUID? = null,


    // Buffering fields for server-side accumulation before creating S3 parts
    var tempFilePath: String? = null,
    var bufferedSize: Long = 0,
){
    override fun equals(other: Any?): Boolean {
        if (other == null) return false
        if (this === other) return true
        val thisClass = if (this is HibernateProxy) this.hibernateLazyInitializer.persistentClass else this.javaClass
        val otherClass = if (other is HibernateProxy) other.hibernateLazyInitializer.persistentClass else other.javaClass
        if (thisClass != otherClass) return false
        other as UploadEntity
        return this.id != null && this.id == other.id
    }

    override fun hashCode(): Int = 31
}
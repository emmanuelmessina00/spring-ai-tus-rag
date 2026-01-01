package com.example.demo.tus.entities

import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.PrePersist
import jakarta.persistence.PreUpdate
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID
import org.hibernate.proxy.HibernateProxy

@Entity
@Table(name = "files")
class FileEntity(
    @Id
    @Column(columnDefinition = "uuid")
    var id: UUID = UUID.randomUUID(),

    // Optional link to business owner (UserDetailService UUID)
    @Column(columnDefinition = "uuid", nullable = true)
    var ownerUserId: UUID? = null,

    // Visibility: PERSONAL or DEPARTMENT
    @Column(nullable = false)
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    var visibility: FileVisibility = FileVisibility.PERSONAL,

    // Department for DEPARTMENT visibility
    @Column(nullable = true, length = 100)
    var department: String? = null,

    @Column(nullable = false)
    var createdAt: Instant = Instant.now(),

    @Column(nullable = false)
    var updatedAt: Instant = Instant.now(),

    // Reference to the current/latest version
    @ManyToOne(fetch = FetchType.LAZY) //modo standard di JPA per dire "Questa entità (FileEntity) ha un ID (current_version_id) che si riferisce a un'altra entità (FileVersionEntity). non è @OneToOne
    @JoinColumn(name = "current_version_id")
    var currentVersion: FileVersionEntity? = null,

    // Back-reference: all versions belonging to this file
    @OneToMany(mappedBy = "file", cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.LAZY)
    val versions: MutableList<FileVersionEntity> = mutableListOf(),

    // Back-reference: shares for this file
    @OneToMany(mappedBy = "file", cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.LAZY)
    val shares: MutableList<FileShareEntity> = mutableListOf(),
)
{
    @PrePersist
    fun onCreate() {
        val now = Instant.now()
        createdAt = now
        updatedAt = now
    }

    @PreUpdate
    fun onUpdate() {
        updatedAt = Instant.now()
    }

    override fun equals(other: Any?): Boolean {
        if (other == null) return false
        if (this === other) return true
        val thisClass = if (this is HibernateProxy) this.hibernateLazyInitializer.persistentClass else this.javaClass
        val otherClass = if (other is HibernateProxy) other.hibernateLazyInitializer.persistentClass else other.javaClass
        if (thisClass != otherClass) return false
        other as FileEntity
        // If id is null (not persisted yet), do not consider equal to anything else
        return this.id != null && this.id == other.id
    }

    override fun hashCode(): Int = 31
}
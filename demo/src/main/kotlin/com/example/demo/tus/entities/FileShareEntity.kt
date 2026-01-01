package com.example.demo.tus.entities

import jakarta.persistence.*
import java.time.Instant
import java.util.UUID
import org.hibernate.proxy.HibernateProxy

@Entity
@Table(
    name = "file_shares",
    indexes = [
        Index(name = "idx_file_shares_file_id", columnList = "file_id"),
        Index(name = "idx_file_shares_user_id", columnList = "user_id")
    ],
    uniqueConstraints = [
        UniqueConstraint(name = "uk_share_per_file_user", columnNames = ["file_id", "user_id"])
    ]
)
class FileShareEntity(
    @Id
    @Column(columnDefinition = "uuid")
    var id: UUID = UUID.randomUUID(),

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "file_id", nullable = false)
    var file: FileEntity,

    //non @ManyToOne per architettura a microservizi, cosi questo modulo File Manager (tus) non deve dipendere e conoscere la classe UserEntity di un altro modulo
    @Column(name = "user_id", columnDefinition = "uuid", nullable = false)
    var userId: UUID,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var permission: Permission = Permission.READ,

    @Column(nullable = false)
    var createdAt: Instant = Instant.now(),

    @Column(nullable = false)
    var updatedAt: Instant = Instant.now(),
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
        other as FileShareEntity
        return this.id != null && this.id == other.id
    }

    override fun hashCode(): Int = 31
}

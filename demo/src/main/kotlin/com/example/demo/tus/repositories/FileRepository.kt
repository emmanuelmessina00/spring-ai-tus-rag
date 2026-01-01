package com.example.demo.tus.repositories

import com.example.demo.tus.entities.FileEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import jakarta.persistence.LockModeType
import java.util.Optional
import java.util.UUID

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import com.example.demo.tus.entities.FileVisibility



interface FileRepository: JpaRepository<FileEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)

    @Query("select f from FileEntity f where f.id = :id")

    fun findByIdForUpdate(@Param("id") id: UUID): Optional<FileEntity>



    fun findByOwnerUserId(ownerUserId: UUID): List<FileEntity>

    fun findByOwnerUserId(ownerUserId: UUID, pageable: Pageable): Page<FileEntity>

    

    fun findByVisibility(visibility: FileVisibility): List<FileEntity>

    fun findByVisibility(visibility: FileVisibility, pageable: Pageable): Page<FileEntity>



    fun findByVisibilityAndDepartment(visibility: FileVisibility, department: String): List<FileEntity>

    fun findByVisibilityAndDepartment(visibility: FileVisibility, department: String, pageable: Pageable): Page<FileEntity>

}

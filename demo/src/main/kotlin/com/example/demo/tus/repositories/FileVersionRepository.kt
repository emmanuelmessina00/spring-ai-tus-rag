package com.example.demo.tus.repositories

import com.example.demo.tus.entities.FileEntity
import com.example.demo.tus.entities.FileVersionEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface FileVersionRepository: JpaRepository<FileVersionEntity, UUID> {
    fun countByFile(file: FileEntity): Long

    @Query("select coalesce(max(v.versionNumber), 0) from FileVersionEntity v where v.file = :file")
    fun findMaxVersionNumber(@Param("file") file: FileEntity): Int
}
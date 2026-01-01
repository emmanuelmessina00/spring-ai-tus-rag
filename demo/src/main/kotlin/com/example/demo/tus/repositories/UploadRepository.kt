package com.example.demo.tus.repositories

import com.example.demo.tus.entities.UploadEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.stereotype.Repository

@Repository
interface UploadRepository : JpaRepository<UploadEntity, java.util.UUID>, JpaSpecificationExecutor<UploadEntity> {
}
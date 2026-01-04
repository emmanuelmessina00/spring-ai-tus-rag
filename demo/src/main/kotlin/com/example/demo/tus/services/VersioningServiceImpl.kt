package com.example.demo.tus.services

import com.example.demo.tus.entities.FileEntity
import com.example.demo.tus.entities.FileVersionEntity
import com.example.demo.tus.entities.UploadEntity
import com.example.demo.tus.repositories.FileRepository
import com.example.demo.tus.repositories.FileVersionRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
class VersioningServiceImpl(
    private val fileRepo: FileRepository,
    private val versionRepo: FileVersionRepository,
    private val storage: StorageService,
): VersioningService {

    private val log = LoggerFactory.getLogger(VersioningServiceImpl::class.java)

    private fun canonicalObjectKey(fileId: java.util.UUID, versionNumber: Int, filename: String?, uploadId: java.util.UUID): String {
        val safe = (filename ?: "file-$uploadId").replace(Regex("[^A-Za-z0-9._-]"), "_")
        return "uploads/$fileId/v$versionNumber/$safe"
    }

    @Transactional
    override fun materializeFromCompletedUpload(upload: UploadEntity): Pair<FileEntity, FileVersionEntity> {
        require(upload.status == "COMPLETED") { "Upload must be COMPLETED" }
        //If the upload targets an existing file, create a new version for that file
        val existingFileId = upload.targetFileId
        return if (existingFileId != null) {
            val file = fileRepo.findByIdForUpdate(existingFileId).orElseThrow { IllegalStateException("Target file not found: $existingFileId") }
            val next = (versionRepo.findMaxVersionNumber(file)) + 1
            val objectKey = upload.objectKey ?: ""
            val version = FileVersionEntity(
                file = file,
                versionNumber = next,
                size = upload.length ?: upload.offset,
                checksum = upload.checksum,
                contentType = upload.contentType,
                filename = upload.filename,
                objectKey = objectKey,
                originalObjectKey = objectKey,
                uploadDate = upload.completedAt ?: Instant.now(),
                aiProcessingStatus = "PENDING"
            )
            val savedVersion = versionRepo.save(version)
            file.currentVersion = savedVersion
            val savedFile = fileRepo.save(file)
            // Ensure canonical object key structure uploads/{fileId}/v{n}/{object}
            try {
                val canonical = canonicalObjectKey(savedFile.id, savedVersion.versionNumber, upload.filename, upload.id)
                if (objectKey != canonical) {
                    val size = upload.length ?: upload.offset
                    storage.getObject(upload.bucket, objectKey).use { input ->
                        storage.putObjectStream(upload.bucket, canonical, input, size)
                    }
                    // Delete old object key after successful copy
                    //storage.deleteObject(upload.bucket, objectKey)
                    savedVersion.objectKey = canonical
                    versionRepo.save(savedVersion)
                    log.info("event=objectkey_canonicalized fileId={} version={} from={} to={}", savedFile.id, savedVersion.versionNumber, objectKey, canonical)
                }
            } catch (ex: Exception) {
                // Do not fail materialization if rename fails; keep original key
                log.warn("event=objectkey_canonicalization_failed uploadId={} fileId={} version={} fromKey={} error={}", upload.id, savedFile.id, savedVersion.versionNumber, objectKey, ex.message)
            }
            log.info("event=materialize_version fileId={} version={} uploadId={} objectKey={}", savedFile.id, savedVersion.versionNumber, upload.id, savedVersion.objectKey)
            Pair(savedFile, savedVersion)
        } else {
            // First upload creates a new File and its version 1
            val file = FileEntity(
                ownerUserId = upload.uploaderId,
                visibility = upload.desiredVisibility,
                department = if (upload.desiredVisibility == com.example.demo.tus.entities.FileVisibility.PERSONAL) null else upload.desiredDepartment
            )
            val savedFile = fileRepo.save(file)
            log.info("event=file_create fileId={}", savedFile.id)
            val versionNumber = 1
            val objectKey = upload.objectKey ?: ""
            val version = FileVersionEntity(
                file = savedFile,
                versionNumber = versionNumber,
                size = upload.length ?: upload.offset,
                checksum = upload.checksum,
                contentType = upload.contentType,
                filename = upload.filename,
                objectKey = objectKey,
                originalObjectKey = objectKey,
                uploadDate = upload.completedAt ?: Instant.now(),
                aiProcessingStatus = "PENDING"
            )
            val savedVersion = versionRepo.save(version)
            // Update file currentVersion pointer
            savedFile.currentVersion = savedVersion
            fileRepo.save(savedFile)
            // Ensure canonical object key structure uploads/{fileId}/v{n}/{object}
            try {
                val canonical = canonicalObjectKey(savedFile.id, savedVersion.versionNumber, upload.filename, upload.id)
                if (objectKey != canonical) {
                    val size = upload.length ?: upload.offset
                    storage.getObject(upload.bucket, objectKey).use { input ->
                        storage.putObjectStream(upload.bucket, canonical, input, size)
                    }
                    //storage.deleteObject(upload.bucket, objectKey)
                    savedVersion.objectKey = canonical
                    versionRepo.save(savedVersion)
                    log.info("event=objectkey_canonicalized fileId={} version={} from={} to={}", savedFile.id, savedVersion.versionNumber, objectKey, canonical)
                }
            } catch (ex: Exception) {
                log.warn("event=objectkey_canonicalization_failed uploadId={} fileId={} version={} fromKey={} error={}", upload.id, savedFile.id, savedVersion.versionNumber, objectKey, ex.message)
            }
            log.info("event=materialize_version fileId={} version={} uploadId={} objectKey={}", savedFile.id, savedVersion.versionNumber, upload.id, savedVersion.objectKey)
            Pair(savedFile, savedVersion)
        }
    }
}
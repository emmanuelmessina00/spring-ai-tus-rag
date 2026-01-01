package com.example.demo.tus.services

import com.example.demo.tus.entities.FileEntity
import com.example.demo.tus.entities.FileVersionEntity
import com.example.demo.tus.entities.UploadEntity

interface VersioningService {
    /**
     * Materialize a completed TUS Upload into domain entities.
     * - Creates a new File if this is the first time (Step 2).
     * - Creates the first FileVersion for that File.
     * - Idempotent w.r.t. the same Upload (if already materialized, returns existing).
     */
    fun materializeFromCompletedUpload(upload: UploadEntity): Pair<FileEntity, FileVersionEntity>
}
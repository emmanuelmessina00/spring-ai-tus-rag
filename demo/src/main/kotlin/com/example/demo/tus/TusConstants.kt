package com.example.demo.tus

object TusConstants {
    const val TUS_RESUMABLE_VERSION = "1.0.0"
    const val HEADER_TUS_RESUMABLE = "Tus-Resumable"
    const val HEADER_TUS_VERSION = "Tus-Version"
    const val HEADER_UPLOAD_LENGTH = "Upload-Length"
    const val HEADER_UPLOAD_METADATA = "Upload-Metadata"
    const val HEADER_UPLOAD_DEFER_LENGTH = "Upload-Defer-Length"
    const val HEADER_TUS_MAX_SIZE = "Tus-Max-Size"
    const val HEADER_TUS_EXTENSION = "Tus-Extension"
    const val HEADER_UPLOAD_OFFSET = "Upload-Offset"
    const val HEADER_UPLOAD_EXPIRES = "Upload-Expires"
    const val HEADER_TUS_CHECKSUM_ALGORITHM = "Tus-Checksum-Algorithm"
    const val HEADER_UPLOAD_CHECKSUM = "Upload-Checksum"
    const val HEADER_UPLOAD_CONCAT = "Upload-Concat"
}

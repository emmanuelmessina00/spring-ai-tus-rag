package com.example.demo.tus.exceptions

sealed class TusException(message: String, cause: Throwable? = null): RuntimeException(message, cause)

class UnsupportedTusVersionException(val supported: String): TusException("Unsupported Tus-Resumable version. Supported: $supported")
class MissingHeaderException(val header: String): TusException("Missing required header: $header")
class InvalidHeaderValueException(header: String, detail: String): TusException("Invalid value for header $header: $detail")
class RequestEntityTooLargeException(maxSize: Long): TusException("Upload-Length exceeds the maximum allowed size of $maxSize bytes")
class UploadNotFoundException(id: String): TusException("Upload not found: $id")
class UnsupportedMediaTypeTusException(contentType: String?): TusException("Unsupported media type: ${contentType ?: "<none>"}. Expected application/offset+octet-stream")
class UploadConflictException(detail: String): TusException(detail)
class ChecksumMismatchException: TusException("Checksum mismatch for uploaded chunk")
class UnsupportedChecksumAlgorithmException(algo: String): TusException("Unsupported checksum algorithm: $algo")
class ForbiddenTusOperationException(detail: String): TusException(detail)
class StorageUnavailableException(message: String, cause: Throwable? = null): TusException(message, cause)

// File Service exceptions
class FileNotFoundException(id: String): TusException("File not found: $id")
class FileNotCompletedException(id: String): TusException("File upload not completed: $id")


package com.example.demo.tus.exceptions

/**
 * Thrown when a new version upload attempts to change the visibility or department
 * of the target File. New versions must preserve the same visibility and (when
 * DEPARTMENT visibility) the same department as the existing file.
 */
class FileVisibilityMismatchException(message: String) : RuntimeException(message)

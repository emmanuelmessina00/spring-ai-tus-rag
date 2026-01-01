package com.example.demo.tus

import java.net.URI

/**
 * RFC 7807 problem type URIs used by our TUS error responses.
 * Using URNs avoids the need for a public HTTP endpoint while still providing stable identifiers.
 */
object TusProblemTypes {
    val UNSUPPORTED_VERSION: URI = URI.create("urn:problem-type:tus:unsupported-version")
    val MISSING_HEADER: URI = URI.create("urn:problem-type:tus:missing-header")
    val INVALID_HEADER: URI = URI.create("urn:problem-type:tus:invalid-header")
    val PAYLOAD_TOO_LARGE: URI = URI.create("urn:problem-type:tus:payload-too-large")
    val NOT_FOUND: URI = URI.create("urn:problem-type:tus:not-found")
    val CONFLICT: URI = URI.create("urn:problem-type:tus:conflict")
    val FORBIDDEN: URI = URI.create("urn:problem-type:tus:forbidden")
    val UNSUPPORTED_MEDIA_TYPE: URI = URI.create("urn:problem-type:tus:unsupported-media-type")
    val CHECKSUM_MISMATCH: URI = URI.create("urn:problem-type:tus:checksum-mismatch")
    val UNSUPPORTED_CHECKSUM_ALGO: URI = URI.create("urn:problem-type:tus:unsupported-checksum-algorithm")
}

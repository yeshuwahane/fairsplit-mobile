package com.cybernerd404.fairsplit.data.local

/**
 * Cross-platform helper for reading compressed Base64 payloads from locally persisted
 * offline receipt images and cleaning up temporary files after outbox sync succeeds.
 */
expect object LocalImageStorage {
    /**
     * Reads and compresses (if needed) a local file path or URI into Base64 JPEG.
     * Returns null if the file is missing or unreadable.
     */
    suspend fun readImageAsBase64(pathOrUri: String): String?

    /**
     * Deletes a locally cached pending image file only if it lives inside our app-owned
     * pending_receipts directory.
     */
    fun deletePendingFileIfOwned(pathOrUri: String?)
}

internal fun isRemoteHttpUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return url.startsWith("http://", ignoreCase = true) ||
        url.startsWith("https://", ignoreCase = true)
}

internal fun isLocalImagePathOrUri(pathOrUri: String?): Boolean {
    if (pathOrUri.isNullOrBlank() || isRemoteHttpUrl(pathOrUri)) return false
    return pathOrUri.startsWith("/") ||
        pathOrUri.startsWith("file://", ignoreCase = true) ||
        pathOrUri.startsWith("content://", ignoreCase = true)
}

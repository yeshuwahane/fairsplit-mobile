@file:OptIn(ExperimentalForeignApi::class)

package com.cybernerd404.fairsplit.data.local

import io.github.aakira.napier.Napier
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSData
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.base64EncodedStringWithOptions
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile

internal const val IOS_PENDING_RECEIPTS_DIR = "pending_receipts"

actual object LocalImageStorage {

    actual suspend fun readImageAsBase64(pathOrUri: String): String? {
        if (pathOrUri.isBlank() || isRemoteHttpUrl(pathOrUri)) return null
        return try {
            val cleanPath = pathOrUri.removePrefix("file://")
            val fm = NSFileManager.defaultManager
            if (!fm.fileExistsAtPath(cleanPath)) return null
            val data = NSData.dataWithContentsOfFile(cleanPath) ?: return null
            data.base64EncodedStringWithOptions(0u)
        } catch (e: Exception) {
            Napier.w(tag = "FAIRSPLIT_SYNC", message = "iOS readImageAsBase64 failed: ${e.message}")
            null
        }
    }

    actual fun deletePendingFileIfOwned(pathOrUri: String?) {
        if (pathOrUri.isNullOrBlank() || isRemoteHttpUrl(pathOrUri)) return
        try {
            val cleanPath = pathOrUri.removePrefix("file://")
            if (cleanPath.contains("/$IOS_PENDING_RECEIPTS_DIR/")) {
                val fm = NSFileManager.defaultManager
                if (fm.fileExistsAtPath(cleanPath)) {
                    fm.removeItemAtPath(cleanPath, error = null)
                }
            }
        } catch (e: Exception) {
            Napier.w(tag = "FAIRSPLIT_SYNC", message = "iOS cleanup pending file failed: ${e.message}")
        }
    }
}

internal fun saveIosPendingReceiptData(data: NSData, fileName: String): String? {
    return try {
        val docsDirs = NSSearchPathForDirectoriesInDomains(
            NSDocumentDirectory,
            NSUserDomainMask,
            true
        )
        val docsPath = docsDirs.firstOrNull() as? String ?: return null
        val pendingDir = "$docsPath/$IOS_PENDING_RECEIPTS_DIR"
        val fm = NSFileManager.defaultManager
        if (!fm.fileExistsAtPath(pendingDir)) {
            fm.createDirectoryAtPath(
                path = pendingDir,
                withIntermediateDirectories = true,
                attributes = null,
                error = null
            )
        }
        val destPath = "$pendingDir/$fileName"
        if (data.writeToFile(destPath, atomically = true)) destPath else null
    } catch (e: Exception) {
        Napier.w(tag = "FAIRSPLIT_SYNC", message = "Failed saving iOS pending receipt: ${e.message}")
        null
    }
}

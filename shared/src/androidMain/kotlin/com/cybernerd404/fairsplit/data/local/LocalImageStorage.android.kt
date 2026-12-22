package com.cybernerd404.fairsplit.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import com.cybernerd404.fairsplit.AppContextHolder
import io.github.aakira.napier.Napier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

internal const val PENDING_RECEIPTS_DIR = "pending_receipts"

actual object LocalImageStorage {

    actual suspend fun readImageAsBase64(pathOrUri: String): String? = withContext(Dispatchers.IO) {
        if (pathOrUri.isBlank() || isRemoteHttpUrl(pathOrUri)) return@withContext null
        try {
            if (pathOrUri.startsWith("content://", ignoreCase = true)) {
                val context = AppContextHolder.contextOrNull ?: return@withContext null
                val tempFile = File.createTempFile("sync_uri_", ".jpg", context.cacheDir)
                return@withContext try {
                    context.contentResolver.openInputStream(Uri.parse(pathOrUri))?.use { input ->
                        FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                    } ?: return@withContext null
                    val bytes = compressReceiptImageFile(tempFile)
                    if (bytes.isNotEmpty()) Base64.encodeToString(bytes, Base64.NO_WRAP) else null
                } finally {
                    tempFile.delete()
                }
            }

            val cleanPath = if (pathOrUri.startsWith("file://", ignoreCase = true)) {
                Uri.parse(pathOrUri).path ?: pathOrUri.removePrefix("file://")
            } else {
                pathOrUri
            }
            val file = File(cleanPath)
            if (!file.exists() || !file.isFile || file.length() <= 0L) {
                return@withContext null
            }

            val bytes = if (file.parentFile?.name == PENDING_RECEIPTS_DIR) {
                // Already compressed when persisted offline by MediaPicker
                file.readBytes()
            } else {
                compressReceiptImageFile(file)
            }
            if (bytes.isNotEmpty()) Base64.encodeToString(bytes, Base64.NO_WRAP) else null
        } catch (e: Exception) {
            Napier.w(tag = "FAIRSPLIT_SYNC", message = "Failed reading local image for sync ($pathOrUri): ${e.message}")
            null
        }
    }

    actual fun deletePendingFileIfOwned(pathOrUri: String?) {
        if (pathOrUri.isNullOrBlank() || isRemoteHttpUrl(pathOrUri)) return
        try {
            val cleanPath = if (pathOrUri.startsWith("file://", ignoreCase = true)) {
                Uri.parse(pathOrUri).path ?: pathOrUri.removePrefix("file://")
            } else {
                pathOrUri
            }
            val file = File(cleanPath)
            val appFilesDir = AppContextHolder.contextOrNull?.filesDir
            if (file.exists() && file.parentFile?.name == PENDING_RECEIPTS_DIR &&
                (appFilesDir == null || file.canonicalPath.startsWith(appFilesDir.canonicalPath))
            ) {
                file.delete()
            }
        } catch (e: Exception) {
            Napier.w(tag = "FAIRSPLIT_SYNC", message = "Cleanup pending file failed: ${e.message}")
        }
    }
}

internal fun savePendingReceiptBytes(
    context: Context,
    bytes: ByteArray,
    fileNameHint: String? = null
): File {
    val dir = File(context.filesDir, PENDING_RECEIPTS_DIR).apply {
        if (!exists()) mkdirs()
    }
    val safeName = fileNameHint
        ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
        ?.takeIf { it.isNotBlank() }
        ?: "receipt_${System.currentTimeMillis()}.jpg"
    val targetName = if (safeName.endsWith(".jpg", ignoreCase = true) || safeName.endsWith(".jpeg", ignoreCase = true)) {
        safeName
    } else {
        "$safeName.jpg"
    }
    val dest = File(dir, targetName)
    FileOutputStream(dest).use { it.write(bytes) }
    return dest
}

internal fun compressReceiptImageFile(
    file: File,
    maxDim: Int = 1280,
    quality: Int = 80,
    maxBytes: Int = 250 * 1024
): ByteArray {
    return try {
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(file.absolutePath, boundsOptions)
        val origW = boundsOptions.outWidth
        val origH = boundsOptions.outHeight
        if (origW <= 0 || origH <= 0) return file.readBytes()

        var inSampleSize = 1
        val maxOriginalDim = maxOf(origW, origH)
        while ((maxOriginalDim / inSampleSize) > maxDim) {
            inSampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
        }
        val decodedBitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
            ?: return file.readBytes()

        val orientation = try {
            val exif = ExifInterface(file.absolutePath)
            exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        }

        val rotatedOrDecoded = if (matrix.isIdentity) {
            decodedBitmap
        } else {
            val rotated = Bitmap.createBitmap(
                decodedBitmap, 0, 0, decodedBitmap.width, decodedBitmap.height, matrix, true
            )
            if (rotated != decodedBitmap) decodedBitmap.recycle()
            rotated
        }

        // Exact proportional scale-down when inSampleSize leaves dimension slightly above maxDim
        val maxCurDim = maxOf(rotatedOrDecoded.width, rotatedOrDecoded.height)
        val finalBitmap = if (maxCurDim > maxDim) {
            val scale = maxDim.toFloat() / maxCurDim.toFloat()
            val targetW = (rotatedOrDecoded.width * scale).toInt().coerceAtLeast(1)
            val targetH = (rotatedOrDecoded.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(rotatedOrDecoded, targetW, targetH, true)
            if (scaled != rotatedOrDecoded) rotatedOrDecoded.recycle()
            scaled
        } else {
            rotatedOrDecoded
        }

        val stream = ByteArrayOutputStream()
        var currentQuality = quality
        finalBitmap.compress(Bitmap.CompressFormat.JPEG, currentQuality, stream)
        while (stream.size() > maxBytes && currentQuality > 55) {
            stream.reset()
            currentQuality -= 10
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, currentQuality, stream)
        }
        finalBitmap.recycle()
        stream.toByteArray()
    } catch (e: Exception) {
        Napier.w("Image compression fallback to raw bytes: ${e.message}")
        file.readBytes()
    }
}

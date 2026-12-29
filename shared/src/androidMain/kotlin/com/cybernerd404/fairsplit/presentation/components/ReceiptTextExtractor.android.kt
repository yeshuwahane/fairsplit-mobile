package com.cybernerd404.fairsplit.presentation.components

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import io.github.aakira.napier.Napier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.abs

@Composable
actual fun rememberReceiptTextExtractor(): ReceiptTextExtractor {
    val context = LocalContext.current
    return remember(context) {
        AndroidReceiptTextExtractor(context.applicationContext)
    }
}

class AndroidReceiptTextExtractor(
    private val context: Context
) : ReceiptTextExtractor {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun extractText(imageUriOrPath: String): String = withContext(Dispatchers.IO) {
        if (imageUriOrPath.isBlank()) return@withContext ""
        try {
            val inputImage = createInputImage(imageUriOrPath)
                ?: return@withContext ""

            suspendCancellableCoroutine { continuation ->
                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        val reconstructed = reconstructReceiptRows(visionText)
                        if (continuation.isActive) {
                            continuation.resume(reconstructed.ifBlank { visionText.text })
                        }
                    }
                    .addOnFailureListener { e ->
                        Napier.e("ML Kit Text Recognition failed: ${e.message}", e)
                        if (continuation.isActive) {
                            continuation.resume("")
                        }
                    }
            }
        } catch (e: Exception) {
            Napier.e("Failed to extract text from image: ${e.message}", e)
            ""
        }
    }

    override suspend fun extractTextFromBase64(base64: String): String = withContext(Dispatchers.IO) {
        if (base64.isBlank()) return@withContext ""
        var bitmap: android.graphics.Bitmap? = null
        try {
            val cleanBase64 = if (base64.contains(",")) base64.substringAfter(",") else base64
            val bytes = Base64.decode(cleanBase64.trim(), Base64.DEFAULT)
            bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext ""
            val inputImage = InputImage.fromBitmap(bitmap, 0)

            suspendCancellableCoroutine { continuation ->
                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        val reconstructed = reconstructReceiptRows(visionText)
                        if (continuation.isActive) {
                            continuation.resume(reconstructed.ifBlank { visionText.text })
                        }
                    }
                    .addOnFailureListener { e ->
                        Napier.e("ML Kit Base64 Text Recognition failed: ${e.message}", e)
                        if (continuation.isActive) {
                            continuation.resume("")
                        }
                    }
            }
        } catch (e: Exception) {
            Napier.e("Failed to extract text from Base64 receipt image: ${e.message}", e)
            ""
        } finally {
            runCatching { bitmap?.recycle() }
        }
    }

    /**
     * Reconstructs visual receipt rows using ML Kit line bounding boxes so that
     * left-column labels (e.g. "Bill Total (rounded)") and right-column values (e.g. "371.00")
     * appear on the same text line even when ML Kit separates them into different blocks.
     */
    private fun reconstructReceiptRows(visionText: Text): String {
        val allLines = visionText.textBlocks
            .flatMap { it.lines }
            .filter { it.text.isNotBlank() && it.boundingBox != null }

        if (allLines.isEmpty()) return visionText.text

        // Detect if receipt image itself is rotated ~90 degrees despite EXIF
        val avgAbsAngle = allLines.map { abs(it.angle) }.average()
        val isSideways = avgAbsAngle in 45.0..135.0

        data class LineBox(
            val text: String,
            val rowAxis: Float,   // vertical reading progression (top->bottom of receipt)
            val colAxis: Float,   // horizontal reading progression (left->right of receipt)
            val rowThickness: Float
        )

        val avgAngle = allLines.map { it.angle }.average()
        val mapped = allLines.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            if (!isSideways) {
                LineBox(
                    text = line.text.trim(),
                    rowAxis = box.exactCenterY(),
                    colAxis = box.left.toFloat(),
                    rowThickness = box.height().toFloat().coerceAtLeast(10f)
                )
            } else if (avgAngle < 0) {
                // Rotated 90 deg counter-clockwise (receipt top is on the left)
                LineBox(
                    text = line.text.trim(),
                    rowAxis = box.exactCenterX(),
                    colAxis = -box.bottom.toFloat(),
                    rowThickness = box.width().toFloat().coerceAtLeast(10f)
                )
            } else {
                // Rotated 90 deg clockwise (receipt top is on the right)
                LineBox(
                    text = line.text.trim(),
                    rowAxis = -box.exactCenterX(),
                    colAxis = box.top.toFloat(),
                    rowThickness = box.width().toFloat().coerceAtLeast(10f)
                )
            }
        }.sortedBy { it.rowAxis }

        if (mapped.isEmpty()) return visionText.text

        val rows = mutableListOf<MutableList<LineBox>>()
        for (item in mapped) {
            val lastRow = rows.lastOrNull()
            if (lastRow == null) {
                rows.add(mutableListOf(item))
            } else {
                val anchorRowAxis = lastRow.map { it.rowAxis }.average().toFloat()
                val anchorThickness = lastRow.map { it.rowThickness }.average().toFloat()
                val threshold = maxOf(10f, minOf(anchorThickness, item.rowThickness) * 0.65f)
                if (abs(item.rowAxis - anchorRowAxis) <= threshold) {
                    lastRow.add(item)
                } else {
                    rows.add(mutableListOf(item))
                }
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { it.colAxis }.joinToString("  ") { it.text }
        }
    }

    private fun createInputImage(imageUriOrPath: String): InputImage? {
        return try {
            val file = File(imageUriOrPath)
            if (file.exists() && file.isFile) {
                InputImage.fromFilePath(context, Uri.fromFile(file))
            } else if (imageUriOrPath.startsWith("content://") || imageUriOrPath.startsWith("file://")) {
                InputImage.fromFilePath(context, Uri.parse(imageUriOrPath))
            } else {
                null
            }
        } catch (e: Exception) {
            Napier.w("Error creating InputImage from path: $imageUriOrPath: ${e.message}")
            null
        }
    }
}
